package com.x4yi.automata.ai.jobs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.BlockLiquid;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

class ExcavationJobTest {

    @Test
    void protectsPlacedSupportBlocksFromImmediateReBreaking() {
        BlockPos botPos = new BlockPos(10, 65, 10);
        BlockPos underFeet = new BlockPos(10, 64, 10);
        BlockPos nearby = new BlockPos(11, 65, 10);

        LongOpenHashSet supports = new LongOpenHashSet();
        supports.add(underFeet.toLong());

        assertTrue(ExcavationJob.isSupportBlockProtected(botPos, underFeet, supports));
        assertFalse(ExcavationJob.isSupportBlockProtected(botPos, nearby, supports));
    }

    @Test
    void detectsOnlySourceLiquidsForSealing() {
        net.minecraft.init.Bootstrap.register();
        assertTrue(ExcavationJob.isSourceLiquid(Blocks.WATER.getDefaultState().withProperty(BlockLiquid.LEVEL, 0)));
        assertTrue(ExcavationJob.isSourceLiquid(Blocks.LAVA.getDefaultState().withProperty(BlockLiquid.LEVEL, 0)));
        assertFalse(ExcavationJob.isSourceLiquid(Blocks.WATER.getDefaultState().withProperty(BlockLiquid.LEVEL, 3)));
        assertFalse(ExcavationJob.isSourceLiquid(Blocks.STONE.getDefaultState()));
        assertFalse(ExcavationJob.isSourceLiquid(Blocks.AIR.getDefaultState()));
    }

    @Test
    void rebuildsQueueOnlyAfterTwoSecondsWithoutProgress() {
        assertFalse(ExcavationJob.shouldRebuildOnStagnation(100L, Long.MIN_VALUE));
        assertFalse(ExcavationJob.shouldRebuildOnStagnation(139L, 100L));
        assertTrue(ExcavationJob.shouldRebuildOnStagnation(140L, 100L));
    }
}
