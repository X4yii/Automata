package com.x4yi.automata.ai.jobs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.util.math.Vec3d;

import org.junit.jupiter.api.Test;

import com.x4yi.automata.movement.AquaticMotionPolicy;

class AquaticCombatControllerTest {

    @Test
    void selectsSurfaceFireAgainstDryTargetsAndMeleeAgainstSubmergedTargetsWhenArmed() {
        assertEquals(
                AquaticCombatController.AquaticRangedMode.SURFACE_FIRE,
                AquaticCombatController.resolveAquaticRangedMode(true, true, false, false, 144.0D, true));
        assertEquals(
                AquaticCombatController.AquaticRangedMode.NONE,
                AquaticCombatController.resolveAquaticRangedMode(true, true, false, true, 144.0D, true));
        assertEquals(
                AquaticCombatController.AquaticRangedMode.NONE,
                AquaticCombatController.resolveAquaticRangedMode(true, true, true, false, 49.0D, true));
        assertEquals(
                AquaticCombatController.AquaticRangedMode.CLOSE_SUBMERGED_FIRE,
                AquaticCombatController.resolveAquaticRangedMode(true, false, true, false, 25.0D, true));
        assertEquals(
                AquaticCombatController.AquaticRangedMode.NONE,
                AquaticCombatController.resolveAquaticRangedMode(true, false, true, false, 49.0D, true));
    }

    @Test
    void differentiatesPlaystylesAndTurnWaitingInWater() {
        float[] polearmCooldownClose = AquaticCombatController.computePlaystyleApproachInputs(
                true, WeaponCombatProfile.WeaponCombatStyle.POLEARM_REACH, 9.0D, 25.0D, false, false, 1);
        assertTrue(polearmCooldownClose[0] < 0.0F);
        assertTrue(Math.abs(polearmCooldownClose[1]) >= 0.85F);

        float[] brawler = AquaticCombatController.computePlaystyleApproachInputs(
                true, WeaponCombatProfile.WeaponCombatStyle.RAPID_BRAWLER, 6.0D, 9.0D, false, false, -1);
        assertTrue(brawler[0] >= 0.95F);

        float[] waitingClose = AquaticCombatController.computePlaystyleApproachInputs(
                true, WeaponCombatProfile.WeaponCombatStyle.STANDARD_MELEE, 4.0D, 9.0D, true, true, 1);
        assertTrue(waitingClose[0] < 0.0F);
        assertTrue(Math.abs(waitingClose[1]) >= 0.85F);
    }

    @Test
    void computesDistinctSubmergedFlankTargetsClampedBelowSurface() {
        Vec3d slotA = AquaticCombatController.computeAquaticFlankTarget(
                10, 0.0D, 62.5D, 0.0D, 57.0D, 63.0D, 6.0D, true,
                WeaponCombatProfile.WeaponCombatStyle.POLEARM_REACH, 5.0D, false, 100L, 1);
        Vec3d slotB = AquaticCombatController.computeAquaticFlankTarget(
                12, 0.0D, 62.5D, 0.0D, 57.0D, 63.0D, 6.0D, true,
                WeaponCombatProfile.WeaponCombatStyle.POLEARM_REACH, 5.0D, false, 100L, 1);

        assertTrue(slotA.y <= 63.0D - AquaticMotionPolicy.SUBMERGED_SURFACE_CLEARANCE + 1.0E-6D);
        assertTrue(slotB.y <= 63.0D - AquaticMotionPolicy.SUBMERGED_SURFACE_CLEARANCE + 1.0E-6D);
        assertTrue(slotA.distanceTo(slotB) > 2.5D);
    }
}
