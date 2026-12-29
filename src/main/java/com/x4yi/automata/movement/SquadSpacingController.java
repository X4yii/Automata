package com.x4yi.automata.movement;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.entity.EntityAutomaton;

public final class SquadSpacingController {

    public enum SpacingAction {
        CLEAR,
        STEER_LATERAL,
        HOLD_HEADWAY,
        BACK_OFF
    }

    public static final class SpacingResult {
        public SpacingAction action = SpacingAction.CLEAR;
        public double dirX;
        public double dirZ;
        final double[] escapeScratch = new double[2];

        public void set(SpacingAction nextAction, double x, double z) {
            this.action = nextAction;
            this.dirX = x;
            this.dirZ = z;
        }

        public void clear() {
            this.action = SpacingAction.CLEAR;
            this.dirX = 0.0D;
            this.dirZ = 0.0D;
        }
    }

    private static final double FORWARD_CONE_COS = 0.45D;
    private static final double EQUAL_DIST_EPS = 0.15D;
    private static final double FORWARD_BLEND_WEIGHT = 0.55D;

    private SquadSpacingController() {}

    public static void evaluateHeadway(
            EntityAutomaton bot,
            @Nullable AutomatonAIContext aiCtx,
            double steerX,
            double steerZ,
            boolean exposedLedge,
            long nowTick,
            SpacingResult out) {
        out.clear();
        if (bot == null || aiCtx == null || !bot.onGround || bot.isInWater() || bot.isFlightActive()) {
            return;
        }
        MovementIntent intent = aiCtx.resolveMovementIntent();
        if (intent == MovementIntent.COMBAT_ENGAGE || intent == MovementIntent.SURVIVAL) {
            return;
        }
        SquadBlackboard board = aiCtx.getBlackboard();
        int selfId = bot.getEntityId();
        if (isBotActiveBuilder(board, selfId, nowTick)) {
            return;
        }
        List<EntityLivingBase> nearby = aiCtx.getNearbyFriendlies(6.0D);
        if (nearby.isEmpty()) {
            return;
        }

        double toSteerX = steerX - bot.posX;
        double toSteerZ = steerZ - bot.posZ;
        double steerDistSq = toSteerX * toSteerX + toSteerZ * toSteerZ;
        double steerDist = steerDistSq > 1.0E-8D ? Math.sqrt(steerDistSq) : 0.0D;
        double dirX = steerDist > 1.0E-4D ? toSteerX / steerDist : -Math.sin(bot.rotationYaw * 0.017453292F);
        double dirZ = steerDist > 1.0E-4D ? toSteerZ / steerDist : Math.cos(bot.rotationYaw * 0.017453292F);

        double personalSpace = Math.max(0.4D, AutomataConfig.allyPersonalSpaceRadius);
        double headwayDist = Math.max(personalSpace, AutomataConfig.allyHeadwayDistance);
        double builderDist = Math.max(headwayDist, AutomataConfig.builderFollowDistance);
        boolean narrowStand = exposedLedge || GroundEdgeGuard.isNarrowElevatedStand(bot.world, bot.posX, bot.posY, bot.posZ);

        EntityAutomaton bestAlly = null;
        boolean bestIsBuilder = false;
        double bestDistSq = Double.MAX_VALUE;
        double bestRelX = 0.0D;
        double bestRelZ = 0.0D;

        for (int i = 0, n = nearby.size(); i < n; i++) {
            EntityLivingBase ent = nearby.get(i);
            if (!(ent instanceof EntityAutomaton ally)
                    || ally == bot
                    || !ally.isEntityAlive()
                    || ally.isDowned()
                    || ally.isFlightActive()
                    || !isWithinVerticalBand(bot.posY, ally.posY)) {
                continue;
            }
            boolean allyIsBuilder = isBotActiveBuilder(board, ally.getEntityId(), nowTick);
            double relX = ally.posX - bot.posX;
            double relZ = ally.posZ - bot.posZ;
            double distSq = relX * relX + relZ * relZ;
            double requiredClearance = allyIsBuilder ? builderDist : headwayDist;
            if (distSq >= requiredClearance * requiredClearance) {
                continue;
            }

            double allyDx = steerX - ally.posX;
            double allyDz = steerZ - ally.posZ;
            double allySteerDist = Math.sqrt(allyDx * allyDx + allyDz * allyDz);
            double allyFwdX = -Math.sin(ally.rotationYaw * 0.017453292F);
            double allyFwdZ = Math.cos(ally.rotationYaw * 0.017453292F);
            double headingDot = allyFwdX * dirX + allyFwdZ * dirZ;
            boolean sameDirection = headingDot >= 0.25D;
            boolean allyAhead = sameDirection
                    ? hasPriorityOverSelf(selfId, ally.getEntityId(), allyIsBuilder, steerDist, allySteerDist)
                    : (allyIsBuilder || ally.getEntityId() < selfId);
            if (!allyAhead) {
                continue;
            }

            boolean better = bestAlly == null
                    || (allyIsBuilder && !bestIsBuilder)
                    || (allyIsBuilder == bestIsBuilder && distSq < bestDistSq);
            if (better) {
                bestAlly = ally;
                bestIsBuilder = allyIsBuilder;
                bestDistSq = distSq;
                bestRelX = relX;
                bestRelZ = relZ;
            }
        }

        if (bestAlly == null) {
            return;
        }
        double dist = Math.sqrt(bestDistSq);
        double backOffThreshold = bestIsBuilder ? builderDist * 0.65D : personalSpace;
        if (dist < backOffThreshold) {
            if (!narrowStand) {
                double awayX = dist > 0.05D ? (-bestRelX / dist) : -dirX;
                double awayZ = dist > 0.05D ? (-bestRelZ / dist) : -dirZ;
                if (GroundEdgeGuard.findSafeLevelDirection(
                        bot, awayX, awayZ, GroundEdgeGuard.SPACING_MAX_DROP_BLOCKS, out.escapeScratch)) {
                    out.set(SpacingAction.BACK_OFF, out.escapeScratch[0], out.escapeScratch[1]);
                    return;
                }
            }
            out.set(SpacingAction.HOLD_HEADWAY, 0.0D, 0.0D);
            return;
        }

        double invDist = dist > 1.0E-4D ? (1.0D / dist) : 0.0D;
        double forwardDot = (bestRelX * invDist) * dirX + (bestRelZ * invDist) * dirZ;
        if (bestIsBuilder || forwardDot > FORWARD_CONE_COS) {
            if (!narrowStand && tryTangentialSteer(bot, selfId, dirX, dirZ, bestRelX, bestRelZ, out)) {
                return;
            }
            out.set(SpacingAction.HOLD_HEADWAY, 0.0D, 0.0D);
        }
    }

    public static boolean isWithinVerticalBand(double selfY, double allyY) {
        double band = Math.max(0.4D, AutomataConfig.spacingVerticalBand);
        return Math.abs(allyY - selfY) <= band;
    }

    public static void computeTangentialCandidate(
            double dirX,
            double dirZ,
            double relX,
            double relZ,
            int sideSign,
            double tangentWeight,
            double[] outXZ) {
        double relLenSq = relX * relX + relZ * relZ;
        double tanX;
        double tanZ;
        if (relLenSq > 1.0E-6D) {
            double invLen = 1.0D / Math.sqrt(relLenSq);
            double nx = relX * invLen;
            double nz = relZ * invLen;
            tanX = -nz * sideSign;
            tanZ = nx * sideSign;
        } else {
            tanX = -dirZ * sideSign;
            tanZ = dirX * sideSign;
        }
        double bx = dirX * FORWARD_BLEND_WEIGHT + tanX * tangentWeight;
        double bz = dirZ * FORWARD_BLEND_WEIGHT + tanZ * tangentWeight;
        double magSq = bx * bx + bz * bz;
        if (magSq > 1.0E-8D) {
            double invMag = 1.0D / Math.sqrt(magSq);
            outXZ[0] = bx * invMag;
            outXZ[1] = bz * invMag;
        } else {
            outXZ[0] = tanX;
            outXZ[1] = tanZ;
        }
    }

    private static boolean tryTangentialSteer(
            EntityAutomaton bot,
            int selfId,
            double dirX,
            double dirZ,
            double relX,
            double relZ,
            SpacingResult out) {
        double cross = dirX * relZ - dirZ * relX;
        int firstSide = Math.abs(cross) > 0.05D ? (cross > 0.0D ? -1 : 1) : ((selfId & 1) == 0 ? 1 : -1);
        double weight = Math.max(0.2D, AutomataConfig.spacingTangentWeight);

        computeTangentialCandidate(dirX, dirZ, relX, relZ, firstSide, weight, out.escapeScratch);
        if (GroundEdgeGuard.isDirectionLevelSafe(
                bot, out.escapeScratch[0], out.escapeScratch[1], GroundEdgeGuard.SPACING_MAX_DROP_BLOCKS)) {
            out.set(SpacingAction.STEER_LATERAL, out.escapeScratch[0], out.escapeScratch[1]);
            return true;
        }

        computeTangentialCandidate(dirX, dirZ, relX, relZ, -firstSide, weight, out.escapeScratch);
        if (GroundEdgeGuard.isDirectionLevelSafe(
                bot, out.escapeScratch[0], out.escapeScratch[1], GroundEdgeGuard.SPACING_MAX_DROP_BLOCKS)) {
            out.set(SpacingAction.STEER_LATERAL, out.escapeScratch[0], out.escapeScratch[1]);
            return true;
        }
        return false;
    }

    public static boolean hasPriorityOverSelf(
            int selfId,
            int allyId,
            boolean allyIsBuilder,
            double selfDistToTarget,
            double allyDistToTarget) {
        if (allyIsBuilder) {
            return true;
        }
        if (allyDistToTarget + EQUAL_DIST_EPS < selfDistToTarget) {
            return true;
        }
        if (Math.abs(allyDistToTarget - selfDistToTarget) <= EQUAL_DIST_EPS) {
            return allyId < selfId;
        }
        return false;
    }

    public static BlockPos spreadSharedGoal(
            World world,
            BlockPos rawGoal,
            int botId,
            List<EntityLivingBase> nearbyAllies) {
        return GoalSlotSpreader.spreadSharedGoal(world, rawGoal, botId, nearbyAllies);
    }

    private static boolean isBotActiveBuilder(@Nullable SquadBlackboard board, int botId, long nowTick) {
        return board != null && board.isBuilderClaiming(botId, nowTick);
    }
}
