package com.x4yi.automata.ai.jobs;

import org.junit.jupiter.api.Test;

import com.x4yi.automata.ai.jobs.AerialCombatController.AerialTactic;
import com.x4yi.automata.ai.jobs.AerialCombatController.CombatUtilitySnapshot;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AerialCombatControllerTest {

    @Test
    void selectsContextualAerialTacticsAcrossAllScenarios() {
        assertEquals(
                AerialTactic.GROUND_ONLY,
                AerialCombatController.selectTactic(false, false, true, true, true));

        assertEquals(
                AerialTactic.EMERGENCY_LAND_LOW_SATIATION,
                AerialCombatController.selectTactic(true, false, true, false, true));

        assertEquals(
                AerialTactic.GROUND_ONLY,
                AerialCombatController.selectTactic(true, true, false, true, false));

        assertEquals(
                AerialTactic.AIR_VS_AIR_DOGFIGHT,
                AerialCombatController.selectTactic(true, true, true, true, false));

        assertEquals(
                AerialTactic.TACTICAL_LAND_TO_ENGAGE,
                AerialCombatController.selectTactic(true, true, true, false, true));

        assertEquals(
                AerialTactic.AERIAL_RETREAT_LOW_HEALTH,
                AerialCombatController.selectTactic(true, true, true, false, false, true));
    }

    @Test
    void archerUsesOverwatchInHordeOrObstructionAndStaysGroundedInCleanDuel() {
        CombatUtilitySnapshot cleanDuel = new CombatUtilitySnapshot();
        cleanDuel.hasUsableFlight = true;
        cleanDuel.canFly = true;
        cleanDuel.canSafeLand = true;
        cleanDuel.hasOpenSkyHeadroom = true;
        cleanDuel.hasReadyRanged = true;
        cleanDuel.canOverwatchTarget = true;
        cleanDuel.hasOverwatchSatiation = true;
        cleanDuel.distSq = 256.0D;
        cleanDuel.nearbyEnemyCount = 1;
        assertEquals(AerialTactic.GROUND_ONLY, AerialCombatController.selectTactic(cleanDuel, null));

        CombatUtilitySnapshot horde = new CombatUtilitySnapshot();
        horde.hasUsableFlight = true;
        horde.canFly = true;
        horde.canSafeLand = true;
        horde.hasOpenSkyHeadroom = true;
        horde.hasReadyRanged = true;
        horde.canOverwatchTarget = true;
        horde.hasOverwatchSatiation = true;
        horde.distSq = 144.0D;
        horde.nearbyEnemyCount = 4;
        horde.nearbyGroundAllies = 2;
        assertEquals(AerialTactic.AERIAL_RANGED_OVERWATCH, AerialCombatController.selectTactic(horde, null));

        CombatUtilitySnapshot obstructed = new CombatUtilitySnapshot();
        obstructed.hasUsableFlight = true;
        obstructed.canFly = true;
        obstructed.canSafeLand = true;
        obstructed.hasOpenSkyHeadroom = true;
        obstructed.hasReadyRanged = true;
        obstructed.canOverwatchTarget = true;
        obstructed.hasOverwatchSatiation = true;
        obstructed.lineOfFireObstructed = true;
        obstructed.distSq = 49.0D;
        obstructed.nearbyEnemyCount = 2;
        assertEquals(AerialTactic.AERIAL_RANGED_OVERWATCH, AerialCombatController.selectTactic(obstructed, null));

        obstructed.hasOverwatchSatiation = false;
        assertEquals(AerialTactic.GROUND_ONLY, AerialCombatController.selectTactic(obstructed, null));
    }

    @Test
    void meleeWithWingsNeverEntersOverwatchAgainstGroundEnemies() {
        CombatUtilitySnapshot meleeHorde = new CombatUtilitySnapshot();
        meleeHorde.hasUsableFlight = true;
        meleeHorde.canFly = true;
        meleeHorde.canSafeLand = true;
        meleeHorde.hasOpenSkyHeadroom = true;
        meleeHorde.hasReadyRanged = false;
        meleeHorde.canOverwatchTarget = true;
        meleeHorde.hasOverwatchSatiation = true;
        meleeHorde.distSq = 16.0D;
        meleeHorde.nearbyEnemyCount = 5;
        meleeHorde.nearbyGroundAllies = 3;
        assertEquals(AerialTactic.GROUND_ONLY, AerialCombatController.selectTactic(meleeHorde, null));
    }
}
