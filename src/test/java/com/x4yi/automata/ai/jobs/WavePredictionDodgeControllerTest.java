package com.x4yi.automata.ai.jobs;

import com.x4yi.automata.coordination.SquadBlackboard;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WavePredictionDodgeControllerTest {

    @Test
    void computesPerpendicularEscapeOutOfWideShockwaveCorridor() {
        double[] esc = WavePredictionDodgeController.computeWaveEscapeVector(
                5.0D, 0.5D,
                0.0D, 0.0D,
                0.50D, 0.0D,
                3.1D,
                10);
        assertNotNull(esc);
        assertTrue(esc[1] > 0.8D);
        assertTrue(esc[0] <= 0.0D);
    }

    @Test
    void spreadsCenterlineSquadmatesByEntityParity() {
        double[] evenBot = WavePredictionDodgeController.computeWaveEscapeVector(
                5.0D, 0.0D,
                0.0D, 0.0D,
                1.0D, 0.0D,
                3.1D,
                2);
        double[] oddBot = WavePredictionDodgeController.computeWaveEscapeVector(
                5.0D, 0.0D,
                0.0D, 0.0D,
                1.0D, 0.0D,
                3.1D,
                3);
        assertNotNull(evenBot);
        assertNotNull(oddBot);
        assertTrue(evenBot[1] * oddBot[1] < 0.0D);
    }

    @Test
    void ignoresWavesMovingAwayOrOutsideCorridor() {
        assertNull(WavePredictionDodgeController.computeWaveEscapeVector(
                5.0D, 0.0D,
                0.0D, 0.0D,
                -1.0D, 0.0D,
                3.1D,
                1));

        assertNull(WavePredictionDodgeController.computeWaveEscapeVector(
                5.0D, 4.5D,
                0.0D, 0.0D,
                1.0D, 0.0D,
                3.1D,
                1));
    }

    @Test
    void squadBlackboardSharesAndExpiresHazardZones() {
        SquadBlackboard board = new SquadBlackboard();
        board.reportHazardZone(99, 10.0D, 20.0D, 1.0D, 0.0D, 3.1D, 100L, 15L);
        assertEquals(1, board.getActiveHazardZones(110L).size());
        assertEquals(0, board.getActiveHazardZones(115L).size());
    }
}

