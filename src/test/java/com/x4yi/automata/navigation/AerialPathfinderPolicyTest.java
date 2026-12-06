package com.x4yi.automata.navigation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AerialPathfinderPolicyTest {

    @Test
    void rejectsFlightInsideTwoBlockHighTunnel() {
        INavigationWorldView tunnelWorld = (x, y, z) -> {
            if (y <= 63 || y >= 66) {
                return BlockCellType.SOLID;
            }
            if (z != 0) {
                return BlockCellType.SOLID;
            }
            return BlockCellType.AIR;
        };
        PathfindingSettings settings = new PathfindingSettings(
                false, false, false, 1024, 4, 0, PathfindingSettings.DEFAULT_MAX_DURATION_NANOS, true);
        PathResult result = AutomatonPathfinder.findPath(tunnelWorld, 0, 64, 0, 12, 64, 0, settings, null);
        assertTrue(result.isComplete());
        for (int i = 0; i < result.length(); i++) {
            assertFalse(result.getAction(i) == PathNodeAction.FLY, "Must not fly inside 2-block-high tunnel");
        }
    }

    @Test
    void prefersWalkingOverFlightOnShortFlatHopsDueToTakeoffCost() {
        INavigationWorldView flatWorld = (x, y, z) -> y <= 63 ? BlockCellType.SOLID : BlockCellType.AIR;
        PathfindingSettings settings = new PathfindingSettings(
                false, false, false, 1024, 4, 0, PathfindingSettings.DEFAULT_MAX_DURATION_NANOS, true);
        PathResult result = AutomatonPathfinder.findPath(flatWorld, 0, 64, 0, 5, 64, 0, settings, null);
        assertTrue(result.isComplete());
        for (int i = 0; i < result.length(); i++) {
            assertFalse(result.getAction(i) == PathNodeAction.FLY, "Short 5-block flat hop should walk");
        }
    }

    @Test
    void fliesAcrossOpenChasmWhenAllowed() {
        INavigationWorldView chasmWorld = (x, y, z) -> {
            if (y <= 63 && (x <= 1 || x >= 10)) {
                return BlockCellType.SOLID;
            }
            return BlockCellType.AIR;
        };
        PathfindingSettings settings = new PathfindingSettings(
                false, false, false, 2048, 4, 0, PathfindingSettings.DEFAULT_MAX_DURATION_NANOS, true);
        PathResult result = AutomatonPathfinder.findPath(chasmWorld, 0, 64, 0, 11, 64, 0, settings, null);
        assertTrue(result.isComplete());
        boolean usedFlight = false;
        for (int i = 0; i < result.length(); i++) {
            if (result.getAction(i) == PathNodeAction.FLY) {
                usedFlight = true;
                break;
            }
        }
        assertTrue(usedFlight, "Must fly across unbridgeable chasm when wing flight is enabled");
    }
}
