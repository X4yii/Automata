package com.x4yi.automata.ai.jobs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.BlockLiquid;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.navigation.PackedPos;

class ExcavationJobTest {

    @Test
    void protectsPlacedSupportBlocksFromImmediateReBreaking() {
        BlockPos botPos = new BlockPos(10, 65, 10);
        BlockPos underFeet = new BlockPos(10, 64, 10);
        BlockPos nearby = new BlockPos(11, 65, 10);

        LongOpenHashSet supports = new LongOpenHashSet();
        supports.add(underFeet.toLong());

        assertTrue(ExcavationTargetSelector.isSupportBlockProtected(botPos, underFeet, supports));
        assertFalse(ExcavationTargetSelector.isSupportBlockProtected(botPos, nearby, supports));
    }

    @Test
    void detectsOnlySourceLiquidsForSealing() {
        net.minecraft.init.Bootstrap.register();
        assertTrue(ExcavationLiquidHelper.isSourceLiquid(Blocks.WATER.getDefaultState().withProperty(BlockLiquid.LEVEL, 0)));
        assertTrue(ExcavationLiquidHelper.isSourceLiquid(Blocks.LAVA.getDefaultState().withProperty(BlockLiquid.LEVEL, 0)));
        assertFalse(ExcavationLiquidHelper.isSourceLiquid(Blocks.WATER.getDefaultState().withProperty(BlockLiquid.LEVEL, 3)));
        assertFalse(ExcavationLiquidHelper.isSourceLiquid(Blocks.STONE.getDefaultState()));
        assertFalse(ExcavationLiquidHelper.isSourceLiquid(Blocks.AIR.getDefaultState()));
    }

    @Test
    void rebuildsQueueOnlyAfterConfiguredStallTimeoutWithoutProgress() {
        long timeout = AutomataConfig.minerStallTimeoutTicks;
        assertFalse(ExcavationJob.shouldRebuildOnStagnation(100L, Long.MIN_VALUE));
        assertFalse(ExcavationJob.shouldRebuildOnStagnation(100L + timeout - 1L, 100L));
        assertTrue(ExcavationJob.shouldRebuildOnStagnation(100L + timeout, 100L));
    }

    @Test
    void excavationScorerPrefersContiguousNearbyBlockAndPenalizesHighOverheadBlocks() {
        BlockPos anchor = new BlockPos(10, 64, 10);
        double near = ExcavationTargetSelector.scoreCandidate(10.5D, 64.0D, 10.5D, anchor, 11, 64, 10, 64, true);
        double farCorner = ExcavationTargetSelector.scoreCandidate(10.5D, 64.0D, 10.5D, anchor, 40, 64, 40, 64, false);
        double lowerLayer = ExcavationTargetSelector.scoreCandidate(10.5D, 64.0D, 10.5D, anchor, 11, 63, 10, 64, true);
        double sameLevelHorizontal = ExcavationTargetSelector.scoreCandidate(10.5D, 64.0D, 10.5D, anchor, 18, 64, 10, 64, false);
        double highOverhead = ExcavationTargetSelector.scoreCandidate(10.5D, 64.0D, 10.5D, anchor, 11, 70, 10, 70, false);
        assertTrue(near < farCorner);
        assertTrue(near < lowerLayer);
        assertTrue(sameLevelHorizontal < highOverhead);
    }

    @Test
    void allyFootprintDetectionCoversEdgeStandingHitboxAcrossAdjacentBlocks() {
        AxisAlignedBB edgeStand = new AxisAlignedBB(9.75D, 65.0D, 10.2D, 10.35D, 66.8D, 10.8D);
        long[] buf = new long[8];
        int count = ExcavationTargetSelector.collectAllyFootprint(edgeStand, buf, 0);
        assertEquals(2, count);
        long leftBlock = PackedPos.pack(9, 64, 10);
        long rightBlock = PackedPos.pack(10, 64, 10);
        assertTrue((buf[0] == leftBlock && buf[1] == rightBlock) || (buf[0] == rightBlock && buf[1] == leftBlock));
    }

    @Test
    void tunnelJobExportsPlannedBreakTargetsForDevStaffGlRendering() {
        TunnelJob job = new TunnelJob();
        int len = job.startPlan(new BlockPos(0, 40, 0), EnumFacing.EAST, 6);
        assertEquals(6, len);
        long[] dest = new long[8];
        int written = job.copyPlannedBreakTargets(dest, 8);
        assertEquals(8, written);
        assertEquals(PackedPos.pack(0, 41, 0), dest[0]);
        assertEquals(PackedPos.pack(0, 40, 0), dest[1]);
        assertEquals(PackedPos.pack(1, 41, 0), dest[2]);
        assertEquals(PackedPos.pack(1, 40, 0), dest[3]);
    }
}
