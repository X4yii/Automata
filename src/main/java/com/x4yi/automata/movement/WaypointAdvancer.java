package com.x4yi.automata.movement;

import net.minecraft.util.math.MathHelper;

import com.x4yi.automata.coordination.ParkourSlotCoordinator;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;

final class WaypointAdvancer {

    static final double WAYPOINT_REACH_SQ = 0.81D;
    static final double ASCEND_WAYPOINT_REACH_SQ = 0.42D;
    static final double ASCEND_MAX_DY = 0.25D;
    static final double ASCEND_MAX_OVERSHOOT_DY = 0.65D;
    static final double DESCEND_MIN_DY = 0.25D;
    static final double DESCEND_ARRIVAL_DY = 0.45D;
    static final double DESCEND_AIR_REACH_SQ = 0.36D;
    static final double WATER_MAX_DY = 1.35D;
    static final double WATER_MIN_DY = -1.2D;
    static final double DEFAULT_MAX_ABS_DY = 1.2D;
    static final double WING_LOOKAHEAD_DIST_SQ = 16.0D;
    static final double LEDGE_ARRIVAL_DAMPING = 0.35D;

    static final class StepTarget {
        int stepIdx;
        long packed;
        int x;
        int y;
        int z;
        double targetX;
        double targetY;
        double targetZ;
        double dx;
        double dy;
        double dz;
        double horizDistSq;
        byte currentAction;
        byte nextAction;

        void load(EntityAutomaton bot, LocomotionContext locoCtx, PathResult path, int idx) {
            this.stepIdx = idx;
            this.packed = path.getStep(idx);
            this.x = PackedPos.unpackX(packed);
            this.y = PackedPos.unpackY(packed);
            this.z = PackedPos.unpackZ(packed);
            this.targetX = x + 0.5D;
            this.targetY = locoCtx.resolveSurfaceY(bot.world, x, y, z);
            this.targetZ = z + 0.5D;
            this.dx = targetX - bot.posX;
            this.dy = targetY - bot.posY;
            this.dz = targetZ - bot.posZ;
            this.horizDistSq = dx * dx + dz * dz;
            this.currentAction = path.getAction(idx);
            this.nextAction = idx + 1 < path.length() ? path.getAction(idx + 1) : -1;
        }
    }

    private WaypointAdvancer() {}

    static boolean checkAndAdvance(
            EntityAutomaton bot,
            LocomotionContext locoCtx,
            PathController pathController,
            ParkourController parkourController,
            HumanMovementController movement,
            PathResult activePath,
            StepTarget target) {
        boolean waterSwimWaypoint = bot.isInWater()
                && !SwimController.isDryShoreStep(bot.world, target.x, target.y, target.z);
        boolean ascendingStep = !waterSwimWaypoint && target.dy > ASCEND_MAX_DY;
        boolean wingWaypoint = AerialWaypointExecutor.isWingAction(target.currentAction);
        boolean descendingStep = !waterSwimWaypoint && !wingWaypoint && target.dy < -DESCEND_MIN_DY;

        boolean reached;
        if (target.currentAction == PathNodeAction.SPRINT_JUMP) {
            reached = parkourController.hasReachedLanding(bot, target.horizDistSq, target.dy);
        } else if (wingWaypoint) {
            reached = AerialWaypointExecutor.hasReachedWaypoint(
                    bot, target.currentAction, target.nextAction, target.horizDistSq, target.dy);
        } else if (waterSwimWaypoint) {
            reached = hasReachedWaterWaypoint(target.horizDistSq, target.dy);
        } else if (ascendingStep) {
            reached = hasReachedAscendWaypoint(target.horizDistSq, target.dy);
        } else if (descendingStep) {
            reached = hasReachedDescendWaypoint(target.horizDistSq, target.dy, bot.onGround);
        } else {
            reached = target.horizDistSq <= WAYPOINT_REACH_SQ && Math.abs(target.dy) <= DEFAULT_MAX_ABS_DY;
        }

        if (reached && PathNodeAction.isScaffoldAction(target.currentAction)) {
            boolean supportSolid = locoCtx.isSupportSolid(bot.world, target.x, target.y - 1, target.z);
            reached = canCompleteTerrainStep(target.currentAction, supportSolid, bot.onGround);
        }

        if (!reached && target.stepIdx + 1 < activePath.length()
                && activePath.getAction(target.stepIdx + 1) == target.currentAction) {
            long nextPacked = activePath.getStep(target.stepIdx + 1);
            if (target.currentAction == PathNodeAction.WALK && PackedPos.unpackY(nextPacked) == target.y) {
                int nx = PackedPos.unpackX(nextPacked);
                int nz = PackedPos.unpackZ(nextPacked);
                double nextDistSq = bot.getDistanceSq(nx + 0.5D, bot.posY, nz + 0.5D);
                if (nextDistSq < target.horizDistSq && locoCtx.isCorridorClearForPurePursuit(
                        bot.world, MathHelper.floor(bot.posX), MathHelper.floor(bot.posZ), target.y, nx, nz)) {
                    reached = true;
                }
            } else if (wingWaypoint && (target.horizDistSq + target.dy * target.dy) <= WING_LOOKAHEAD_DIST_SQ) {
                double nextDist3DSq = bot.getDistanceSq(
                        PackedPos.unpackX(nextPacked) + 0.5D,
                        PackedPos.unpackY(nextPacked),
                        PackedPos.unpackZ(nextPacked) + 0.5D);
                if (nextDist3DSq < target.horizDistSq + target.dy * target.dy) {
                    reached = true;
                }
            }
        }

        if (!reached) {
            return false;
        }

        if (target.currentAction == PathNodeAction.SPRINT_JUMP) {
            parkourController.onLanding(bot, activePath, target.stepIdx + 1);
            ParkourSlotCoordinator.release(bot.world.provider.getDimension(), bot.getEntityId());
        } else if ((target.currentAction == PathNodeAction.JUMP || target.currentAction == PathNodeAction.STAIR_UP)
                && locoCtx.isCellExposedLedge(bot.world, target.x, target.y, target.z)) {
            bot.motionX *= LEDGE_ARRIVAL_DAMPING;
            bot.motionZ *= LEDGE_ARRIVAL_DAMPING;
            bot.setSprinting(false);
        }

        pathController.advanceStep(bot);
        if (!pathController.hasActivePath()) {
            boolean keepGlide = wingWaypoint && !bot.onGround;
            movement.clearPath(!keepGlide, true);
            if (keepGlide) {
                bot.getFlightController().armGlideDescent();
            }
        }
        return true;
    }

    static boolean canCompleteTerrainStep(byte action, boolean supportSolid, boolean onGround) {
        if (action == PathNodeAction.PILLAR_UP) {
            return supportSolid && onGround;
        }
        return !PathNodeAction.isScaffoldAction(action) || supportSolid;
    }

    static boolean hasReachedWaterWaypoint(double horizDistSq, double dy) {
        return horizDistSq <= WAYPOINT_REACH_SQ && dy >= WATER_MIN_DY && dy <= WATER_MAX_DY;
    }

    static boolean hasReachedAscendWaypoint(double horizDistSq, double dy) {
        return horizDistSq <= ASCEND_WAYPOINT_REACH_SQ && dy <= ASCEND_MAX_DY && dy >= -ASCEND_MAX_OVERSHOOT_DY;
    }

    static boolean hasReachedDescendWaypoint(double horizDistSq, double dy, boolean onGround) {
        if (onGround) {
            return horizDistSq <= WAYPOINT_REACH_SQ && dy >= -DESCEND_ARRIVAL_DY;
        }
        return horizDistSq <= DESCEND_AIR_REACH_SQ && dy >= -DESCEND_ARRIVAL_DY;
    }
}
