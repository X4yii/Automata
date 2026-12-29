package com.x4yi.automata.movement;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.x4yi.automata.navigation.PathNodeAction;

class PathControllerTest {

    @Test
    void jumpingInPlaceDoesNotCountAsStuckProgress() {
        assertFalse(PathController.hasMadeStuckProgress(PathNodeAction.JUMP, 65.25D, 64.0D, 1.0D, 1.0D));
        assertFalse(PathController.hasMadeStuckProgress(PathNodeAction.JUMP, 64.0D, 65.25D, 1.41D, 1.0D));
    }

    @Test
    void realApproachOrDownwardFallCountsAsStuckProgress() {
        assertTrue(PathController.hasMadeStuckProgress(PathNodeAction.JUMP, 65.0D, 64.0D, 0.50D, 1.0D));
        assertTrue(PathController.hasMadeStuckProgress(PathNodeAction.FALL, 63.0D, 64.0D, 1.50D, 1.50D));
        assertFalse(PathController.hasMadeStuckProgress(PathNodeAction.FALL, 65.0D, 64.0D, 1.50D, 1.50D));
    }

    @Test
    void pillarAndBridgeStepsRequirePlacedSupportBeforeCompleting() {
        assertFalse(HumanMovementController.canCompleteTerrainStep(PathNodeAction.PILLAR_UP, false, false));
        assertFalse(HumanMovementController.canCompleteTerrainStep(PathNodeAction.PILLAR_UP, false, true));
        assertFalse(HumanMovementController.canCompleteTerrainStep(PathNodeAction.PILLAR_UP, true, false));
        assertTrue(HumanMovementController.canCompleteTerrainStep(PathNodeAction.PILLAR_UP, true, true));

        assertFalse(HumanMovementController.canCompleteTerrainStep(PathNodeAction.BRIDGE, false, true));
        assertTrue(HumanMovementController.canCompleteTerrainStep(PathNodeAction.BRIDGE, true, true));
    }
}
