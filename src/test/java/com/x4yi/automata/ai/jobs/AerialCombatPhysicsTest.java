package com.x4yi.automata.ai.jobs;

import net.minecraft.util.math.BlockPos;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AerialCombatPhysicsTest {

    @Test
    void polearmInterceptGeometryStaysStrictlyInside3DAttackRange() {
        double scytheRange = 3.50D;
        double eyeHeight = 1.62D;
        double targetHeight = 1.80D;
        double interceptYOffset = targetHeight * 0.5D + 0.25D;
        double standOff = AerialMeleeCombatHandler.computePolearmInterceptStandOff(
                scytheRange, eyeHeight, targetHeight, interceptYOffset);
        double eyeDy = Math.max(0.0D, (interceptYOffset + eyeHeight) - targetHeight);
        double dist3D = Math.sqrt(standOff * standOff + eyeDy * eyeDy);
        assertTrue(dist3D < scytheRange - 0.15D, "Scythe 3D distance must stay comfortably inside reach: " + dist3D);

        double lanceRange = 4.50D;
        double lanceStandOff = AerialMeleeCombatHandler.computePolearmInterceptStandOff(
                lanceRange, eyeHeight, targetHeight, interceptYOffset);
        double lanceDist3D = Math.sqrt(lanceStandOff * lanceStandOff + eyeDy * eyeDy);
        assertTrue(lanceDist3D < lanceRange - 0.15D);
        assertTrue(lanceStandOff > standOff);
    }

    @Test
    void safeAerialYDoesNotTreatOverheadCeilingAsFloor() {
        double underCeiling = AerialFlightManeuvers.resolveSafeAerialY(70.0D, 64, 71);
        assertTrue(underCeiling <= 71.0D - AerialFlightManeuvers.CEILING_HEADROOM_MARGIN + 0.01D);
        double aboveFloor = AerialFlightManeuvers.resolveSafeAerialY(65.0D, 64, null);
        assertTrue(aboveFloor >= 66.0D);
    }

    @Test
    void hoverThrustYawUsesOrbitTangentWhenAtAnchor() {
        float tangentCw = AerialFlightManeuvers.computeHoverThrustYaw(0.0D, 0.0D, 0.05D, 0.0D, 1);
        float tangentCcw = AerialFlightManeuvers.computeHoverThrustYaw(0.0D, 0.0D, 0.05D, 0.0D, -1);
        assertTrue(Math.abs(tangentCw - tangentCcw) > 90.0F);
    }

    @Test
    void orbitalPrecessionCapsTangentialSpeedBelowHoverTerminalAndClampsSeparation() {
        double speedAt24m = 24.0D * AerialFormationCoordinator.computeClampedOrbitAngularSpeed(24.0D);
        assertTrue(speedAt24m <= AerialFormationCoordinator.MAX_ORBIT_TANGENTIAL_SPEED + 1.0E-6D);
        assertTrue(speedAt24m < 0.45D);

        double[] sep = {3.0D, 2.0D, 4.0D};
        AerialFormationCoordinator.clampSeparationOffset(
                sep,
                AerialFormationCoordinator.ALLY_SEPARATION_SCALE,
                AerialFormationCoordinator.MAX_ALLY_SEPARATION_OFFSET);
        double len = Math.sqrt(sep[0] * sep[0] + sep[1] * sep[1] + sep[2] * sep[2]);
        assertTrue(len <= AerialFormationCoordinator.MAX_ALLY_SEPARATION_OFFSET + 1.0E-6D);
    }

    @Test
    void combatLeashAndVerticalHazardBandEnforceBounds() {
        BlockPos anchor = new BlockPos(0, 64, 0);
        assertTrue(CombatJobSupport.isTargetWithinLeash(anchor, 16.0D, 18.0D, 64.0D, 0.0D));
        assertFalse(CombatJobSupport.isTargetWithinLeash(anchor, 16.0D, 25.0D, 64.0D, 0.0D));
        assertTrue(CombatJobSupport.isTargetWithinLeash(null, 16.0D, 100.0D, 64.0D, 0.0D));

        assertTrue(WavePredictionDodgeController.isWithinVerticalHazardBand(64.0D, 65.5D));
        assertFalse(WavePredictionDodgeController.isWithinVerticalHazardBand(75.0D, 64.0D));
        assertTrue(WavePredictionDodgeController.isWithinVerticalHazardBand(75.0D, Double.NaN));
    }
}
