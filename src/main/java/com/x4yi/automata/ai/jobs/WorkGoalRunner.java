package com.x4yi.automata.ai.jobs;

import javax.annotation.Nullable;

import net.minecraft.util.math.BlockPos;

public final class WorkGoalRunner {

    public enum GoalPhase {
        IDLE,
        NAVIGATE,
        INTERACT,
        BACKOFF
    }

    public enum StallReason {
        NONE,
        NO_PATH,
        BLOCKED,
        NO_TOOL,
        INVENTORY_FULL,
        OUT_OF_REACH
    }

    private static final double PROGRESS_EPSILON_SQ = 0.25D;

    @Nullable
    private BlockPos activeTarget;
    private GoalPhase phase = GoalPhase.IDLE;
    private StallReason lastStallReason = StallReason.NONE;
    private long lastProgressTick = Long.MIN_VALUE;
    private double lastAnchorX = Double.NaN;
    private double lastAnchorY = Double.NaN;
    private double lastAnchorZ = Double.NaN;
    private int consecutiveStalls;

    public void reset() {
        activeTarget = null;
        phase = GoalPhase.IDLE;
        lastStallReason = StallReason.NONE;
        lastProgressTick = Long.MIN_VALUE;
        lastAnchorX = Double.NaN;
        lastAnchorY = Double.NaN;
        lastAnchorZ = Double.NaN;
        consecutiveStalls = 0;
    }

    public void beginGoal(@Nullable BlockPos target, double botX, double botY, double botZ, long nowTick) {
        if (target == null) {
            reset();
            return;
        }
        this.activeTarget = target.toImmutable();
        this.phase = GoalPhase.NAVIGATE;
        this.lastStallReason = StallReason.NONE;
        if (Double.isFinite(botX) && Double.isFinite(botY) && Double.isFinite(botZ)) {
            this.lastProgressTick = nowTick;
            this.lastAnchorX = botX;
            this.lastAnchorY = botY;
            this.lastAnchorZ = botZ;
        } else {
            this.lastProgressTick = Long.MIN_VALUE;
            this.lastAnchorX = Double.NaN;
            this.lastAnchorY = Double.NaN;
            this.lastAnchorZ = Double.NaN;
        }
    }

    public void markInteracting(long nowTick) {
        this.phase = GoalPhase.INTERACT;
        this.lastStallReason = StallReason.NONE;
        this.lastProgressTick = nowTick;
        this.consecutiveStalls = 0;
    }

    public void markCompleted() {
        this.activeTarget = null;
        this.phase = GoalPhase.IDLE;
        this.lastStallReason = StallReason.NONE;
        this.consecutiveStalls = 0;
    }

    public boolean checkNavigationProgress(
            double botX,
            double botY,
            double botZ,
            long nowTick,
            long stallTimeoutTicks,
            @Nullable AreaBlacklistTracker blacklist) {
        if (activeTarget == null) {
            return false;
        }
        if (!Double.isFinite(botX) || !Double.isFinite(botY) || !Double.isFinite(botZ)) {
            return true;
        }
        if (lastProgressTick == Long.MIN_VALUE
                || nowTick < lastProgressTick
                || !Double.isFinite(lastAnchorX)
                || !Double.isFinite(lastAnchorY)
                || !Double.isFinite(lastAnchorZ)) {
            lastProgressTick = nowTick;
            lastAnchorX = botX;
            lastAnchorY = botY;
            lastAnchorZ = botZ;
            return true;
        }
        double dx = botX - lastAnchorX;
        double dy = botY - lastAnchorY;
        double dz = botZ - lastAnchorZ;
        if (dx * dx + dy * dy + dz * dz >= PROGRESS_EPSILON_SQ) {
            lastProgressTick = nowTick;
            lastAnchorX = botX;
            lastAnchorY = botY;
            lastAnchorZ = botZ;
            consecutiveStalls = 0;
            return true;
        }
        if (nowTick - lastProgressTick >= Math.max(20L, stallTimeoutTicks)) {
            recordStall(StallReason.BLOCKED, nowTick, blacklist);
            return false;
        }
        return true;
    }

    public void recordStall(StallReason reason, long nowTick, @Nullable AreaBlacklistTracker blacklist) {
        this.lastStallReason = reason == null ? StallReason.BLOCKED : reason;
        this.phase = GoalPhase.BACKOFF;
        this.consecutiveStalls++;
        if (blacklist != null && activeTarget != null) {
            blacklist.blacklist(activeTarget, nowTick);
        }
        this.activeTarget = null;
        this.lastProgressTick = nowTick;
    }

    @Nullable
    public BlockPos getActiveTarget() {
        return activeTarget;
    }

    public GoalPhase getPhase() {
        return phase;
    }

    public StallReason getLastStallReason() {
        return lastStallReason;
    }

    public int getConsecutiveStalls() {
        return consecutiveStalls;
    }
}
