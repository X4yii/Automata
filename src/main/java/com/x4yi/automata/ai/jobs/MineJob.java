package com.x4yi.automata.ai.jobs;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.IAutomatonJob;
import com.x4yi.automata.ai.LogisticsService;
import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.IAutomatonContext;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.TerrainBreaker;

public class MineJob implements IAutomatonJob {

    public static final String REJECT_ZONE_MESSAGE = "Hey, no me limites el terreno, no encontraré linduras como tu";

    private static final double OWNER_IDLE_FOLLOW_SQ = 25.0D;
    private static final double PROGRESS_EPSILON_SQ = 0.25D;
    private static final double FULL_INVENTORY_YIELD = 0.90D;
    private static final long EMPTY_SCAN_COOLDOWN_TICKS = 20L;

    private final AreaBlacklistTracker blacklistTracker = new AreaBlacklistTracker();
    private final Deque<BlockPos> activeVeinQueue = new ArrayDeque<>();
    private final Deque<BlockPos> candidateQueue = new ArrayDeque<>();
    private final MineScanCursor scanCursor = new MineScanCursor();

    @Nullable
    private BlockPos cachedTarget;
    @Nullable
    private BlockPos pendingReleaseTarget;
    @Nullable
    private BlockPos activeStandPos;
    private boolean commandedVeinActive;
    private double lastProgressDistSq = Double.MAX_VALUE;
    private long lastProgressTick = Long.MIN_VALUE;
    private long nextScanTick = Long.MIN_VALUE;

    @Override
    public ResourceLocation getJobId() {
        return AutomatonBuiltInJobs.MINE;
    }

    @Override
    public boolean hasCommittedWork(IAutomatonContext ctx) {
        return hasActiveCommittedWork();
    }

    @Override
    public void onStop(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        releasePendingIfNeeded(ctx);
        clearTarget(ctx);
        activeVeinQueue.clear();
        candidateQueue.clear();
        scanCursor.reset();
        commandedVeinActive = false;
        nextScanTick = Long.MIN_VALUE;
        blacklistTracker.clear();
    }

    public boolean hasActiveCommittedWork() {
        return commandedVeinActive || cachedTarget != null || !activeVeinQueue.isEmpty();
    }

    public static int commandVein(EntityAutomaton bot, WorldServer world, BlockPos origin) {
        IAutomatonJob job = bot.getBrain().getJob(AutomatonBuiltInJobs.MINE);
        return job instanceof MineJob mineJob ? mineJob.commandVein(world, origin) : 0;
    }

    public int commandVein(WorldServer world, BlockPos origin) {
        List<BlockPos> vein = MineVeinHelper.collectContiguousVein(world, origin, MineVeinHelper.MAX_VEIN_BLOCKS);
        activeVeinQueue.clear();
        candidateQueue.clear();
        scanCursor.reset();
        if (cachedTarget != null) {
            pendingReleaseTarget = cachedTarget;
            cachedTarget = null;
        }
        activeStandPos = null;
        lastProgressDistSq = Double.MAX_VALUE;
        lastProgressTick = Long.MIN_VALUE;
        nextScanTick = Long.MIN_VALUE;
        if (vein.isEmpty()) {
            commandedVeinActive = false;
            return 0;
        }
        activeVeinQueue.addAll(vein);
        commandedVeinActive = true;
        return vein.size();
    }

    @Override
    public void tick(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        EntityAutomaton bot = ctx.getAutomaton();
        WorldServer world = ctx.getWorld();
        long now = ctx.getWorldTime();
        releasePendingIfNeeded(ctx);

        if (cachedTarget != null && handleStuckOrFailedRoute(ctx, bot, now)) {
            return;
        }
        if (ctx.getTaskConfig().getSavingChest() != null
                && !ctx.isLogisticsOnBackoff(now)
                && LogisticsService.getInventoryOccupancyRatio(bot.getInventory().getMainInventory()) >= FULL_INVENTORY_YIELD) {
            clearTarget(ctx);
            ctx.stopNavigation();
            return;
        }

        EntityPlayer owner = resolveNearbyOwner(world, bot);
        double leashSq = (double) AutomataConfig.mineOwnerLeash * (double) AutomataConfig.mineOwnerLeash;
        if (owner != null && !commandedVeinActive && bot.getDistanceSq(owner) > leashSq) {
            clearTarget(ctx);
            activeVeinQueue.clear();
            candidateQueue.clear();
            scanCursor.reset();
            bot.getChunkLoader().setExtraWorkChunk(null);
            ctx.requestPathTo(owner.getPosition(), false);
            return;
        }

        BlockPos target = resolveOrScanTarget(ctx, world, bot, owner, now);
        if (target == null) {
            if (!scanCursor.isScanning()) {
                commandedVeinActive = false;
                bot.getChunkLoader().setExtraWorkChunk(null);
                if (owner != null && bot.getDistanceSq(owner) > OWNER_IDLE_FOLLOW_SQ) {
                    ctx.requestPathTo(owner.getPosition(), false);
                }
            }
            return;
        }

        bot.getChunkLoader().setExtraWorkChunk(target);
        boolean canStandToMine = bot.onGround || bot.isInWater() || bot.isOnLadder();
        if (!JobBlockSupport.isWithinReachDistance(bot, target) || !canStandToMine) {
            BlockPos stand = MineVeinHelper.requestOreApproach(ctx, world, bot, target, canStandToMine, now);
            if (stand == null) {
                failTarget(ctx, target, now);
            } else {
                activeStandPos = stand;
            }
            return;
        }
        if (MineVeinHelper.handleSightBlocker(ctx, world, bot, target, activeVeinQueue, this, now)) {
            return;
        }
        if (TerrainBreaker.hasUnsafeBreakNeighbor(world, target)
                || !JobBlockSupport.canHarvestBlockWithAvailableTool(bot, world, target, world.getBlockState(target))) {
            failTarget(ctx, target, now);
            return;
        }
        JobBlockSupport.tryIlluminateDarkSpot(ctx);
        ctx.stopNavigation();
        lastProgressTick = now;
        if (JobBlockSupport.breakBlockWithBestTool(ctx, target)) {
            enqueueAdjacentVeinOres(world, target);
            clearTarget(ctx);
            if (activeVeinQueue.isEmpty()) {
                commandedVeinActive = false;
            }
        }
    }

    private boolean handleStuckOrFailedRoute(AutomatonAIContext ctx, EntityAutomaton bot, long now) {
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
        if (lastProgressTick == Long.MIN_VALUE || distSq + PROGRESS_EPSILON_SQ < lastProgressDistSq || bot.isSwingInProgress) {
            lastProgressDistSq = distSq;
            lastProgressTick = now;
            return false;
        }
        if (now - lastProgressTick >= AutomataConfig.minerStallTimeoutTicks) {
            failTarget(ctx, cachedTarget, now);
            return true;
        }
        return false;
    }

    void markProgress(long now) {
        lastProgressTick = now;
    }

    @Nullable
    private BlockPos resolveOrScanTarget(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot, @Nullable EntityPlayer owner, long now) {
        int maxDigDepth = Math.max(0, AutomataConfig.minerMaxDigDepth);
        if (cachedTarget != null) {
            if (MineVeinHelper.isValidTarget(ctx, world, bot, owner, blacklistTracker, commandedVeinActive, cachedTarget, maxDigDepth, now)) {
                return cachedTarget;
            }
            clearTarget(ctx);
        }
        BlockPos veinNext = MineVeinHelper.pollNextValidVeinOre(
                ctx, world, bot, owner, blacklistTracker, activeVeinQueue, commandedVeinActive, maxDigDepth, now);
        if (veinNext != null) {
            selectTarget(veinNext, bot, now);
            return veinNext;
        }
        BlockPos queued = pollNextCandidate(ctx, world, bot, owner, maxDigDepth, now);
        if (queued != null) {
            selectTarget(queued, bot, now);
            enqueueAdjacentVeinOres(world, queued);
            return queued;
        }
        if (!scanCursor.isScanning() && now < nextScanTick) {
            return null;
        }
        List<BlockPos> found = scanCursor.stepScan(ctx, world, bot, owner, blacklistTracker, now);
        if (found == null) {
            return null;
        }
        if (found.isEmpty()) {
            nextScanTick = now + EMPTY_SCAN_COOLDOWN_TICKS;
            return null;
        }
        candidateQueue.addAll(found);
        BlockPos next = pollNextCandidate(ctx, world, bot, owner, maxDigDepth, now);
        if (next != null) {
            selectTarget(next, bot, now);
            enqueueAdjacentVeinOres(world, next);
            return next;
        }
        nextScanTick = now + EMPTY_SCAN_COOLDOWN_TICKS;
        return null;
    }

    @Nullable
    private BlockPos pollNextCandidate(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot, @Nullable EntityPlayer owner, int maxDigDepth, long now) {
        while (!candidateQueue.isEmpty()) {
            BlockPos cand = candidateQueue.pollFirst();
            if (MineVeinHelper.isValidTarget(ctx, world, bot, owner, blacklistTracker, commandedVeinActive, cand, maxDigDepth, now)
                    && JobBlockSupport.tryReserve(ctx, cand)) {
                return cand;
            }
        }
        return null;
    }

    void selectTarget(BlockPos pos, EntityAutomaton bot, long now) {
        cachedTarget = pos;
        activeStandPos = null;
        lastProgressTick = now;
        lastProgressDistSq = bot.getDistanceSqToCenter(pos);
    }

    void failTarget(AutomatonAIContext ctx, BlockPos target, long now) {
        blacklistTracker.blacklist(target, now);
        clearTarget(ctx);
    }

    private void clearTarget(AutomatonAIContext ctx) {
        if (cachedTarget != null) {
            JobBlockSupport.release(ctx, cachedTarget);
            cachedTarget = null;
        }
        activeStandPos = null;
        lastProgressTick = Long.MIN_VALUE;
        lastProgressDistSq = Double.MAX_VALUE;
    }

    private void releasePendingIfNeeded(AutomatonAIContext ctx) {
        if (pendingReleaseTarget != null) {
            JobBlockSupport.release(ctx, pendingReleaseTarget);
            pendingReleaseTarget = null;
        }
    }

    private void enqueueAdjacentVeinOres(WorldServer world, BlockPos origin) {
        for (BlockPos veinBlock : MineVeinHelper.collectContiguousVein(world, origin, MineVeinHelper.MAX_VEIN_BLOCKS)) {
            if (!veinBlock.equals(origin) && !activeVeinQueue.contains(veinBlock)) {
                activeVeinQueue.addLast(veinBlock);
            }
        }
    }

    public static boolean rejectAreaIfMiner(EntityPlayer player, EntityAutomaton bot) {
        if (!AutomatonBuiltInJobs.MINE.equals(bot.getTaskConfig().getJobId())) {
            return false;
        }
        player.sendMessage(new TextComponentTranslation("message.automata.miner_no_area"));
        return true;
    }

    static JobBlockSupport.AreaBounds resolveMineBounds(BlockPos center, int configuredRadius) {
        return MineVeinHelper.resolveMineBounds(center, configuredRadius);
    }
    static boolean shouldFollowOwnerFirst(boolean hasOwner, double distSqToOwner, boolean hasActiveVein) {
        double leashSq = (double) AutomataConfig.mineOwnerLeash * (double) AutomataConfig.mineOwnerLeash;
        return hasOwner && !hasActiveVein && distSqToOwner > leashSq;
    }
    static boolean isAdjacentInVein(BlockPos a, BlockPos b) { return MineVeinHelper.isAdjacentInVein(a, b); }
    static boolean hasReachableApproach(WorldServer world, EntityAutomaton bot, boolean allowScaffolding, BlockPos ore) {
        return MineVeinHelper.hasReachableApproach(world, bot, allowScaffolding, ore);
    }

    @Nullable
    private static EntityPlayer resolveNearbyOwner(WorldServer world, EntityAutomaton bot) {
        if (bot.getOwnerUuid() == null) {
            return null;
        }
        EntityPlayer owner = world.getPlayerEntityByUUID(bot.getOwnerUuid());
        return (owner == null || owner.isDead || owner.dimension != bot.dimension) ? null : owner;
    }
}
