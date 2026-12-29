package com.x4yi.automata.ai.jobs;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.TerrainBreaker;
import com.x4yi.automata.navigation.PathfindingSettings;

final class MineVeinHelper {

    static final int MIN_SCAN_RADIUS = 4;
    static final int MAX_SCAN_RADIUS = 48;
    static final int MAX_VEIN_BLOCKS = 64;

    private MineVeinHelper() {}

    static JobBlockSupport.AreaBounds resolveMineBounds(BlockPos center, int configuredRadius) {
        int radius = Math.max(MIN_SCAN_RADIUS, Math.min(MAX_SCAN_RADIUS, configuredRadius));
        return new JobBlockSupport.AreaBounds(
                center.getX() - radius,
                Math.max(0, center.getY() - radius),
                center.getZ() - radius,
                center.getX() + radius,
                Math.min(255, center.getY() + radius),
                center.getZ() + radius);
    }

    static boolean hasReachableApproach(WorldServer world, EntityAutomaton bot, boolean allowScaffolding, BlockPos ore) {
        if (JobBlockSupport.isWithinReach(bot, ore)) {
            return true;
        }
        if (JobBlockSupport.findNearestStandingSpot(world, ore) != null) {
            return true;
        }
        return allowScaffolding && JobBlockSupport.findScaffoldApproachSpot(world, bot, ore) != null;
    }

    static boolean isValidTarget(
            AutomatonAIContext ctx,
            WorldServer world,
            EntityAutomaton bot,
            @Nullable EntityPlayer owner,
            AreaBlacklistTracker blacklist,
            boolean commandedVeinActive,
            BlockPos pos,
            int maxDigDepth,
            long now) {
        if (!world.isBlockLoaded(pos)
                || blacklist.isBlacklisted(pos, now)
                || ctx.isGoalOnCooldown(pos, now)
                || JobReservationHelper.isBlockedByOther(ctx, pos, now, true)) {
            return false;
        }
        if (!commandedVeinActive && owner != null) {
            double leashSq = (double) AutomataConfig.mineOwnerLeash * (double) AutomataConfig.mineOwnerLeash;
            if (owner.getDistanceSqToCenter(pos) > leashSq) {
                return false;
            }
        }
        IBlockState state = world.getBlockState(pos);
        return ModdedOreCatalog.isOreBlock(world, pos, state)
                && !TerrainBreaker.hasUnsafeBreakNeighbor(world, pos)
                && ClaimProtectionCompat.canModifyBlock(world, bot, pos)
                && JobBlockSupport.canHarvestBlockWithAvailableTool(bot, world, pos, state)
                && TargetScorer.hasExposedOrShallowAccess(world, bot, pos, maxDigDepth);
    }

    @Nullable
    static BlockPos pollNextValidVeinOre(
            AutomatonAIContext ctx,
            WorldServer world,
            EntityAutomaton bot,
            @Nullable EntityPlayer owner,
            AreaBlacklistTracker blacklist,
            Deque<BlockPos> activeVeinQueue,
            boolean commandedVeinActive,
            int maxDigDepth,
            long now) {
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        Iterator<BlockPos> iterator = activeVeinQueue.iterator();
        while (iterator.hasNext()) {
            BlockPos candidate = iterator.next();
            if (!world.isBlockLoaded(candidate)) {
                continue;
            }
            IBlockState state = world.getBlockState(candidate);
            if (!ModdedOreCatalog.isOreBlock(world, candidate, state)
                    || TerrainBreaker.hasUnsafeBreakNeighbor(world, candidate)
                    || !ClaimProtectionCompat.canModifyBlock(world, bot, candidate)) {
                iterator.remove();
                continue;
            }
            if (!commandedVeinActive && owner != null) {
                double leashSq = (double) AutomataConfig.mineOwnerLeash * (double) AutomataConfig.mineOwnerLeash;
                if (owner.getDistanceSqToCenter(candidate) > leashSq) {
                    iterator.remove();
                    continue;
                }
            }
            if (blacklist.isBlacklisted(candidate, now)
                    || ctx.isGoalOnCooldown(candidate, now)
                    || JobReservationHelper.isBlockedByOther(ctx, candidate, now, true)
                    || !JobBlockSupport.canHarvestBlockWithAvailableTool(bot, world, candidate, state)
                    || !TargetScorer.hasExposedOrShallowAccess(world, bot, candidate, maxDigDepth)
                    || !hasReachableApproach(world, bot, ctx.getTaskConfig().isAllowScaffolding(), candidate)) {
                continue;
            }
            double score = TargetScorer.score(world, bot, candidate);
            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        if (best != null && JobBlockSupport.tryReserve(ctx, best)) {
            activeVeinQueue.remove(best);
            return best;
        }
        return null;
    }

    static List<BlockPos> collectContiguousVein(WorldServer world, BlockPos origin, int maxBlocks) {
        List<BlockPos> result = new ArrayList<>();
        if (!world.isBlockLoaded(origin) || !ModdedOreCatalog.isOreBlock(world, origin, world.getBlockState(origin))) {
            return result;
        }
        ArrayDeque<BlockPos> bfs = new ArrayDeque<>();
        Set<BlockPos> visited = new HashSet<>();
        BlockPos start = origin.toImmutable();
        bfs.add(start);
        visited.add(start);
        while (!bfs.isEmpty() && result.size() < maxBlocks) {
            BlockPos current = bfs.pollFirst();
            result.add(current);
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        BlockPos neighbor = current.add(dx, dy, dz);
                        if (visited.contains(neighbor) || !world.isBlockLoaded(neighbor)) {
                            continue;
                        }
                        if (ModdedOreCatalog.isOreBlock(world, neighbor, world.getBlockState(neighbor))) {
                            BlockPos immutable = neighbor.toImmutable();
                            visited.add(immutable);
                            bfs.addLast(immutable);
                        }
                    }
                }
            }
        }
        return result;
    }

    static boolean isAdjacentInVein(BlockPos a, BlockPos b) {
        int dx = Math.abs(a.getX() - b.getX());
        int dy = Math.abs(a.getY() - b.getY());
        int dz = Math.abs(a.getZ() - b.getZ());
        return (dx <= 1 && dy <= 1 && dz <= 1) && (dx + dy + dz > 0);
    }

    static boolean hasExposedFace(WorldServer world, BlockPos pos) {
        for (EnumFacing face : EnumFacing.VALUES) {
            BlockPos neighbor = pos.offset(face);
            if (!world.isBlockLoaded(neighbor)) {
                continue;
            }
            IBlockState neighborState = world.getBlockState(neighbor);
            if (world.isAirBlock(neighbor) || neighborState.getCollisionBoundingBox(world, neighbor) == null) {
                return true;
            }
        }
        return false;
    }

    static boolean canBreakSightBlocker(WorldServer world, EntityAutomaton bot, BlockPos blocker, IBlockState state, long now) {
        return state.getBlockHardness(world, blocker) >= 0.0F
                && !AutomataConfig.isBlockBlacklisted(state.getBlock())
                && ClaimProtectionCompat.canModifyBlock(world, bot, blocker)
                && !TerrainBreaker.hasUnsafeBreakNeighbor(world, blocker)
                && !TerrainBreaker.isRouteCriticalProtected(bot, blocker, now);
    }

    static boolean handleSightBlocker(
            AutomatonAIContext ctx,
            WorldServer world,
            EntityAutomaton bot,
            BlockPos target,
            Deque<BlockPos> activeVeinQueue,
            MineJob job,
            long now) {
        BlockPos blocker = JobBlockSupport.findBlockingBlockOnSight(bot, world, target);
        if (blocker == null) {
            return false;
        }
        IBlockState blockerState = world.getBlockState(blocker);
        if (ModdedOreCatalog.isOreBlock(world, blocker, blockerState)) {
            JobBlockSupport.release(ctx, target);
            if (!activeVeinQueue.contains(target)) {
                activeVeinQueue.addLast(target.toImmutable());
            }
            job.selectTarget(blocker.toImmutable(), bot, now);
            return true;
        }
        if (canBreakSightBlocker(world, bot, blocker, blockerState, now)) {
            ctx.stopNavigation();
            job.markProgress(now);
            JobBlockSupport.breakBlockWithBestTool(ctx, blocker);
            return true;
        }
        job.failTarget(ctx, target, now);
        return true;
    }

    @Nullable
    static BlockPos requestOreApproach(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot, BlockPos target, boolean canStand, long now) {
        BlockPos stand = JobBlockSupport.findNearestStandingSpot(world, target);
        if (stand == null && ctx.getTaskConfig().isAllowScaffolding()) {
            stand = JobBlockSupport.findScaffoldApproachSpot(world, bot, target);
        }
        if (stand == null || ctx.isGoalOnCooldown(stand, now)
                || (canStand && bot.getDistanceSqToCenter(stand) <= 2.25D && !ctx.getMovement().hasActivePath())) {
            return null;
        }
        int scaffolds = EquipmentSelector.countScaffoldBlocks(bot);
        boolean allowBreak = AutomataConfig.allowTerrainModificationInPathing && ctx.getTaskConfig().isAllowBreakThrough();
        boolean allowScaffold = AutomataConfig.allowTerrainModificationInPathing
                && ctx.getTaskConfig().isAllowScaffolding() && scaffolds > 0;
        ctx.requestPathTo(stand, true, new PathfindingSettings(
                allowBreak, ctx.getTaskConfig().isAllowParkour(), allowScaffold,
                PathfindingSettings.DEFAULT_MAX_NODES, PathfindingSettings.DEFAULT_MAX_FALL,
                scaffolds, PathfindingSettings.DEFAULT_MAX_DURATION_NANOS, false));
        return stand;
    }
}
