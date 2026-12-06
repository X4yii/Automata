package com.x4yi.automata.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class UsefulBackpackItemHandlerTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        Bootstrap.register();
    }

    @Test
    void respectsConfiguredDynamicSizeAndFlushesNbtImmediately() {
        ItemStack backpack = new ItemStack(Items.LEATHER);
        UsefulBackpackItemHandler handler = new UsefulBackpackItemHandler(backpack, 27);
        assertEquals(27, handler.getSlots());

        ItemStack apples = new ItemStack(Items.APPLE, 12);
        ItemStack rem = handler.insertItem(5, apples, false);
        assertTrue(rem.isEmpty());
        assertTrue(backpack.hasTagCompound());
        assertTrue(backpack.getTagCompound().hasKey("Items"));

        UsefulBackpackItemHandler reloaded = new UsefulBackpackItemHandler(backpack, 27);
        assertEquals(12, reloaded.getStackInSlot(5).getCount());
        assertEquals(Items.APPLE, reloaded.getStackInSlot(5).getItem());

        ItemStack extracted = reloaded.extractItem(5, 12, false);
        assertEquals(12, extracted.getCount());
        assertFalse(backpack.hasTagCompound() && backpack.getTagCompound().hasKey("Items"));
    }
}

