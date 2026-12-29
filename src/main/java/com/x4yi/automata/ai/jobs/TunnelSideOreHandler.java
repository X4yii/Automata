package com.x4yi.automata.ai.jobs;

import java.util.ArrayDeque;
import java.util.Deque;

import javax.annotation.Nullable;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.TerrainBreaker;
import com.x4yi.automata.navigation.PackedPos;

final class TunnelSideOreHandler {

    private static final int MAX_SIDE_ORES = 12;

    private final Deque<BlockPos> queue = new ArrayDeque<>();

    void clear() {
        queue.clear();
    }

    int copyTo(long[] dest, int limit) {
        int written = 0;
        for (BlockPos ore : queue) {
            if (written >= limit) {
                return written;
            }
            dest[written++] = PackedPos.pack(ore.getX(), ore.getY(), ore.getZ());
        }
        return written;
    }

    boolean process(
            AutomatonAIContext ctx,
            WorldServer world,
            EntityAutomaton bot,
            @Nullable TunnelPlan plan,
            TunnelJob job,
            long lastProgressTick,
            long now) {
        while (!queue.isEmpty()) {
            BlockPos ore = queue.peekFirst();
            if (!world.isBlockLoaded(ore)) {
                queue.pollFirst();
                continue;
            }
            IBlockState state = world.getBlockState(ore);
            if (!ModdedOreCatalog.isOreBlock(world, ore, state)
                    || TerrainBreaker.hasUnsafeBreakNeighbor(world, ore)
                    || TerrainBreaker.isRouteCriticalProtected(bot, ore, now)
                    || !ClaimProtectionCompat.canModifyBlock(world, bot, ore)
                    || !JobBlockSupport.canHarvestBlockWithAvailableTool(bot, world, ore, state)) {
                queue.pollFirst();
                continue;
            }
            if (!JobBlockSupport.isWithinReach(bot, ore)) {
                BlockPos approach = plan != null ? plan.getStandPos() : JobBlockSupport.findNearestStandingSpot(world, ore);
                if (approach == null || now - lastProgressTick >= AutomataConfig.minerStallTimeoutTicks * 2L) {
                    queue.pollFirst();
                    job.markProgress(now);
                    continue;
                }
                if (!ctx.hasPendingPath() && !ctx.getMovement().hasActivePath() && !ctx.isGoalOnCooldown(approach, now)) {
                    TunnelPlan.requestTunnelPath(ctx, bot, approach);
                }
                return true;
            }
            if (!job.ensureReserved(ctx, ore)) {
                queue.pollFirst();
                continue;
            }
            ctx.stopNavigation();
            job.markProgress(now);
            if (JobBlockSupport.breakBlockWithBestTool(ctx, ore)) {
                job.releaseReserved(ctx);
                queue.pollFirst();
            }
            return true;
        }
        return false;
    }

    void enqueueFlankOres(WorldServer world, EntityAutomaton bot, @Nullable TunnelPlan plan, BlockPos feet, BlockPos head, long now) {
        if (plan == null) {
            return;
        }
        EnumFacing dir = plan.getDirection();
        BlockPos[] flanks = {
                feet.offset(dir.rotateYCCW()), feet.offset(dir.rotateY()),
                head.offset(dir.rotateYCCW()), head.offset(dir.rotateY()), head.up()
        };
        for (BlockPos pos : flanks) {
            if (queue.size() >= MAX_SIDE_ORES) {
                return;
            }
            if (!world.isBlockLoaded(pos) || queue.contains(pos)) {
                continue;
            }
            IBlockState state = world.getBlockState(pos);
            if (ModdedOreCatalog.isOreBlock(world, pos, state)
                    && !TerrainBreaker.hasUnsafeBreakNeighbor(world, pos)
                    && !TerrainBreaker.isRouteCriticalProtected(bot, pos, now)
                    && ClaimProtectionCompat.canModifyBlock(world, bot, pos)
                    && JobBlockSupport.canHarvestBlockWithAvailableTool(bot, world, pos, state)) {
                queue.addLast(pos.toImmutable());
            }
        }
    }
}
