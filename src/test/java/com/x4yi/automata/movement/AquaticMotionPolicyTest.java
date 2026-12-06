package com.x4yi.automata.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.x4yi.automata.compat.AquaAcrobaticsCompat;

class AquaticMotionPolicyTest {

    @Test
    void breathingHysteresisStaysLatchedAcrossSlowAirReplenish() {
        boolean surfacing = AquaticMotionPolicy.updateAirSurfaceHysteresis(
                false, 80, true, false, false, false, true);
        assertFalse(surfacing);

        surfacing = AquaticMotionPolicy.updateAirSurfaceHysteresis(
                false, 75, true, false, false, false, true);
        assertTrue(surfacing);

        for (int air = 79; air < 270; air += 4) {
            surfacing = AquaticMotionPolicy.updateAirSurfaceHysteresis(
                    surfacing, air, true, false, false, false, true);
            assertTrue(surfacing, "must keep breathing until slowAirReplenish reaches 270 (air=" + air + ")");
        }

        surfacing = AquaticMotionPolicy.updateAirSurfaceHysteresis(
                surfacing, 270, true, false, false, false, true);
        assertFalse(surfacing);
    }

    @Test
    void waterBreathingAndBubbleColumnsSuppressAirSurfacingAndEmergency() {
        assertFalse(AquaticMotionPolicy.updateAirSurfaceHysteresis(true, 10, true, true, false, false, true));
        assertFalse(AquaticMotionPolicy.updateAirSurfaceHysteresis(false, 10, true, false, true, false, true));
        assertTrue(AquaticMotionPolicy.updateAirSurfaceHysteresis(true, 10, true, false, true, false, true));
        assertFalse(AquaticMotionPolicy.updateAirSurfaceHysteresis(true, 270, true, false, true, false, true));
        assertFalse(AquaticMotionPolicy.isAirEmergency(10, true, true, false, true));
        assertFalse(AquaticMotionPolicy.isAirEmergency(10, true, false, true, true));
        assertTrue(AquaticMotionPolicy.isAirEmergency(40, true, false, false, false));
        assertTrue(AquaticMotionPolicy.isAirEmergency(70, true, false, false, true));
        assertFalse(AquaticMotionPolicy.isAirEmergency(70, true, false, false, false));
    }

    @Test
    void shallowPuddleNeverTriggersSwimPoseOrDeepWaterCombat() {
        assertFalse(AquaticMotionPolicy.shouldSwimPose(
                true, false, true, false, 1.0D, true, false, false, true, false, false, false));
        assertFalse(AquaticMotionPolicy.isDeepWaterContext(true, false, false, 1.0D, true));

        assertTrue(AquaticMotionPolicy.shouldSwimPose(
                true, false, true, false, 2.0D, true, false, false, true, false, false, false));
        assertTrue(AquaticMotionPolicy.isDeepWaterContext(true, false, false, 2.0D, true));

        assertFalse(AquaticMotionPolicy.shouldSwimPose(
                true, true, true, true, 3.0D, true, true, false, true, false, false, false));
        assertTrue(AquaticMotionPolicy.shouldSwimPose(
                true, true, true, true, 3.0D, true, true, false, false, false, false, false));
        assertTrue(AquaticMotionPolicy.shouldSwimPose(
                true, true, true, true, 3.0D, true, true, true, true, false, false, false));
    }

    @Test
    void submergedCruiseKeepsBotBelowSurfaceUnlessExitingToDryShore() {
        double surfaceY = 63.0D;
        double floorY = 58.0D;
        double cruiseY = AquaticMotionPolicy.computeSubmergedCruiseY(63.0D, floorY, surfaceY, 5.0D, false);
        assertTrue(cruiseY <= surfaceY - AquaticMotionPolicy.SUBMERGED_SURFACE_CLEARANCE + 1.0E-6D);
        assertTrue(cruiseY >= floorY + AquaticMotionPolicy.FLOOR_CLEARANCE - 1.0E-6D);

        double shoreExitY = AquaticMotionPolicy.computeSubmergedCruiseY(63.5D, floorY, surfaceY, 5.0D, true);
        assertEquals(63.5D, shoreExitY, 1.0E-6D);
    }

    @Test
    void blocksUpwardLookThrustAtSurfaceUnlessJumpingOrBreathing() {
        assertFalse(AquaticMotionPolicy.shouldAllowVerticalLookThrust(0.35D, false, false, false));
        assertTrue(AquaticMotionPolicy.shouldAllowVerticalLookThrust(0.35D, false, false, true));
        assertTrue(AquaticMotionPolicy.shouldAllowVerticalLookThrust(0.35D, true, false, false));
        assertTrue(AquaticMotionPolicy.shouldAllowVerticalLookThrust(0.35D, false, true, false));
        assertTrue(AquaticMotionPolicy.shouldAllowVerticalLookThrust(-0.20D, false, false, false));
    }

    @Test
    void calmSurfaceBreathingAscendsUnderwaterAndSettlesAtSurfaceForStandingAndSwimming() {
        double rising = AquaticMotionPolicy.computeSurfaceBreathingMotionY(true, 0.0D, 60.0D, 63.0D, 1.62F);
        assertTrue(rising >= 0.10D);

        double calmStanding = AquaticMotionPolicy.computeSurfaceBreathingMotionY(false, 0.12D, 61.50D, 63.0D, 1.62F);
        assertTrue(calmStanding <= 0.025D);
        assertTrue(calmStanding >= -0.02D);

        double calmSwimming = AquaticMotionPolicy.computeSurfaceBreathingMotionY(false, 0.02D, 62.72D, 63.0D, 0.40F);
        assertTrue(calmSwimming >= -0.02D);
        assertTrue(calmSwimming <= 0.025D);
    }

    @Test
    void submergedWaterWaypointAcceptsCruiseDepthOffsetWithoutStalling() {
        assertTrue(HumanMovementController.hasReachedWaterWaypoint(0.50D, 0.95D));
        assertTrue(HumanMovementController.hasReachedWaterWaypoint(0.50D, 1.25D));
        assertFalse(HumanMovementController.hasReachedWaterWaypoint(0.50D, 1.60D));
        assertFalse(HumanMovementController.hasReachedWaterWaypoint(1.20D, 0.90D));
    }

    @Test
    void swimHeadPitchLerpsTowardForwardSwimmingAngle() {
        float unchanged = AquaAcrobaticsCompat.lerpSwimHeadPitchRad(0.0F, 0.5F);
        assertEquals(0.5F, unchanged, 1.0E-5F);

        float fullSwim = AquaAcrobaticsCompat.lerpSwimHeadPitchRad(1.0F, 0.5F);
        assertEquals(-0.7853982F, fullSwim, 1.0E-4F);
    }
}
