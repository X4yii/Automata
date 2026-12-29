package com.x4yi.automata.movement;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;

final class AerialWaypointExecutor {

    private static final double WAYPOINT_REACH_SQ = 2.25D;
    private static final double WAYPOINT_REACH_DY = 1.6D;
    private static final double LANDING_TRANSITION_REACH_DY = 0.75D;
    private static final double CLIMB_ASSIST_DY_THRESHOLD = 1.2D;
    private static final float FLY_TURN_RATE_DEG = 20.0F;
    private static final float GLIDE_TURN_RATE_DEG = 16.0F;
    private static final double GLIDE_HORIZONTAL_THRUST = 0.055D;

    private AerialWaypointExecutor() {}

    static boolean isWingAction(byte action) {
        return action == PathNodeAction.FLY || action == PathNodeAction.GLIDE_DOWN;
    }

    static boolean hasReachedWaypoint(double horizDistSq, double dy) {
        return horizDistSq <= WAYPOINT_REACH_SQ && Math.abs(dy) <= WAYPOINT_REACH_DY;
    }

    static boolean hasReachedWaypoint(
            EntityAutomaton automaton,
            byte currentAction,
            byte nextAction,
            double horizDistSq,
            double dy) {
        if (horizDistSq > WAYPOINT_REACH_SQ) {
            return false;
        }
        if (currentAction == PathNodeAction.GLIDE_DOWN && nextAction != -1 && !isWingAction(nextAction)) {
            return automaton.onGround || Math.abs(dy) <= LANDING_TRANSITION_REACH_DY;
        }
        return Math.abs(dy) <= WAYPOINT_REACH_DY;
    }

    static void execute(
            EntityAutomaton automaton,
            PathResult activePath,
            int stepIdx,
            byte currentAction,
            MotorController motorController) {
        long aimPacked = activePath.getStep(stepIdx);
        double aimX = PackedPos.unpackX(aimPacked) + 0.5D;
        double aimY = PackedPos.unpackY(aimPacked) + automaton.getEyeHeight() * 0.5D;
        double aimZ = PackedPos.unpackZ(aimPacked) + 0.5D;

        if (currentAction == PathNodeAction.FLY) {
            motorController.reset(automaton);
            long worldTime = automaton.world != null ? automaton.world.getTotalWorldTime() : 0L;
            automaton.getFlightController().commandFlight(worldTime, true, 1.0F);
            FlightController.steerToward(automaton, aimX, aimY, aimZ, FLY_TURN_RATE_DEG, 1.0F);
            double dy = PackedPos.unpackY(aimPacked) - automaton.posY;
            if ((dy > CLIMB_ASSIST_DY_THRESHOLD || automaton.collidedHorizontally) && hasClimbHeadroom(automaton)) {
                FlightController.applyVerticalClimbAssist(automaton, Math.max(dy, 2.0D));
            }
            return;
        }

        automaton.getFlightController().armGlideDescent();
        FlightController.steerToward(automaton, aimX, aimY, aimZ, GLIDE_TURN_RATE_DEG, 1.0F);
        if (automaton.onGround) {
            automaton.setSprinting(false);
            motorController.applySneakState(automaton, false);
            motorController.applyDirectionalMovement(automaton, aimX, aimZ, null);
        } else {
            motorController.reset(automaton);
            FlightController.applyHorizontalGlideThrust(automaton, aimX, aimZ, GLIDE_HORIZONTAL_THRUST);
        }
    }

    private static boolean hasClimbHeadroom(EntityAutomaton automaton) {
        if (automaton.world == null) {
            return false;
        }
        int bx = MathHelper.floor(automaton.posX);
        int by = MathHelper.floor(automaton.posY);
        int bz = MathHelper.floor(automaton.posZ);
        BlockPos.PooledMutableBlockPos cursor = BlockPos.PooledMutableBlockPos.retain(bx, by + 2, bz);
        try {
            if (!automaton.world.isBlockLoaded(cursor) || !CellClassifier.isPassable(automaton.world, cursor)) {
                return false;
            }
            cursor.setPos(bx, by + 3, bz);
            return automaton.world.isBlockLoaded(cursor) && CellClassifier.isPassable(automaton.world, cursor);
        } finally {
            cursor.release();
        }
    }
}
