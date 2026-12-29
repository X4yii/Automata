package com.x4yi.automata.movement;

import javax.annotation.Nullable;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;

public final class PathController {

    private static final int STUCK_CHECK_INTERVAL_TICKS = 40;
    private static final int COLLISION_STUCK_INTERVAL_TICKS = 36;
    private static final double MIN_GOAL_APPROACH_DELTA = 0.35D;
    private static final double RESUME_PATH_MAX_DIST_SQ = 16.0D;

    private final PathHorizonChecker horizonChecker = new PathHorizonChecker();
    @Nullable
    private PathResult activePath;
    private int currentStepIndex;
    private double stuckOriginY;
    private double bestStepDist = Double.MAX_VALUE;
    private long trackedStepKey = Long.MIN_VALUE;
    private int stuckTicks;
    private boolean pausedForDirectControl;
    private long lastStuckGoal = Long.MIN_VALUE;
    private long lastStuckWaypoint = Long.MIN_VALUE;

    public void setPath(@Nullable PathResult path, EntityAutomaton bot) {
        this.activePath = path;
        this.currentStepIndex = path != null && path.length() > 1 ? 1 : 0;
        if (path != null && bot != null && bot.world != null
                && path.length() > 2
                && path.getAction(1) == PathNodeAction.WALK
                && path.getAction(2) == PathNodeAction.WALK) {
            long s1 = path.getStep(1);
            long s2 = path.getStep(2);
            int s1x = PackedPos.unpackX(s1);
            int s1y = PackedPos.unpackY(s1);
            int s1z = PackedPos.unpackZ(s1);
            int s2x = PackedPos.unpackX(s2);
            int s2y = PackedPos.unpackY(s2);
            int s2z = PackedPos.unpackZ(s2);
            if (s1y == s2y) {
                BlockPos s1Pos = new BlockPos(s1x, s1y, s1z);
                boolean isDoor = bot.world.isBlockLoaded(s1Pos)
                        && CellClassifier.isDoorOrGate(bot.world.getBlockState(s1Pos));
                int bx = net.minecraft.util.math.MathHelper.floor(bot.posX);
                int bz = net.minecraft.util.math.MathHelper.floor(bot.posZ);
                boolean collinear = (bx == s1x && s1x == s2x) || (bz == s1z && s1z == s2z);
                if (!isDoor && collinear) {
                    double d1 = bot.getDistanceSq(s1x + 0.5D, bot.posY, s1z + 0.5D);
                    double d2 = bot.getDistanceSq(s2x + 0.5D, bot.posY, s2z + 0.5D);
                    if (d2 < d1) {
                        this.currentStepIndex = 2;
                    }
                }
            }
        }
        this.horizonChecker.reset();
        this.pausedForDirectControl = false;
        this.trackedStepKey = Long.MIN_VALUE;
        this.bestStepDist = Double.MAX_VALUE;
        resetStuckTracker(bot);
    }

    public void markBlockedAndClear(BlockPos blockedPos) {
        if (activePath != null && activePath.length() > 0) {
            lastStuckGoal = activePath.getStep(activePath.length() - 1);
        }
        lastStuckWaypoint = PackedPos.pack(blockedPos.getX(), blockedPos.getY(), blockedPos.getZ());
        clear();
    }

    public void clear() {
        this.activePath = null;
        this.currentStepIndex = 0;
        this.stuckTicks = 0;
        this.horizonChecker.reset();
        this.pausedForDirectControl = false;
        this.trackedStepKey = Long.MIN_VALUE;
        this.bestStepDist = Double.MAX_VALUE;
    }

    public void pauseForDirectControl() {
        if (hasActivePath()) {
            pausedForDirectControl = true;
        }
    }

    public boolean isPausedForDirectControl() {
        return pausedForDirectControl;
    }

    public void resumeIfStillNear(EntityAutomaton bot) {
        if (!pausedForDirectControl) {
            return;
        }
        pausedForDirectControl = false;
        if (!hasActivePath()) {
            return;
        }
        long step = activePath.getStep(currentStepIndex);
        double dSq = bot.getDistanceSq(
                PackedPos.unpackX(step) + 0.5D,
                PackedPos.unpackY(step),
                PackedPos.unpackZ(step) + 0.5D);
        if (dSq > RESUME_PATH_MAX_DIST_SQ) {
            clear();
            bot.getFlightController().setFlying(false);
        } else {
            resetStuckTracker(bot);
        }
    }

    public boolean hasActivePath() {
        return activePath != null && currentStepIndex < activePath.length();
    }

    @Nullable
    public PathResult getActivePath() {
        return activePath;
    }

    public int getCurrentStepIndex() {
        return currentStepIndex;
    }

    public void advanceStep(EntityAutomaton bot) {
        currentStepIndex++;
        horizonChecker.reset();
        trackedStepKey = Long.MIN_VALUE;
        bestStepDist = Double.MAX_VALUE;
        resetStuckTracker(bot);
    }

    public long getLastStuckGoal() {
        return lastStuckGoal;
    }

    public void clearLastStuckGoal() {
        lastStuckGoal = Long.MIN_VALUE;
    }

    public long consumeLastStuckWaypoint() {
        long val = lastStuckWaypoint;
        lastStuckWaypoint = Long.MIN_VALUE;
        return val;
    }

    public void recordManualUnstick() {
        if (activePath != null && activePath.length() > 0) {
            lastStuckGoal = activePath.getStep(activePath.length() - 1);
        }
        clear();
    }

    public void resetStuckTracker(EntityAutomaton bot) {
        this.stuckOriginY = bot.posY;
        this.stuckTicks = 0;
    }

    public int getStuckTicks() {
        return stuckTicks;
    }

    static boolean hasMadeStuckProgress(
            byte currentAction,
            double currentY,
            double stuckOriginY,
            double stepDist,
            double bestStepDist) {
        if (stepDist < bestStepDist - MIN_GOAL_APPROACH_DELTA) {
            return true;
        }
        return currentAction == PathNodeAction.FALL && currentY <= stuckOriginY - 0.65D;
    }

    public boolean updateStuckTracker(EntityAutomaton bot, byte currentAction, long targetPacked) {
        double stepDist = Math.sqrt(bot.getDistanceSq(
                PackedPos.unpackX(targetPacked) + 0.5D,
                PackedPos.unpackY(targetPacked),
                PackedPos.unpackZ(targetPacked) + 0.5D));
        if (trackedStepKey != targetPacked) {
            trackedStepKey = targetPacked;
            bestStepDist = stepDist;
            resetStuckTracker(bot);
            return false;
        }
        if (hasMadeStuckProgress(currentAction, bot.posY, stuckOriginY, stepDist, bestStepDist)) {
            if (stepDist < bestStepDist) {
                bestStepDist = stepDist;
            }
            resetStuckTracker(bot);
            return false;
        }
        stuckTicks++;
        int stuckLimit = bot.collidedHorizontally ? COLLISION_STUCK_INTERVAL_TICKS : STUCK_CHECK_INTERVAL_TICKS;
        if (currentAction == PathNodeAction.PILLAR_UP) {
            stuckLimit = Math.max(stuckLimit, 40);
        }
        if (stuckTicks >= stuckLimit) {
            lastStuckGoal = activePath.getStep(activePath.length() - 1);
            lastStuckWaypoint = targetPacked;
            com.x4yi.automata.navigation.WorldCacheManager.invalidateAround(bot.world, bot.getPosition());
            com.x4yi.automata.navigation.WorldCacheManager.invalidateAround(
                    bot.world,
                    new BlockPos(
                            PackedPos.unpackX(targetPacked),
                            PackedPos.unpackY(targetPacked),
                            PackedPos.unpackZ(targetPacked)));
            clear();
            return true;
        }
        return false;
    }

    public boolean checkHorizonAndInvalidateIfBlocked(EntityAutomaton bot, int lookahead, long targetPacked) {
        return checkHorizonAndInvalidateIfBlocked(bot.world, bot, lookahead, targetPacked);
    }

    public boolean checkHorizonAndInvalidateIfBlocked(World world, int lookahead, long targetPacked) {
        return checkHorizonAndInvalidateIfBlocked(world, null, lookahead, targetPacked);
    }

    private boolean checkHorizonAndInvalidateIfBlocked(
            World world,
            @Nullable EntityAutomaton bot,
            int lookahead,
            long targetPacked) {
        if (horizonChecker.isBlocked(activePath, currentStepIndex, world, bot, lookahead, targetPacked)) {
            lastStuckWaypoint = horizonChecker.getLastBlockedPacked();
            clear();
            return true;
        }
        return false;
    }

    public static boolean isPassableOrOpenable(World world, BlockPos pos) {
        return PathHorizonChecker.isPassableOrOpenable(world, pos);
    }
}
