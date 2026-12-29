package com.x4yi.automata.ai.jobs;

import javax.annotation.Nullable;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.ai.IAutomatonJob;
import com.x4yi.automata.ai.LogisticsService;
import com.x4yi.automata.ai.TaskCompletionService;
import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.IAutomatonContext;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;

public class TunnelJob implements IAutomatonJob {

    private static final double FULL_INVENTORY_YIELD = 0.90D;
    private static final double MOVE_EPSILON_SQ = 0.04D;
    private static final int TORCH_INTERVAL = 8;

    private final TunnelSideOreHandler sideOreHandler = new TunnelSideOreHandler();

    @Nullable
    private TunnelPlan plan;
    @Nullable
    private BlockPos reservedBlock;
    @Nullable
    private BlockPos pendingReleaseBlock;
    private boolean completing;
    private long lastProgressTick = Long.MIN_VALUE;
    private double lastBotX = Double.NaN;
    private double lastBotY = Double.NaN;
    private double lastBotZ = Double.NaN;

    @Override
    public ResourceLocation getJobId() {
        return AutomatonBuiltInJobs.TUNNEL;
    }

    @Override
    public boolean hasCommittedWork(IAutomatonContext ctx) {
        return plan != null && !completing && !plan.isComplete();
    }

    @Override
    public int copyPlannedBreakTargets(long[] dest, int maxCount) {
        if (plan == null || completing || dest == null || maxCount <= 0) {
            return 0;
        }
        int limit = Math.min(maxCount, dest.length);
        int written = sideOreHandler.copyTo(dest, limit);
        if (written >= limit) {
            return written;
        }
        EnumFacing dir = plan.getDirection();
        BlockPos origin = plan.getOrigin();
        for (int step = plan.getCurrentStep(); step < plan.getTargetLength() && written < limit; step++) {
            BlockPos feet = origin.offset(dir, step);
            BlockPos head = feet.up();
            dest[written++] = PackedPos.pack(head.getX(), head.getY(), head.getZ());
            if (written < limit) {
                dest[written++] = PackedPos.pack(feet.getX(), feet.getY(), feet.getZ());
            }
        }
        return written;
    }

    @Override
    public void onStop(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        releasePending(ctx);
        releaseReserved(ctx);
        ctx.getAutomaton().getChunkLoader().setExtraWorkChunk(null);
        sideOreHandler.clear();
        plan = null;
        completing = false;
        lastProgressTick = Long.MIN_VALUE;
        lastBotX = Double.NaN;
    }

    public static int commandTunnel(EntityAutomaton bot, BlockPos origin, EnumFacing direction, int length) {
        if (!TunnelPlan.isValidOriginY(origin.getY())) {
            return 0;
        }
        IAutomatonJob job = bot.getBrain().getJob(AutomatonBuiltInJobs.TUNNEL);
        return job instanceof TunnelJob tunnelJob ? tunnelJob.startPlan(origin, direction, length) : 0;
    }

    public int startPlan(BlockPos origin, EnumFacing direction, int length) {
        if (!TunnelPlan.isValidOriginY(origin.getY())) {
            return 0;
        }
        if (this.reservedBlock != null) {
            this.pendingReleaseBlock = this.reservedBlock;
            this.reservedBlock = null;
        }
        this.plan = new TunnelPlan(origin, direction, length);
        this.sideOreHandler.clear();
        this.completing = false;
        this.lastProgressTick = Long.MIN_VALUE;
        this.lastBotX = Double.NaN;
        return this.plan.getTargetLength();
    }

    @Override
    public void tick(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        EntityAutomaton bot = ctx.getAutomaton();
        WorldServer world = ctx.getWorld();
        long now = ctx.getWorldTime();
        releasePending(ctx);

        if (completing) {
            TaskCompletionService.completeTask(ctx, "Tunnel");
            return;
        }
        if (plan == null) {
            return;
        }
        if (plan.isComplete()) {
            finishTunnel(ctx);
            return;
        }
        if (ctx.getTaskConfig().getSavingChest() != null
                && !ctx.isLogisticsOnBackoff(now)
                && LogisticsService.getInventoryOccupancyRatio(bot.getInventory().getMainInventory()) >= FULL_INVENTORY_YIELD) {
            releaseReserved(ctx);
            ctx.stopNavigation();
            return;
        }
        updateMovementProgress(bot, now);

        if (sideOreHandler.process(ctx, world, bot, plan, this, lastProgressTick, now)) {
            return;
        }

        BlockPos feet = plan.getStepFeetPos();
        BlockPos head = plan.getStepHeadPos();
        if (!TunnelPlan.isValidOriginY(feet.getY())) {
            abortTunnel(ctx, "message.automata.tunnel_aborted_hazard");
            return;
        }
        if (!world.isBlockLoaded(feet) || !world.isBlockLoaded(head)) {
            bot.getChunkLoader().setExtraWorkChunk(feet);
            if (now - lastProgressTick >= AutomataConfig.minerStallTimeoutTicks * 2L) {
                abortTunnel(ctx, "message.automata.tunnel_aborted_blocked");
            }
            return;
        }
        boolean canScaffold = AutomataConfig.allowTerrainModificationInPathing
                && ctx.getTaskConfig().isAllowScaffolding()
                && EquipmentSelector.hasBuildingBlocks(bot);
        if (!TunnelPlan.isStepSafe(world, bot, feet, head, canScaffold, now)) {
            abortTunnel(ctx, "message.automata.tunnel_aborted_hazard");
            return;
        }

        bot.getChunkLoader().setExtraWorkChunk(feet);
        BlockPos nextBreak = TunnelPlan.resolveNextTunnelBlock(world, head, feet);
        if (nextBreak == null) {
            sideOreHandler.enqueueFlankOres(world, bot, plan, feet, head, now);
            if (plan.getCurrentStep() % TORCH_INTERVAL == 0) {
                JobBlockSupport.tryIlluminateDarkSpot(ctx);
            }
            plan.advanceStep();
            lastProgressTick = now;
            return;
        }

        if (!JobBlockSupport.isWithinReach(bot, nextBreak)) {
            BlockPos stand = plan.getStandPos();
            if (now - lastProgressTick >= AutomataConfig.minerStallTimeoutTicks * 3L) {
                abortTunnel(ctx, "message.automata.tunnel_aborted_blocked");
                return;
            }
            if (!ctx.hasPendingPath() && !ctx.getMovement().hasActivePath() && !ctx.isGoalOnCooldown(stand, now)) {
                TunnelPlan.requestTunnelPath(ctx, bot, stand);
            }
            return;
        }

        IBlockState targetState = world.getBlockState(nextBreak);
        if (!JobBlockSupport.canHarvestBlockWithAvailableTool(bot, world, nextBreak, targetState)) {
            abortTunnel(ctx, "message.automata.tunnel_aborted_tool");
            return;
        }
        if (!ensureReserved(ctx, nextBreak)) {
            if (now - lastProgressTick >= AutomataConfig.minerStallTimeoutTicks * 2L) {
                abortTunnel(ctx, "message.automata.tunnel_aborted_blocked");
            }
            return;
        }
        ctx.stopNavigation();
        lastProgressTick = now;
        if (JobBlockSupport.breakBlockWithBestTool(ctx, nextBreak)) {
            releaseReserved(ctx);
        }
    }

    private void updateMovementProgress(EntityAutomaton bot, long now) {
        if (lastProgressTick == Long.MIN_VALUE || Double.isNaN(lastBotX)) {
            lastBotX = bot.posX;
            lastBotY = bot.posY;
            lastBotZ = bot.posZ;
            lastProgressTick = now;
            return;
        }
        double dx = bot.posX - lastBotX;
        double dy = bot.posY - lastBotY;
        double dz = bot.posZ - lastBotZ;
        if ((dx * dx + dy * dy + dz * dz) > MOVE_EPSILON_SQ || bot.isSwingInProgress) {
            lastBotX = bot.posX;
            lastBotY = bot.posY;
            lastBotZ = bot.posZ;
            lastProgressTick = now;
        }
    }

    void markProgress(long now) {
        lastProgressTick = now;
    }

    boolean ensureReserved(AutomatonAIContext ctx, BlockPos pos) {
        if (pos.equals(reservedBlock)) {
            return true;
        }
        releaseReserved(ctx);
        if (JobBlockSupport.tryReserve(ctx, pos)) {
            reservedBlock = pos.toImmutable();
            return true;
        }
        return false;
    }

    void releaseReserved(AutomatonAIContext ctx) {
        if (reservedBlock != null) {
            JobBlockSupport.release(ctx, reservedBlock);
            reservedBlock = null;
        }
    }

    private void releasePending(AutomatonAIContext ctx) {
        if (pendingReleaseBlock != null) {
            JobBlockSupport.release(ctx, pendingReleaseBlock);
            pendingReleaseBlock = null;
        }
    }

    private void finishTunnel(AutomatonAIContext ctx) {
        releaseReserved(ctx);
        sideOreHandler.clear();
        completing = true;
        ctx.getAutomaton().getChunkLoader().setExtraWorkChunk(null);
        TaskCompletionService.completeTask(ctx, "Tunnel");
    }

    private void abortTunnel(AutomatonAIContext ctx, String reasonKey) {
        EntityAutomaton bot = ctx.getAutomaton();
        if (bot.getOwnerUuid() != null) {
            MinecraftServer server = ctx.getWorld().getMinecraftServer();
            EntityPlayer owner = server != null
                    ? server.getPlayerList().getPlayerByUUID(bot.getOwnerUuid())
                    : ctx.getWorld().getPlayerEntityByUUID(bot.getOwnerUuid());
            if (owner != null) {
                owner.sendMessage(new TextComponentTranslation(reasonKey, bot.getEntityId()));
            }
        }
        releaseReserved(ctx);
        sideOreHandler.clear();
        plan = null;
        completing = false;
        lastProgressTick = Long.MIN_VALUE;
        lastBotX = Double.NaN;
        bot.getChunkLoader().setExtraWorkChunk(null);
        ctx.stopNavigation();
        ctx.getTaskConfig().setJobId(AutomatonBuiltInJobs.IDLE);
    }
}
