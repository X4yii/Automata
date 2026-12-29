package com.x4yi.automata.ai;

import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.inventory.AutomatonInventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Compatibility13NbtTest {

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        Bootstrap.register();
    }

    @Test
    void preserves13AssignedJobsAndZonesOnUpgrade() {
        NBTTagCompound legacyDefend = new NBTTagCompound();
        legacyDefend.setString("JobType", "automata:defend");
        BlockPos p1 = new BlockPos(12, 64, -30);
        BlockPos p2 = new BlockPos(28, 72, -10);
        legacyDefend.setLong("Pos1", p1.toLong());
        legacyDefend.setLong("Pos2", p2.toLong());

        AutomatonTaskConfig cfg = new AutomatonTaskConfig();
        cfg.deserializeNBT(legacyDefend);
        assertEquals(AutomatonBuiltInJobs.GUARD, cfg.getJobId());
        assertEquals(p1, cfg.getPos1());
        assertEquals(p2, cfg.getPos2());

        NBTTagCompound legacyCrazy = new NBTTagCompound();
        legacyCrazy.setString("JobType", "automata:crazy_defend");
        cfg.deserializeNBT(legacyCrazy);
        assertEquals(AutomatonBuiltInJobs.AGGRESSIVE_GUARD, cfg.getJobId());
    }

    @Test
    void preserves13InventoryMainBackpackAndRawBaublesNbt() {
        AutomatonInventory original = new AutomatonInventory();
        original.getMainInventory().setStackInSlot(0, new ItemStack(Items.DIAMOND_PICKAXE, 1));
        original.getMainInventory().setStackInSlot(9, new ItemStack(Items.BREAD, 16));
        NBTTagCompound saved = original.serializeNBT();
        NBTTagCompound fakeBaubles = new NBTTagCompound();
        fakeBaubles.setString("CustomBaubleData", "ring_of_haste");
        saved.setTag("Baubles", fakeBaubles);

        AutomatonInventory restored = new AutomatonInventory();
        restored.deserializeNBT(saved);

        ItemStack pick = restored.getMainInventory().getStackInSlot(0);
        ItemStack bread = restored.getMainInventory().getStackInSlot(9);
        assertFalse(pick.isEmpty());
        assertEquals(Items.DIAMOND_PICKAXE, pick.getItem());
        assertEquals(Items.BREAD, bread.getItem());
        assertEquals(16, bread.getCount());

        NBTTagCompound reserialized = restored.serializeNBT();
        assertTrue(reserialized.hasKey("Baubles"));
        assertEquals("ring_of_haste", reserialized.getCompoundTag("Baubles").getString("CustomBaubleData"));
    }
}
