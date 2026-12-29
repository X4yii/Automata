package com.x4yi.automata.movement;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.jupiter.api.Test;

import com.x4yi.automata.compat.flight.WingsFlightProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlightControllerTest {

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

    @Test
    void analyticEquilibriumPitchCancelsGravityAcrossThrottles() {
        float fullThrottlePitch = FlightController.computeEquilibriumPitchDeg(1.0F);
        double[] fullDelta = WingsFlightProvider.computeFlightDelta(0.0F, fullThrottlePitch, 1.0F);
        assertEquals(WingsFlightProvider.HOVER_EQUILIBRIUM_DY, fullDelta[1], 0.002D);

        float hoverThrottlePitch = FlightController.computeEquilibriumPitchDeg(0.38F);
        double[] hoverDelta = WingsFlightProvider.computeFlightDelta(0.0F, hoverThrottlePitch, 0.38F);
        assertEquals(WingsFlightProvider.HOVER_EQUILIBRIUM_DY, hoverDelta[1], 0.002D);
    }

    @Test
    void persistsFlightAndGlideStateAcrossNbtRoundTrip() {
        FlightController controller = new FlightController();
        controller.commandFlight(100L, true, 1.0F);
        assertTrue(controller.isFlying());
        assertTrue(controller.isGlideDescentArmed());
        assertFalse(controller.isFlightTimedOut(100L + FlightController.FLIGHT_COMMAND_TIMEOUT_TICKS - 1L));
        assertTrue(controller.isFlightTimedOut(100L + FlightController.FLIGHT_COMMAND_TIMEOUT_TICKS + 1L));

        NBTTagCompound tag = new NBTTagCompound();
        controller.writeToNBT(tag);

        FlightController restored = new FlightController();
        restored.readFromNBT(tag);
        assertFalse(restored.isFlying());
        assertTrue(restored.isGlideDescentArmed());

        controller.setFlying(false);
        assertFalse(controller.isFlying());
        assertTrue(controller.isGlideDescentArmed());
        NBTTagCompound glideTag = new NBTTagCompound();
        controller.writeToNBT(glideTag);
        restored.readFromNBT(glideTag);
        assertFalse(restored.isFlying());
        assertTrue(restored.isGlideDescentArmed());
    }

    @Test
    void hoverFlightTracksThrustDirectionOverride() {
        FlightController controller = new FlightController();
        controller.commandHoverFlight(50L, 120.0F, -10.0F, 0.38F);
        assertTrue(controller.isFlying());
        assertTrue(controller.isThrustDirectionOverride());
        assertEquals(120.0F, controller.getThrustYawDeg(), 0.01F);

        controller.resetAll();
        assertFalse(controller.isFlying());
        assertFalse(controller.isGlideDescentArmed());
        assertFalse(controller.isThrustDirectionOverride());
    }
}
