package com.x4yi.automata.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SquadSpacingControllerTest {

    @Test
    void verticalBandRejectsAlliesBelowPillarOrAboveStep() {
        assertTrue(SquadSpacingController.isWithinVerticalBand(64.0D, 64.0D));
        assertTrue(SquadSpacingController.isWithinVerticalBand(64.0D, 64.5D));
        assertFalse(SquadSpacingController.isWithinVerticalBand(66.0D, 64.0D));
        assertFalse(SquadSpacingController.isWithinVerticalBand(65.0D, 64.0D));
    }

    @Test
    void tangentialCandidateDeflectsUnitLengthForwardAroundBlockingAlly() {
        double[] left = new double[2];
        double[] right = new double[2];
        SquadSpacingController.computeTangentialCandidate(1.0D, 0.0D, 1.0D, 0.0D, 1, 0.85D, left);
        SquadSpacingController.computeTangentialCandidate(1.0D, 0.0D, 1.0D, 0.0D, -1, 0.85D, right);

        double leftLen = Math.hypot(left[0], left[1]);
        double rightLen = Math.hypot(right[0], right[1]);
        assertEquals(1.0D, leftLen, 1.0E-5D);
        assertEquals(1.0D, rightLen, 1.0E-5D);
        assertTrue(left[0] > 0.0D && right[0] > 0.0D);
        assertTrue(left[1] > 0.5D);
        assertTrue(right[1] < -0.5D);

        double[] zeroRel = new double[2];
        SquadSpacingController.computeTangentialCandidate(0.0D, 1.0D, 0.0D, 0.0D, 1, 0.85D, zeroRel);
        assertEquals(1.0D, Math.hypot(zeroRel[0], zeroRel[1]), 1.0E-5D);
        assertTrue(Double.isFinite(zeroRel[0]) && Double.isFinite(zeroRel[1]));
    }

    @Test
    void priorityTieBreakIsAntisymmetricForNonBuilders() {
        boolean aOverB = SquadSpacingController.hasPriorityOverSelf(10, 20, false, 5.0D, 5.0D);
        boolean bOverA = SquadSpacingController.hasPriorityOverSelf(20, 10, false, 5.0D, 5.0D);
        assertFalse(aOverB && bOverA);
        assertTrue(aOverB || bOverA);
    }
}
