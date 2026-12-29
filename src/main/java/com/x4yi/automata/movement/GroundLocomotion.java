package com.x4yi.automata.movement;

import javax.annotation.Nullable;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;

public final class GroundLocomotion {

    private static final double LOOKAHEAD_MAX_SEGMENTS = 4;

    private GroundLocomotion() {}

    public static void computePurePursuitTarget(
            EntityAutomaton bot,
            PathResult path,
            int stepIdx,
            int stepX,
            int stepY,
            int stepZ,
            byte currentAction,
            boolean exposedLedge,
            LocomotionContext ctx,
            double[] outXZ) {
        double targetX = stepX + 0.5D;
        double targetZ = stepZ + 0.5D;
        outXZ[0] = targetX;
        outXZ[1] = targetZ;

        if (exposedLedge || currentAction != PathNodeAction.WALK || stepIdx < 0 || stepIdx >= path.length()) {
            return;
        }
        double cfgLook = AutomataConfig.groundLookaheadDistance;
        double lookahead = Double.isFinite(cfgLook) ? Math.max(0.8D, cfgLook) : 1.65D;
        double rem = lookahead;
        double prevX = bot.posX;
        double prevZ = bot.posZ;
        int botX = MathHelper.floor(bot.posX);
        int botZ = MathHelper.floor(bot.posZ);

        int maxIdx = Math.min(path.length() - 1, stepIdx + (int) LOOKAHEAD_MAX_SEGMENTS);
        for (int i = stepIdx; i <= maxIdx; i++) {
            if (path.getAction(i) != PathNodeAction.WALK) {
                break;
            }
            long packed = path.getStep(i);
            int nx = PackedPos.unpackX(packed);
            int ny = PackedPos.unpackY(packed);
            int nz = PackedPos.unpackZ(packed);
            if (ny != stepY) {
                break;
            }
            if (i > stepIdx) {
                if (ctx.isCellExposedLedge(bot.world, nx, stepY, nz)
                        || !ctx.isCorridorClearForPurePursuit(bot.world, botX, botZ, stepY, nx, nz)) {
                    break;
                }
            }
            double wx = nx + 0.5D;
            double wz = nz + 0.5D;
            double segDx = wx - prevX;
            double segDz = wz - prevZ;
            double segLen = Math.hypot(segDx, segDz);
            if (segLen >= rem && segLen > 1.0E-4D) {
                double t = rem / segLen;
                outXZ[0] = prevX + segDx * t;
                outXZ[1] = prevZ + segDz * t;
                return;
            }
            outXZ[0] = wx;
            outXZ[1] = wz;
            rem -= segLen;
            prevX = wx;
            prevZ = wz;
        }
    }

    public static boolean handleSpacingAndLedgeBrake(
            EntityAutomaton bot,
            @Nullable AutomatonAIContext aiCtx,
            MotorController motorController,
            PathController pathController,
            HumanMovementController movement,
            SquadSpacingController.SpacingResult spacing,
            byte currentAction,
            int stepX,
            int stepY,
            int stepZ,
            double steerX,
            double steerZ,
            boolean exposedLedge,
            boolean bridgeSneakRequested,
            float yawError,
            long nowTick) {
        if (currentAction != PathNodeAction.SPRINT_JUMP && !movement.getConstructionSession().isActivelyConstructing()) {
            SquadSpacingController.evaluateHeadway(bot, aiCtx, steerX, steerZ, exposedLedge, nowTick, spacing);
            if (spacing.action == SquadSpacingController.SpacingAction.STEER_LATERAL) {
                bot.setSprinting(false);
                motorController.applySneakState(bot, bridgeSneakRequested);
                motorController.applyDirectionalMovement(
                        bot, bot.posX + spacing.dirX, bot.posZ + spacing.dirZ, aiCtx, true);
                return true;
            }
            if (spacing.action == SquadSpacingController.SpacingAction.BACK_OFF) {
                if (movement.incrementYieldWaitTicks() <= AutomataConfig.maxSpacingYieldTicks) {
                    bot.setSprinting(false);
                    motorController.applySneakState(bot, bridgeSneakRequested);
                    motorController.applyDirectionalMovement(
                            bot, bot.posX + spacing.dirX, bot.posZ + spacing.dirZ, aiCtx, true);
                    pathController.resetStuckTracker(bot);
                    return true;
                }
                movement.resetYieldWaitTicks();
                movement.clearPath();
                return true;
            }
            if (spacing.action == SquadSpacingController.SpacingAction.HOLD_HEADWAY) {
                if (movement.incrementYieldWaitTicks() <= AutomataConfig.maxSpacingYieldTicks) {
                    bot.setSprinting(false);
                    motorController.applySneakState(bot, bridgeSneakRequested);
                    bot.motionX *= 0.25D;
                    bot.motionZ *= 0.25D;
                    bot.setMoveForward(0.0F);
                    bot.setMoveStrafing(0.0F);
                    pathController.resetStuckTracker(bot);
                    return true;
                }
                movement.resetYieldWaitTicks();
                movement.clearPath();
                return true;
            }
            movement.resetYieldWaitTicks();
        } else {
            movement.resetYieldWaitTicks();
        }

        MovementIntent intent = aiCtx != null ? aiCtx.resolveMovementIntent() : MovementIntent.TRAVEL;
        if (exposedLedge
                && currentAction != PathNodeAction.SPRINT_JUMP
                && bot.onGround
                && yawError > AutomataConfig.exposedLedgeTurnBrakeDeg
                && !bridgeSneakRequested
                && intent != MovementIntent.COMBAT_KITE
                && intent != MovementIntent.SURVIVAL
                && !GroundEdgeGuard.isDirectionSafeToTarget(bot, steerX, steerZ, false)) {
            movement.clearActionLookLock();
            bot.setSprinting(false);
            bot.motionX *= 0.35D;
            bot.motionZ *= 0.35D;
            bot.setMoveForward(0.0F);
            bot.setMoveStrafing(0.0F);
            motorController.applySneakState(bot, true);
            return true;
        }
        return false;
    }

    public static void executeGroundDriveAndJumps(
            EntityAutomaton bot,
            @Nullable AutomatonAIContext aiCtx,
            MotorController motorController,
            PathController pathController,
            ParkourController parkourController,
            LocomotionContext locoCtx,
            PathResult activePath,
            int stepIdx,
            byte currentAction,
            byte nextAction,
            double steerX,
            double steerZ,
            double targetY,
            double dx,
            double dy,
            double dz,
            double horizDist,
            double horizDistSq,
            float yawError,
            boolean exposedLedge,
            boolean bridgeSneakRequested,
            boolean miningActive,
            boolean canSprint,
            boolean fastPace,
            int yieldWaitTicks,
            ParkourController.TakeoffDecision takeoffDecision,
            long activeTakeoffKey,
            long activeLandingKey,
            long nowWorldTick) {
        boolean standingOnFarmland = locoCtx.isStandingOnFarmland(bot);
        boolean parkourNeedsSprint = currentAction == PathNodeAction.SPRINT_JUMP && horizDist >= 2.6D;
        boolean allowExposedSprint = !exposedLedge || parkourNeedsSprint;
        boolean shouldSprint = !miningActive && !bridgeSneakRequested && canSprint && !standingOnFarmland
                && allowExposedSprint
                && (fastPace || parkourNeedsSprint || horizDistSq > 256.0D);
        motorController.applySneakState(bot, MotorController.resolveSneakState(bridgeSneakRequested, false, false));
        bot.setSprinting(shouldSprint);

        boolean nextNeedsEdgeCrossing = nextAction == PathNodeAction.SPRINT_JUMP
                || nextAction == PathNodeAction.JUMP
                || nextAction == PathNodeAction.FALL
                || PathNodeAction.isScaffoldAction(nextAction);
        boolean guardEdges = currentAction != PathNodeAction.SPRINT_JUMP
                && currentAction != PathNodeAction.FALL
                && !PathNodeAction.isScaffoldAction(currentAction)
                && currentAction != PathNodeAction.JUMP
                && !nextNeedsEdgeCrossing;
        motorController.applyDirectionalMovement(bot, steerX, steerZ, aiCtx, guardEdges);

        if (currentAction == PathNodeAction.SPRINT_JUMP && !bot.onGround) {
            parkourController.applyAirControl(bot, dx, dy, dz, horizDist, canSprint);
        }

        if (bot.onGround && !miningActive) {
            if ((currentAction == PathNodeAction.JUMP
                    || currentAction == PathNodeAction.STAIR_UP
                    || (currentAction == PathNodeAction.BREAK_THROUGH && dy > 0.1D))
                    && GroundEdgeGuard.hasJumpHeadroom(bot)
                    && HumanMovementController.shouldTriggerStepJump(dx, dz, yawError, bot.collidedHorizontally)) {
                bot.getJumpHelper().setJumping();
            } else if (!standingOnFarmland && takeoffDecision == ParkourController.TakeoffDecision.READY_JUMP) {
                if (horizDist > 0.1D) {
                    double dirX = dx / horizDist;
                    double dirZ = dz / horizDist;
                    double fwdVel = bot.motionX * dirX + bot.motionZ * dirZ;
                    double minTakeoffVel = JumpFeasibility.requiredTakeoffSpeed(horizDist, dy);
                    if (fwdVel < minTakeoffVel) {
                        double boost = minTakeoffVel - fwdVel;
                        bot.motionX += dirX * boost;
                        bot.motionZ += dirZ * boost;
                    }
                }
                motorController.applySneakState(bot, false);
                parkourController.markJumpStarted(activeTakeoffKey, activeLandingKey);
                com.x4yi.automata.coordination.ParkourSlotCoordinator.markJumpStarted(
                        bot.world.provider.getDimension(), bot.getEntityId(), activeTakeoffKey, activeLandingKey, nowWorldTick);
                bot.getJumpHelper().setJumping();
            } else if (!standingOnFarmland
                    && (!exposedLedge || yawError < 35.0F)
                    && yieldWaitTicks == 0
                    && Math.abs(bot.moveForward) > 0.15F
                    && bot.collidedHorizontally
                    && (dy > 0.05D || pathController.getStuckTicks() >= 10)
                    && GroundEdgeGuard.hasJumpHeadroom(bot)
                    && locoCtx.canJumpObstacleAhead(bot, dx, dz)) {
                bot.getJumpHelper().setJumping();
            } else if (!exposedLedge && MotorController.shouldTriggerBunnyhop(
                    bot.onGround, bot.isSprinting(), bot.isSneaking(), bot.isInWater(),
                    standingOnFarmland, miningActive, bot.getHunger(), fastPace,
                    MotorController.isPathSafeForBunnyhop(bot, activePath, stepIdx, yawError),
                    yawError,
                    MotorController.hasThreeBlockHeadroom(bot.world, bot.posX, bot.posY, bot.posZ),
                    MotorController.isGroundAheadSafe(bot.world, bot.posX, bot.posY, bot.posZ, bot.rotationYaw))) {
                bot.getJumpHelper().setJumping();
            }
        }
        if (pathController.getStuckTicks() >= 8 && bot.collidedHorizontally) {
            float nudgeStrafe = locoCtx.chooseFreeStrafeDirection(bot);
            bot.setMoveStrafing(MathHelper.clamp(bot.moveStrafing + nudgeStrafe, -1.0F, 1.0F));
        }
    }
}
