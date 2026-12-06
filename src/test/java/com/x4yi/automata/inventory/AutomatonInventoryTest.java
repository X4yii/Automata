package com.x4yi.automata.inventory;

import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutomatonInventoryTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        Bootstrap.register();
    }

    @Test
    void scoresFoodsBySaturationFirstThenHungerAndPenalizesHarmfulFood() {
        float cookedBeef = AutomatonInventory.scoreFood(new ItemStack(Items.COOKED_BEEF));
        float bread = AutomatonInventory.scoreFood(new ItemStack(Items.BREAD));
        float rawBeef = AutomatonInventory.scoreFood(new ItemStack(Items.BEEF));
        float rottenFlesh = AutomatonInventory.scoreFood(new ItemStack(Items.ROTTEN_FLESH));

        assertTrue(cookedBeef > bread);
        assertTrue(bread > rawBeef);
        assertTrue(rawBeef > rottenFlesh);
    }

    @Test
    void consumeOneFoodSelectsBestFoodOverEarlierLowTierFood() {
        AutomatonInventory inv = new AutomatonInventory();
        inv.getMainInventory().setStackInSlot(0, new ItemStack(Items.ROTTEN_FLESH, 4));
        inv.getMainInventory().setStackInSlot(1, new ItemStack(Items.BREAD, 2));
        inv.getMainInventory().setStackInSlot(5, new ItemStack(Items.COOKED_BEEF, 2));

        ItemStack chosen = inv.consumeOneFood();
        assertEquals(Items.COOKED_BEEF, chosen.getItem());
        assertEquals(1, chosen.getCount());
        assertEquals(1, inv.getMainInventory().getStackInSlot(5).getCount());
    }
}

