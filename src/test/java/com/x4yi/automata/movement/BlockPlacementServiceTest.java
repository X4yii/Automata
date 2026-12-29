package com.x4yi.automata.movement;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.x4yi.automata.movement.construction.ScaffoldPolicy;

class BlockPlacementServiceTest {

    @BeforeAll
    static void initBootstrap() {
        Bootstrap.register();
    }

    @Test
    void rejectsUnsafeBlocksAndAcceptsSolidScaffoldBlocks() {
        assertTrue(ScaffoldPolicy.isValidScaffoldBlock(new ItemStack(Blocks.COBBLESTONE)));
        assertTrue(ScaffoldPolicy.isValidScaffoldBlock(new ItemStack(Blocks.DIRT)));
        assertTrue(ScaffoldPolicy.isValidScaffoldBlock(new ItemStack(Blocks.PLANKS)));

        assertFalse(ScaffoldPolicy.isValidScaffoldBlock(ItemStack.EMPTY));
        assertFalse(ScaffoldPolicy.isValidScaffoldBlock(new ItemStack(Blocks.SAND)));
        assertFalse(ScaffoldPolicy.isValidScaffoldBlock(new ItemStack(Blocks.GRAVEL)));
        assertFalse(ScaffoldPolicy.isValidScaffoldBlock(new ItemStack(Blocks.TORCH)));
        assertFalse(ScaffoldPolicy.isValidScaffoldBlock(new ItemStack(Blocks.SAPLING)));
        assertFalse(ScaffoldPolicy.isValidScaffoldBlock(new ItemStack(Blocks.CHEST)));
        assertFalse(ScaffoldPolicy.isValidScaffoldBlock(new ItemStack(Blocks.STONE_SLAB)));
        assertFalse(ScaffoldPolicy.isValidScaffoldBlock(new ItemStack(Blocks.BEDROCK)));
    }
}

