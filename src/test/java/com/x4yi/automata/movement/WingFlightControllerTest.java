package com.x4yi.automata.movement;

import org.junit.jupiter.api.Test;

import com.x4yi.automata.compat.flight.WingsFlightProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WingFlightControllerTest {

    @Test
    void matchesWingsFlightDefaultConstantsAndVerticalLift() {
        assertEquals(0.03F, WingsFlightProvider.MIN_SPEED);
        assertEquals(0.0715F, WingsFlightProvider.MAX_SPEED);
        assertEquals(0.05F, WingsFlightProvider.Y_BOOST);
        assertEquals(0.9F, WingsFlightProvider.FALL_REDUCTION);
        assertEquals(30.0F, WingsFlightProvider.PITCH_OFFSET);

        double[] levelFlight = WingsFlightProvider.computeFlightDelta(0.0F, 0.0F, 1.0F);
        assertTrue(levelFlight[1] > 0.05D);
        assertTrue(levelFlight[2] > 0.0D);

        double[] steepClimb = WingsFlightProvider.computeFlightDelta(0.0F, -60.0F, 1.0F);
        assertTrue(steepClimb[1] > levelFlight[1]);
    }
}
