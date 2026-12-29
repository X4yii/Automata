package com.x4yi.automata.world;

import java.util.List;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.DamageSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutomatonLifecycleGuardTest {

    @AfterEach
    void tearDown() {
        AutomatonLifecycleGuard.clearCaches();
    }

    @Test
    void srpConversionBlockedWhenCothImmuneEnabled() {
        AutomatonLifecycleGuard.RemovalReason reason =
                AutomatonLifecycleGuard.classifyServerSetDead(false, false, true, true);
        assertEquals(AutomatonLifecycleGuard.RemovalReason.EXTERNAL_UNAUTHORIZED, reason);
    }

    @Test
    void srpConversionAllowedOnlyWhenCothImmuneDisabled() {
        AutomatonLifecycleGuard.RemovalReason reason =
                AutomatonLifecycleGuard.classifyServerSetDead(false, false, false, true);
        assertEquals(AutomatonLifecycleGuard.RemovalReason.SRP_CONVERSION, reason);
    }

    @Test
    void forceTerminateTakesPrecedenceOverEverything() {
        AutomatonLifecycleGuard.RemovalReason reason =
                AutomatonLifecycleGuard.classifyServerSetDead(true, true, true, true);
        assertEquals(AutomatonLifecycleGuard.RemovalReason.FORCE_TERMINATED, reason);
    }

    @Test
    void sanitizeDamageRejectsNanNegativeAndCapsNonVoidInfinity() {
        assertEquals(0.0F, AutomatonLifecycleGuard.sanitizeDamageAmount(Float.NaN, 20.0F, 20.0F, DamageSource.GENERIC, false));
        assertEquals(0.0F, AutomatonLifecycleGuard.sanitizeDamageAmount(-5.0F, 20.0F, 20.0F, DamageSource.GENERIC, false));
        assertEquals(0.0F, AutomatonLifecycleGuard.sanitizeDamageAmount(Float.NEGATIVE_INFINITY, 20.0F, 20.0F, DamageSource.GENERIC, false));
        float capped = AutomatonLifecycleGuard.sanitizeDamageAmount(Float.POSITIVE_INFINITY, 15.0F, 20.0F, DamageSource.MAGIC, false);
        assertTrue(Float.isFinite(capped) && capped >= 20.0F);
        assertEquals(Float.POSITIVE_INFINITY, AutomatonLifecycleGuard.sanitizeDamageAmount(Float.POSITIVE_INFINITY, 20.0F, 20.0F, DamageSource.OUT_OF_WORLD, false));
        assertEquals(Float.MAX_VALUE, AutomatonLifecycleGuard.sanitizeDamageAmount(Float.MAX_VALUE, 20.0F, 20.0F, DamageSource.OUT_OF_WORLD, true));
    }

    @Test
    void blockedLogRateLimitHandlesCooldownAndWorldTimeReset() {
        UUID id = UUID.randomUUID();
        assertTrue(AutomatonLifecycleGuard.shouldLogBlockedRemoval(id, 1000L));
        assertFalse(AutomatonLifecycleGuard.shouldLogBlockedRemoval(id, 1000L));
        assertFalse(AutomatonLifecycleGuard.shouldLogBlockedRemoval(id, 1099L));
        assertTrue(AutomatonLifecycleGuard.shouldLogBlockedRemoval(id, 1100L));
        assertTrue(AutomatonLifecycleGuard.shouldLogBlockedRemoval(id, 50L));
    }

    @Test
    void registryDataToleratesCorruptAndIncompleteNbtEntries() {
        NBTTagCompound root = new NBTTagCompound();
        NBTTagList list = new NBTTagList();

        NBTTagCompound missingUuid = new NBTTagCompound();
        missingUuid.setString("Name", "Broken");
        list.appendTag(missingUuid);

        UUID validId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        NBTTagCompound unknownState = new NBTTagCompound();
        unknownState.setUniqueId("BotUUID", validId);
        unknownState.setUniqueId("OwnerUUID", ownerId);
        unknownState.setString("State", "NON_EXISTENT_STATE");
        unknownState.setInteger("Dim", -1);
        unknownState.setDouble("X", 12.5D);
        unknownState.setDouble("Y", 64.0D);
        unknownState.setDouble("Z", -44.25D);
        list.appendTag(unknownState);

        root.setTag("Records", list);

        AutomatonRegistryData data = new AutomatonRegistryData();
        data.readFromNBT(root);

        assertEquals(1, data.getTotalRecordCount());
        AutomatonRegistryRecord record = data.getRecord(validId);
        assertNotNull(record);
        assertEquals(AutomatonRegistryRecord.LifecycleState.UNLOADED, record.getState());
        assertEquals(-1, record.getDimension());

        NBTTagCompound roundTrip = data.writeToNBT(new NBTTagCompound());
        AutomatonRegistryData reloaded = new AutomatonRegistryData();
        reloaded.readFromNBT(roundTrip);
        List<AutomatonRegistryRecord> owned = reloaded.getRecordsForOwner(ownerId, false);
        assertEquals(1, owned.size());
        assertEquals(validId, owned.get(0).getBotUuid());
    }

    @Test
    void resolveExternalCallerSkipsInternalFrames() {
        StackTraceElement[] trace = new StackTraceElement[] {
                new StackTraceElement("java.lang.Thread", "getStackTrace", "Thread.java", 1),
                new StackTraceElement(AutomatonLifecycleGuard.class.getName(), "handleServerSetDead", "AutomatonLifecycleGuard.java", 99),
                new StackTraceElement(com.x4yi.automata.entity.EntityAutomaton.class.getName(), "setDead", "EntityAutomaton.java", 1300),
                new StackTraceElement("com.example.DespawnMod", "clearMobs", "DespawnMod.java", 42)
        };
        String caller = AutomatonLifecycleGuard.resolveExternalCaller(trace);
        assertEquals("com.example.DespawnMod#clearMobs:42", caller);
    }
}
