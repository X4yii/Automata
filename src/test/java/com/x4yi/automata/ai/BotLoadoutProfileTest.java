package com.x4yi.automata.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BotLoadoutProfileTest {

    @Test
    void detectsUnarmedAndAntiAdaptationCapabilities() {
        BotLoadoutProfile unarmed = new BotLoadoutProfile(-1, -1, 1.0D, false, false, false, false, false);
        assertTrue(unarmed.isUnarmedOrSupportOnly());
        assertFalse(unarmed.hasAnyCombatWeapon());
        assertFalse(unarmed.hasAntiAdaptationFallback());

        BotLoadoutProfile singleSword = new BotLoadoutProfile(0, -1, 7.0D, false, false, true, true, false);
        assertFalse(singleSword.isUnarmedOrSupportOnly());
        assertTrue(singleSword.hasAnyCombatWeapon());
        assertFalse(singleSword.hasAntiAdaptationFallback());

        BotLoadoutProfile dualWeapon = new BotLoadoutProfile(0, 1, 7.0D, false, false, true, false, true);
        assertTrue(dualWeapon.hasAntiAdaptationFallback());

        BotLoadoutProfile bowOnly = new BotLoadoutProfile(-1, -1, 1.0D, true, false, false, false, false);
        assertFalse(bowOnly.isUnarmedOrSupportOnly());
        assertTrue(bowOnly.hasAntiAdaptationFallback());
    }
}
