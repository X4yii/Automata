package com.x4yi.automata.ai.jobs;

import javax.annotation.Nullable;

import net.minecraft.block.state.IBlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.IPlantable;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.AutomatonTaskConfig;
import com.x4yi.automata.ai.IAutomatonJob;
import com.x4yi.automata.ai.LogisticsService;
import com.x4yi.automata.ai.TaskCompletionService;
import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.IAutomatonContext;
import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.coordination.SquadSectorAllocator;
import com.x4yi.automata.entity.EntityAutomaton;

public class LumberjackJob implements IAutomatonJob {

    private static final int DEFAULT_SCAN_RADIUS = 18;
    private static final int MAX_BLOCKER_SWAPS = 3;
    private static final float FULL_INVENTORY_YIELD = 0.90F;
    private static final long EMPTY_SCAN_COOLDOWN_TICKS = 20L;
    private static final double PROGRESS_EPSILON_SQ = 0.25D;

    private final TreeScanner scanner = new TreeScanner();
    private final AreaBlacklistTracker blacklist = new AreaBlacklistTracker();

    @Nullable
    private TreePlan activePlan;
    @Nullable
    private BlockPos cachedTarget;
    private double lastProgressDistSq = Double.MAX_VALUE;
    private long lastProgressTick = Long.MIN_VALUE;
    private long nextScanTick = Long.MIN_VALUE;
    private int blockerSwaps;
    private boolean lastScanFoundNothing;

    @Override
    public ResourceLocation getJobId() {
        return AutomatonBuiltInJobs.LUMBERJACK;
    }

    @Override
    public boolean hasCommittedWork(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        if (ctx.getTaskConfig().getSavingChest() != null
                && !ctx.isLogisticsOnBackoff(ctx.getWorldTime())
                && LogisticsService.getInventoryOccupancyRatio(ctx.getAutomaton().getInventory().getMainInventory()) >= FULL_INVENTORY_YIELD) {
            return false;
        }
        return cachedTarget != null || (activePlan != null && !activePlan.isEmpty());
    }

    @Override
    public void onStop(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        releaseTarget(ctx);
        ctx.getAutomaton().getChunkLoader().setExtraWorkChunk(null);
        activePlan = null;
        scanner.reset();
        nextScanTick = Long.MIN_VALUE;
        lastScanFoundNothing = false;
    }

    @Override
    public void tick(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        EntityAutomaton bot = ctx.getAutomaton();
        WorldServer world = ctx.getWorld();
        AutomatonTaskConfig cfg = ctx.getTaskConfig();
        long now = ctx.getWorldTime();

        if (cfg.getSavingChest() != null
                && !ctx.isLogisticsOnBackoff(now)
                && LogisticsService.getInventoryOccupancyRatio(bot.getInventory().getMainInventory()) >= FULL_INVENTORY_YIELD) {
            releaseTarget(ctx);
            bot.getChunkLoader().setExtraWorkChunk(null);
            ctx.stopNavigation();
            return;
        }

        if (cachedTarget != null && checkStall(ctx, bot, now)) {
            return;
        }

        BlockPos target = resolveTarget(ctx, world, bot, cfg, now);
        if (target == null) {
            bot.getChunkLoader().setExtraWorkChunk(null);
            if (lastScanFoundNothing && !blacklist.hasActiveEntries(now)) {
                lastScanFoundNothing = false;
                TaskCompletionService.completeTask(ctx, "Lumberjack");
            }
            return;
        }
        bot.getChunkLoader().setExtraWorkChunk(target);

        if (!JobBlockSupport.isWithinReachDistance(bot, target)) {
            TreeTargetNavigator.navigateOrClimbToLog(ctx, world, bot, cfg, activePlan, this, target, now);
            return;
        }

        if (TreeTargetNavigator.handleSightBlocker(ctx, world, bot, activePlan, blacklist, this, target, now)) {
            return;
        }

        ctx.stopNavigation();
        lastProgressTick = now;
        if (JobBlockSupport.breakBlockWithBestTool(ctx, target)) {
            JobBlockSupport.release(ctx, target);
            if (activePlan != null && target.getY() == activePlan.getMinY()
                    && (!activePlan.isTwoByTwo() || !activePlan.isClimbCorner(target))) {
                TreeSaplingHelper.tryReplantSapling(world, bot, target);
            }
            cachedTarget = null;
            blockerSwaps = 0;
            lastProgressDistSq = Double.MAX_VALUE;
        }
    }

    private boolean checkStall(AutomatonAIContext ctx, EntityAutomaton bot, long now) {
        if (ctx.getMovement().getLastStuckGoal() != Long.MIN_VALUE) {
            ctx.getMovement().clearLastStuckGoal();
            abandonCurrentTree(ctx, now);
            return true;
        }
        double distSq = bot.getDistanceSqToCenter(cachedTarget);
        if (lastProgressTick == Long.MIN_VALUE || distSq + PROGRESS_EPSILON_SQ < lastProgressDistSq || bot.isSwingInProgress) {
            lastProgressDistSq = distSq;
            lastProgressTick = now;
            return false;
        }
        if (now - lastProgressTick >= AutomataConfig.minerStallTimeoutTicks) {
            abandonCurrentTree(ctx, now);
            return true;
        }
        return false;
    }

    void markProgress(long now) {
        lastProgressTick = now;
    }

    boolean trySwapToBlockerLog(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            @Nullable TreePlan plan,
            AreaBlacklistTracker tracker,
            BlockPos target,
            BlockPos blocker,
            IBlockState state,
            long now) {
        if (blockerSwaps < MAX_BLOCKER_SWAPS
                && plan != null
                && plan.contains(blocker)
                && TreeScanner.isLogBlock(bot.world instanceof WorldServer ws ? ws : ctx.getWorld(), blocker, state)
                && !tracker.isBlacklisted(blocker, now)
                && JobBlockSupport.tryReserve(ctx, blocker)) {
            blockerSwaps++;
            plan.pushFront(target);
            JobBlockSupport.release(ctx, target);
            cachedTarget = blocker.toImmutable();
            lastProgressDistSq = bot.getDistanceSqToCenter(cachedTarget);
            return true;
        }
        return false;
    }

    @Nullable
    private BlockPos resolveTarget(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot, AutomatonTaskConfig cfg, long now) {
        if (cachedTarget != null) {
            if (isValidLogTarget(world, bot, cachedTarget, now)) {
                return cachedTarget;
            }
            releaseTarget(ctx);
        }
        if (activePlan != null) {
            while (!activePlan.isEmpty()) {
                BlockPos next = activePlan.pollNext();
                if (next != null && isValidLogTarget(world, bot, next, now) && JobBlockSupport.tryReserve(ctx, next)) {
                    selectTarget(next, bot, now);
                    return cachedTarget;
                }
            }
            activePlan = null;
        }
        if (!scanner.isScanning() && now < nextScanTick) {
            return null;
        }
        SquadSectorAllocator.SectorBounds preferredSector = null;
        if (cfg.getPos1() != null && cfg.getPos2() != null) {
            preferredSector = SquadSectorAllocator.allocateForContext(
                    ctx, cfg.getJobId(),
                    Math.min(cfg.getPos1().getX(), cfg.getPos2().getX()),
                    Math.max(cfg.getPos1().getX(), cfg.getPos2().getX()),
                    Math.min(cfg.getPos1().getZ(), cfg.getPos2().getZ()),
                    Math.max(cfg.getPos1().getZ(), cfg.getPos2().getZ()));
        }
        TreePlan found = scanner.stepScanForTree(
                world,
                bot,
                blacklist,
                cfg.getPos1(),
                cfg.getPos2(),
                preferredSector,
                cfg.isSquadCooperation() ? ctx.getBlackboard() : null,
                DEFAULT_SCAN_RADIUS,
                now);
        if (found == null) {
            if (!scanner.isScanning()) {
                nextScanTick = now + EMPTY_SCAN_COOLDOWN_TICKS;
                lastScanFoundNothing = true;
            }
            return null;
        }
        lastScanFoundNothing = false;
        activePlan = found;
        while (!activePlan.isEmpty()) {
            BlockPos next = activePlan.pollNext();
            if (next != null && isValidLogTarget(world, bot, next, now) && JobBlockSupport.tryReserve(ctx, next)) {
                selectTarget(next, bot, now);
                return cachedTarget;
            }
        }
        activePlan = null;
        nextScanTick = now + EMPTY_SCAN_COOLDOWN_TICKS;
        return null;
    }

    private void selectTarget(BlockPos pos, EntityAutomaton bot, long now) {
        cachedTarget = pos;
        blockerSwaps = 0;
        lastProgressTick = now;
        lastProgressDistSq = bot.getDistanceSqToCenter(pos);
    }

    private void releaseTarget(AutomatonAIContext ctx) {
        if (cachedTarget != null) {
            JobBlockSupport.release(ctx, cachedTarget);
            cachedTarget = null;
        }
        blockerSwaps = 0;
        lastProgressTick = Long.MIN_VALUE;
        lastProgressDistSq = Double.MAX_VALUE;
    }

    void blacklistLogOrAbandonTree(AutomatonAIContext ctx, BlockPos target, long now) {
        blacklist.blacklist(target, now);
        releaseTarget(ctx);
        if (activePlan != null && activePlan.isEmpty()) {
            blacklist.blacklist(activePlan.getBaseAnchor(), now);
            activePlan = null;
        }
    }

    void abandonCurrentTree(AutomatonAIContext ctx, long now) {
        if (cachedTarget != null) {
            blacklist.blacklist(cachedTarget, now);
        }
        if (activePlan != null) {
            blacklist.blacklist(activePlan.getBaseAnchor(), now);
            activePlan = null;
        }
        ctx.getAutomaton().getChunkLoader().setExtraWorkChunk(null);
        releaseTarget(ctx);
    }

    private boolean isValidLogTarget(WorldServer world, EntityAutomaton bot, BlockPos pos, long now) {
        return world.isBlockLoaded(pos)
                && !blacklist.isBlacklisted(pos, now)
                && ClaimProtectionCompat.canModifyBlock(world, bot, pos)
                && TreeScanner.isLogBlock(world, pos, world.getBlockState(pos));
    }

    @Nullable
    public static IPlantable extractPlantable(ItemStack stack) {
        return TreeSaplingHelper.extractPlantable(stack);
    }

    public static boolean isSaplingStack(ItemStack stack) {
        return TreeSaplingHelper.isSaplingStack(stack);
    }
}
