package com.x4yi.automata.ai.jobs;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.IAutomatonJob;
import com.x4yi.automata.ai.LogisticsService;
import com.x4yi.automata.ai.TaskCompletionService;
import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.IAutomatonContext;
import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;

public class ExcavationJob implements IAutomatonJob {

    private static final float FULL_INVENTORY_YIELD = 0.90F;
    private static final double PROGRESS_EPSILON_SQ = 0.25D;
    private static final double STAND_ARRIVAL_DIST_SQ = 1.2D;
    private static final int DEFAULT_VERTICAL_RADIUS = 4;
    private static final long ILLUMINATE_INTERVAL_TICKS = 20L;
    private static final int EMPTY_COMPLETE_CYCLES = 6;

    private final AreaBlacklistTracker blacklistTracker = new AreaBlacklistTracker();
    private final BlockWorkQueue previewQueue = new BlockWorkQueue(BlockWorkQueue.DEFAULT_CAPACITY);
    private final LongOpenHashSet placedSupportBlocks = new LongOpenHashSet();
    private final ExcavationTargetSelector selector = new ExcavationTargetSelector();
    private final ExcavationLiquidHelper liquidHelper = new ExcavationLiquidHelper();

    @Nullable private BlockPos cachedTarget;
    @Nullable private BlockPos activeStandPos;
    @Nullable private BlockPos lastBrokenPos;
    private double lastProgressDistSq = Double.MAX_VALUE;
    private long lastProgressTick = Long.MIN_VALUE;
    private long lastIlluminateTick = Long.MIN_VALUE;
    private int emptyResolveCycles;
    private boolean pausedForLogistics;

    @Override public ResourceLocation getJobId() { return AutomatonBuiltInJobs.EXCAVATION; }

    @Override public boolean hasCommittedWork(IAutomatonContext ctx) {
        return !pausedForLogistics && (cachedTarget != null || !previewQueue.isEmpty());
    }

    @Override
    public int copyPlannedBreakTargets(long[] dest, int maxCount) {
        int written = 0;
        int limit = Math.min(maxCount, dest.length);
        if (cachedTarget != null && written < limit) {
            dest[written++] = PackedPos.pack(cachedTarget.getX(), cachedTarget.getY(), cachedTarget.getZ());
        }
        return written < limit ? written + previewQueue.copyTo(dest, written, limit - written) : written;
    }

    @Override
    public void onStop(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        clearTarget(ctx);
        ctx.getAutomaton().getChunkLoader().setExtraWorkChunk(null);
        blacklistTracker.clear();
        previewQueue.clear();
        placedSupportBlocks.clear();
        liquidHelper.reset();
        lastBrokenPos = null;
        emptyResolveCycles = 0;
    }

    @Override
    public void tick(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        if (ctx.getTaskConfig().getPos1() == null || ctx.getTaskConfig().getPos2() == null) {
            return;
        }
        EntityAutomaton bot = ctx.getAutomaton();
        WorldServer world = ctx.getWorld();
        long now = ctx.getWorldTime();

        long placedPacked = ctx.getMovement().consumeLastPlacedBlock();
        if (placedPacked != Long.MIN_VALUE) {
            placedSupportBlocks.add(placedPacked);
        }

        if (ctx.getTaskConfig().getSavingChest() != null
                && !ctx.isLogisticsOnBackoff(now)
                && LogisticsService.getInventoryOccupancyRatio(bot.getInventory().getMainInventory()) >= FULL_INVENTORY_YIELD) {
            pausedForLogistics = true;
            clearTarget(ctx);
            ctx.stopNavigation();
            return;
        }
        pausedForLogistics = false;

        if (cachedTarget != null && handleStuckOrStall(ctx, bot, now)) {
            return;
        }

        JobBlockSupport.AreaBounds bounds = JobBlockSupport.resolveBounds(ctx.getTaskConfig(), bot.getPosition(), DEFAULT_VERTICAL_RADIUS);
        pruneClearedSupportBlocks(world);
        if (lastIlluminateTick == Long.MIN_VALUE || now - lastIlluminateTick >= ILLUMINATE_INTERVAL_TICKS) {
            lastIlluminateTick = now;
            JobBlockSupport.tryIlluminateDarkSpot(ctx);
        }

        if (liquidHelper.trySealLiquidInBounds(ctx, world, bot, bounds, blacklistTracker, placedSupportBlocks, now)) {
            return;
        }

        BlockPos target = resolveTarget(ctx, world, bot, bounds, now);
        if (target == null) {
            bot.getChunkLoader().setExtraWorkChunk(null);
            if (!blacklistTracker.hasActiveEntries(now)
                    && (!ExcavationTargetSelector.hasAnyBreakableInBounds(world, bounds)
                            || ++emptyResolveCycles >= EMPTY_COMPLETE_CYCLES)) {
                emptyResolveCycles = 0;
                TaskCompletionService.completeTask(ctx, "Excavation");
            }
            return;
        }

        bot.getChunkLoader().setExtraWorkChunk(target);
        if (ExcavationLiquidHelper.trySealAdjacentSourceLiquid(
                ctx, world, bot, target, blacklistTracker, placedSupportBlocks, now)) {
            return;
        }

        if (handleSightBlocker(ctx, world, bot, bounds, target, now)) {
            return;
        }

        if (!JobBlockSupport.isWithinReach(bot, target)) {
            navigateToBlock(ctx, world, bot, target, now);
            return;
        }

        ctx.stopNavigation();
        if (!JobBlockSupport.canHarvestBlockWithAvailableTool(bot, world, target, world.getBlockState(target))) {
            failTarget(ctx, target, now);
            return;
        }
        if (!JobReservationHelper.tryReserveBreaking(ctx, target)) {
            clearTarget(ctx);
            return;
        }
        lastProgressTick = now;
        if (JobBlockSupport.breakBlockWithBestTool(ctx, target)) {
            emptyResolveCycles = 0;
            placedSupportBlocks.remove(target.toLong());
            lastBrokenPos = target.toImmutable();
            clearTarget(ctx);
        }
    }

    private boolean handleStuckOrStall(AutomatonAIContext ctx, EntityAutomaton bot, long now) {
        if (ctx.getMovement().getLastStuckGoal() != Long.MIN_VALUE) {
            ctx.getMovement().clearLastStuckGoal();
            failTarget(ctx, cachedTarget, now);
            return true;
        }
        if (activeStandPos != null && ctx.isGoalOnCooldown(activeStandPos, now)) {
            failTarget(ctx, cachedTarget, now);
            return true;
        }
        double distSq = bot.getDistanceSqToCenter(cachedTarget);
        if (lastProgressTick == Long.MIN_VALUE || distSq + PROGRESS_EPSILON_SQ < lastProgressDistSq
                || ctx.getMiningController().isMining() || bot.isSwingInProgress) {
            lastProgressDistSq = distSq;
            lastProgressTick = now;
            return false;
        }
        if (!ctx.hasPendingPath() && shouldRebuildOnStagnation(now, lastProgressTick)) {
            failTarget(ctx, cachedTarget, now);
            return true;
        }
        return false;
    }

    private void navigateToBlock(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot, BlockPos target, long now) {
        if (ctx.hasPendingPath() || ctx.getMovement().hasActivePath()) {
            return;
        }
        BlockPos stand = JobBlockSupport.findNearestStandingSpot(world, target);
        if (stand == null && ctx.getTaskConfig().isAllowScaffolding()) {
            stand = JobBlockSupport.findScaffoldApproachSpot(world, bot, target);
        }
        if (stand == null || ctx.isGoalOnCooldown(stand, now)
                || (bot.getDistanceSqToCenter(stand) <= STAND_ARRIVAL_DIST_SQ && !ctx.getMovement().hasActivePath())) {
            failTarget(ctx, target, now);
            return;
        }
        activeStandPos = stand;
        ctx.requestPathTo(stand, false);
    }

    private boolean handleSightBlocker(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot,
            JobBlockSupport.AreaBounds bounds, BlockPos target, long now) {
        BlockPos blocker = JobBlockSupport.findBlockingBlockOnSight(bot, world, target);
        if (blocker == null || bot.getDistanceSqToCenter(blocker) > JobBlockSupport.INTERACT_REACH_SQ) {
            return false;
        }
        if (ExcavationTargetSelector.isInsideBounds(bounds, blocker)
                && !placedSupportBlocks.contains(blocker.toLong())
                && blocker.getY() >= target.getY()
                && ExcavationTargetSelector.isBreakableBlock(world, blocker)
                && ClaimProtectionCompat.canModifyBlock(world, bot, blocker)
                && JobReservationHelper.tryReserveApproaching(ctx, blocker)) {
            JobReservationHelper.release(ctx, target);
            selectTarget(blocker.toImmutable(), bot, now);
            return true;
        }
        if (JobBlockSupport.isLeafBlock(world, blocker)) {
            ctx.stopNavigation();
            lastProgressTick = now;
            JobBlockSupport.breakBlockWithBestTool(ctx, blocker);
            return true;
        }
        if (bot.getDistanceSqToCenter(target) <= JobBlockSupport.INTERACT_REACH_SQ) {
            failTarget(ctx, target, now);
            return true;
        }
        return false;
    }

    @Nullable
    private BlockPos resolveTarget(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot, JobBlockSupport.AreaBounds bounds, long now) {
        if (cachedTarget != null && isExcavatableValid(ctx, world, bot, bounds, cachedTarget, now)) {
            return cachedTarget;
        }
        clearTarget(ctx);
        BlockPos chosen = selector.selectBestTarget(
                ctx, bounds, blacklistTracker, placedSupportBlocks, previewQueue, lastBrokenPos, now);
        if (chosen != null) {
            selectTarget(chosen, bot, now);
            return chosen;
        }
        return null;
    }

    private boolean isExcavatableValid(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot,
            JobBlockSupport.AreaBounds bounds, BlockPos pos, long now) {
        if (!ExcavationTargetSelector.isInsideBounds(bounds, pos)
                || blacklistTracker.isBlacklisted(pos, now)
                || !ExcavationTargetSelector.isBreakableBlock(world, pos)) {
            return false;
        }
        if (!ClaimProtectionCompat.canModifyBlock(world, bot, pos)) {
            blacklistTracker.blacklist(pos, now);
            return false;
        }
        return JobBlockSupport.isWithinReach(bot, pos)
                ? JobReservationHelper.tryReserveBreaking(ctx, pos)
                : JobReservationHelper.tryReserveApproaching(ctx, pos);
    }

    private void selectTarget(BlockPos pos, EntityAutomaton bot, long now) {
        cachedTarget = pos;
        activeStandPos = null;
        lastProgressTick = now;
        lastProgressDistSq = bot.getDistanceSqToCenter(pos);
    }

    private void failTarget(AutomatonAIContext ctx, BlockPos target, long now) {
        blacklistTracker.blacklist(target, now);
        clearTarget(ctx);
    }

    private void clearTarget(AutomatonAIContext ctx) {
        if (cachedTarget != null) {
            JobReservationHelper.release(ctx, cachedTarget);
            cachedTarget = null;
        }
        activeStandPos = null;
        lastProgressTick = Long.MIN_VALUE;
        lastProgressDistSq = Double.MAX_VALUE;
    }

    private void pruneClearedSupportBlocks(WorldServer world) {
        LongIterator it = placedSupportBlocks.iterator();
        while (it.hasNext()) {
            BlockPos pos = BlockPos.fromLong(it.nextLong());
            if (!world.isBlockLoaded(pos) || world.isAirBlock(pos)) {
                it.remove();
            }
        }
    }

    static boolean shouldRebuildOnStagnation(long now, long lastProgressTick) {
        return lastProgressTick != Long.MIN_VALUE && (now - lastProgressTick) >= AutomataConfig.minerStallTimeoutTicks;
    }
}
