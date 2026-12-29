package com.x4yi.automata.ai;

import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;

import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.gui.ContainerAutomaton;

public final class AutomatonRecallController {

    public static final double CALL_RADIUS_XZ = 90.0D;
    public static final double ARRIVAL_DISTANCE = 4.0D;
    public static final double ARRIVAL_DISTANCE_SQ = ARRIVAL_DISTANCE * ARRIVAL_DISTANCE;
    public static final long WAIT_DURATION_TICKS = 1200L;
    public static final long APPROACH_TIMEOUT_TICKS = 1200L;
    public static final long REPATH_INTERVAL_TICKS = 15L;

    public enum State {
        INACTIVE,
        APPROACHING,
        WAITING
    }

    private State state = State.INACTIVE;
    @Nullable
    private UUID callerUuid;
    private long approachDeadlineTick;
    private long waitRemainingTicks;
    private long lastTickWorldTime = Long.MIN_VALUE;
    private long lastRepathTick = Long.MIN_VALUE;
    @Nullable
    private BlockPos lastRequestedTarget;
    private boolean pendingInitialRoute;

    public boolean isActive() {
        return state != State.INACTIVE;
    }

    public State getState() {
        return state;
    }

    public long getWaitRemainingTicks() {
        return waitRemainingTicks;
    }

    public void startRecall(UUID callerUuid, long worldTime) {
        this.callerUuid = callerUuid;
        this.state = State.APPROACHING;
        this.approachDeadlineTick = worldTime + APPROACH_TIMEOUT_TICKS;
        this.waitRemainingTicks = WAIT_DURATION_TICKS;
        this.lastTickWorldTime = worldTime;
        this.lastRepathTick = Long.MIN_VALUE;
        this.lastRequestedTarget = null;
        this.pendingInitialRoute = true;
    }

    public void cancel() {
        this.state = State.INACTIVE;
        this.callerUuid = null;
        this.approachDeadlineTick = 0L;
        this.waitRemainingTicks = 0L;
        this.lastTickWorldTime = Long.MIN_VALUE;
        this.lastRepathTick = Long.MIN_VALUE;
        this.lastRequestedTarget = null;
        this.pendingInitialRoute = false;
    }

    public boolean stepState(
            long worldTime,
            boolean callerPresentInSameDim,
            double distSqToCaller,
            boolean callerHasBotGuiOpen) {
        if (state == State.INACTIVE) {
            return false;
        }
        if (!callerPresentInSameDim) {
            cancel();
            return false;
        }
        long elapsed = lastTickWorldTime == Long.MIN_VALUE ? 1L : Math.max(0L, worldTime - lastTickWorldTime);
        lastTickWorldTime = worldTime;

        if (state == State.APPROACHING) {
            if (distSqToCaller <= ARRIVAL_DISTANCE_SQ) {
                state = State.WAITING;
                waitRemainingTicks = WAIT_DURATION_TICKS;
                return true;
            }
            if (worldTime >= approachDeadlineTick) {
                cancel();
                return false;
            }
            return true;
        }

        if (state == State.WAITING) {
            if (!callerHasBotGuiOpen) {
                waitRemainingTicks -= elapsed;
            }
            if (waitRemainingTicks <= 0L) {
                cancel();
                return false;
            }
            return true;
        }
        return false;
    }

    public boolean tick(AutomatonAIContext ctx) {
        if (state == State.INACTIVE || callerUuid == null) {
            return false;
        }
        EntityAutomaton bot = ctx.getAutomaton();
        long now = ctx.getWorldTime();
        EntityPlayer caller = resolveCaller(ctx, callerUuid);
        boolean sameDim = caller != null
                && caller.isEntityAlive()
                && caller.world.provider.getDimension() == bot.world.provider.getDimension();
        double distSq = sameDim ? bot.getDistanceSq(caller) : Double.MAX_VALUE;
        boolean guiOpen = sameDim
                && caller.openContainer instanceof ContainerAutomaton container
                && container.getBot() == bot;

        if (!stepState(now, sameDim, distSq, guiOpen)) {
            ctx.stopNavigation();
            bot.getChunkLoader().setExtraWorkChunk(null);
            return false;
        }

        if (state == State.APPROACHING) {
            BlockPos targetPos = caller.getPosition();
            bot.getChunkLoader().setExtraWorkChunk(targetPos);
            boolean busyBuilding = ctx.getMovement().getConstructionSession().isActivelyConstructing();
            boolean targetMoved = lastRequestedTarget == null || lastRequestedTarget.distanceSq(targetPos) > 4.0D;
            boolean repathReady = lastRepathTick == Long.MIN_VALUE || (now - lastRepathTick) >= REPATH_INTERVAL_TICKS;
            if (pendingInitialRoute
                    || (!ctx.hasPendingPath()
                            && !busyBuilding
                            && (!ctx.getMovement().hasActivePath() || (targetMoved && repathReady)))) {
                pendingInitialRoute = false;
                lastRepathTick = now;
                lastRequestedTarget = targetPos.toImmutable();
                ctx.requestPathTo(targetPos, false);
            }
            return true;
        }

        if (distSq > (ARRIVAL_DISTANCE + 2.0D) * (ARRIVAL_DISTANCE + 2.0D)) {
            BlockPos targetPos = caller.getPosition();
            boolean busyBuilding = ctx.getMovement().getConstructionSession().isActivelyConstructing();
            boolean targetMoved = lastRequestedTarget == null || lastRequestedTarget.distanceSq(targetPos) > 4.0D;
            boolean repathReady = lastRepathTick == Long.MIN_VALUE || (now - lastRepathTick) >= REPATH_INTERVAL_TICKS;
            if (!ctx.hasPendingPath()
                    && !busyBuilding
                    && (!ctx.getMovement().hasActivePath() || (targetMoved && repathReady))) {
                lastRepathTick = now;
                lastRequestedTarget = targetPos.toImmutable();
                ctx.requestPathTo(targetPos, false);
            }
        } else {
            ctx.stopNavigation();
            bot.getLookHelper().setLookPositionWithEntity(caller, 30.0F, 30.0F);
        }
        return true;
    }

    @Nullable
    private static EntityPlayer resolveCaller(AutomatonAIContext ctx, UUID uuid) {
        MinecraftServer server = ctx.getWorld().getMinecraftServer();
        if (server != null) {
            EntityPlayerMP mp = server.getPlayerList().getPlayerByUUID(uuid);
            if (mp != null) {
                return mp;
            }
        }
        return ctx.getWorld().getPlayerEntityByUUID(uuid);
    }
}
