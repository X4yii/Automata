package com.x4yi.automata.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.jupiter.api.Test;

class SrpCompatTest {

    public static final class MockSrpConfigWhiteTrue {
        public static String[] COTHImmuneList = {"minecraft:creeper"};
        public static boolean COTHImmuneListWhite = true;
    }

    public static final class MockSrpConfigWhiteFalse {
        public static String[] COTHImmuneList = {"minecraft:creeper"};
        public static boolean COTHImmuneListWhite = false;
    }

    @Test
    void updatesNativeCothImmuneListInBlacklistAndWhitelistModes() {
        String[] base = {"minecraft:villager_golem", "minecraft:creeper"};

        String[] added = SrpCompat.updateCothImmuneList(base, false, true);
        assertTrue(Arrays.asList(added).contains(SrpCompat.AUTOMATON_ENTITY_ID));

        String[] removed = SrpCompat.updateCothImmuneList(added, false, false);
        assertFalse(Arrays.asList(removed).contains(SrpCompat.AUTOMATON_ENTITY_ID));
        assertEquals(2, removed.length);

        String[] whitelistImmune = SrpCompat.updateCothImmuneList(added, true, true);
        assertFalse(Arrays.asList(whitelistImmune).contains(SrpCompat.AUTOMATON_ENTITY_ID));

        String[] whitelistSusceptible = SrpCompat.updateCothImmuneList(base, true, false);
        assertTrue(Arrays.asList(whitelistSusceptible).contains(SrpCompat.AUTOMATON_ENTITY_ID));
    }

    @Test
    void readsSrpWhiteFlagCorrectly() {
        assertTrue(SrpCompat.readInvertedFlag(MockSrpConfigWhiteTrue.class));
        assertFalse(SrpCompat.readInvertedFlag(MockSrpConfigWhiteFalse.class));
    }

    @Test
    void stripsTagWhenImmuneAndPreservesConversionProgressWhenSusceptible() {
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger(SrpCompat.SRP_COTH_IMMUNITY_TAG, 2);

        SrpCompat.applyNativeImmunityTag(data, true);
        assertFalse(data.hasKey(SrpCompat.SRP_COTH_IMMUNITY_TAG));

        SrpCompat.applyNativeImmunityTag(data, false);
        assertTrue(data.hasKey(SrpCompat.SRP_COTH_IMMUNITY_TAG));
        assertEquals(1, data.getInteger(SrpCompat.SRP_COTH_IMMUNITY_TAG));

        data.setInteger(SrpCompat.SRP_COTH_IMMUNITY_TAG, 2);
        SrpCompat.applyNativeImmunityTag(data, false);
        assertEquals(2, data.getInteger(SrpCompat.SRP_COTH_IMMUNITY_TAG));

        data.setInteger(SrpCompat.SRP_COTH_IMMUNITY_TAG, 11);
        SrpCompat.applyNativeImmunityTag(data, false);
        assertEquals(11, data.getInteger(SrpCompat.SRP_COTH_IMMUNITY_TAG));

        data.setInteger(SrpCompat.SRP_COTH_IMMUNITY_TAG, 0);
        SrpCompat.applyNativeImmunityTag(data, false);
        assertEquals(1, data.getInteger(SrpCompat.SRP_COTH_IMMUNITY_TAG));
    }

    @Test
    void detectsCothPotionKeyAndSrpConversionStackFrames() {
        assertTrue(SrpCompat.isCothPotionKey("srparasites", "coth"));
        assertTrue(SrpCompat.isCothPotionKey("srparasites", "COTH_Effect"));
        assertFalse(SrpCompat.isCothPotionKey("minecraft", "coth"));
        assertFalse(SrpCompat.isCothPotionKey("srparasites", "bleed"));

        StackTraceElement[] conversionTrace = {
                new StackTraceElement("com.x4yi.automata.entity.EntityAutomaton", "setDead", "EntityAutomaton.java", 1180),
                new StackTraceElement("net.minecraft.world.World", "removeEntity", "World.java", 1234),
                new StackTraceElement("com.dhanantry.scapeandrunparasites.util.ParasiteEventEntity", "spawnInsider", "ParasiteEventEntity.java", 110)
        };
        assertTrue(SrpCompat.isSrpConversionStackTrace(conversionTrace));

        StackTraceElement[] chunkUnloadTrace = {
                new StackTraceElement("com.x4yi.automata.entity.EntityAutomaton", "onRemovedFromWorld", "EntityAutomaton.java", 1200),
                new StackTraceElement("net.minecraft.world.World", "unloadEntities", "World.java", 1800)
        };
        assertFalse(SrpCompat.isSrpConversionStackTrace(chunkUnloadTrace));
    }

    @Test
    void resolvesSrpWeaponKindsAndBookOfVengeance() {
        assertEquals(SrpCompat.SrpWeaponKind.SCYTHE, SrpCompat.resolveSrpWeaponKindByPath("weapon_scythe"));
        assertEquals(SrpCompat.SrpWeaponKind.SCYTHE, SrpCompat.resolveSrpWeaponKindByPath("weapon_scythe_sentient"));
        assertEquals(SrpCompat.SrpWeaponKind.LANCE, SrpCompat.resolveSrpWeaponKindByPath("weapon_lance_sentient"));
        assertEquals(SrpCompat.SrpWeaponKind.CLEAVER, SrpCompat.resolveSrpWeaponKindByPath("weapon_cleaver"));
        assertEquals(SrpCompat.SrpWeaponKind.MAUL, SrpCompat.resolveSrpWeaponKindByPath("weapon_maul_sentient"));
        assertEquals(SrpCompat.SrpWeaponKind.BOW, SrpCompat.resolveSrpWeaponKindByPath("weapon_bow"));
        assertEquals(SrpCompat.SrpWeaponKind.BOOK_OF_VENGEANCE, SrpCompat.resolveSrpWeaponKindByPath("book_of_vengeance"));
        assertEquals(SrpCompat.SrpWeaponKind.BOOK_OF_VENGEANCE, SrpCompat.resolveSrpWeaponKindByPath("the_book_of_vengeance"));
        assertEquals(SrpCompat.SrpWeaponKind.NONE, SrpCompat.resolveSrpWeaponKindByPath("living_core"));
    }
}
