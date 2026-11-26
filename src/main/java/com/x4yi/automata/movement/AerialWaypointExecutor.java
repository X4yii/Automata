package com.x4yi.automata.movement;

import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;

final class AerialWaypointExecutor {

    private static final double WAYPOINT_REACH_SQ = 2.25D;
    private static final double WAYPOINT_REACH_DY = 1.6D;
    private static final float FLY_TURN_RATE_DEG = 20.0F;
    private static final float GLIDE_TURN_RATE_DEG = 16.0F;
    private static final double GLIDE_HORIZONTAL_THRUST = 0.055D;
    private static final double TARGET_Y_OFFSET = 0.5D;

    private AerialWaypointExecutor() {}

    static boolean isWingAction(byte action) {
        return action == PathNodeAction.FLY || action == PathNodeAction.GLIDE_DOWN;
    }

    static boolean hasReachedWaypoint(double horizDistSq, double dy) {
        return horizDistSq <= WAYPOINT_REACH_SQ && Math.abs(dy) <= WAYPOINT_REACH_DY;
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
}
