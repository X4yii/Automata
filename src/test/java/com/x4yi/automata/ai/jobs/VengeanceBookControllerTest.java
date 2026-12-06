package com.x4yi.automata.ai.jobs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VengeanceBookControllerTest {

    @Test
    void rejectsCliffTargetsBelowBotAndAllowsAerialTargets() {
        assertFalse(VengeanceBookController.isValidSlamGeometry(80.0D, 74.0D, false, false));
        assertTrue(VengeanceBookController.isValidSlamGeometry(80.0D, 78.0D, false, false));
        assertTrue(VengeanceBookController.isValidSlamGeometry(80.0D, 83.0D, false, false));
        assertTrue(VengeanceBookController.isValidSlamGeometry(80.0D, 95.0D, true, false));
        assertTrue(VengeanceBookController.isValidSlamGeometry(80.0D, 65.0D, true, false));
    }

    @Test
    void conservesBookAgainstEasyLowHealthTargetsWhenAlternativeWeaponExists() {
        assertTrue(VengeanceBookController.shouldConserveBookAgainstEasyTarget(
                20.0F, false, false, true, 7.0D));
        assertFalse(VengeanceBookController.shouldConserveBookAgainstEasyTarget(
                80.0F, false, false, true, 7.0D));
        assertFalse(VengeanceBookController.shouldConserveBookAgainstEasyTarget(
                16.0F, false, true, true, 7.0D));
        assertFalse(VengeanceBookController.shouldConserveBookAgainstEasyTarget(
                18.0F, true, false, true, 7.0D));
        assertFalse(VengeanceBookController.shouldConserveBookAgainstEasyTarget(
                15.0F, false, false, false, 2.0D));
    }
}
