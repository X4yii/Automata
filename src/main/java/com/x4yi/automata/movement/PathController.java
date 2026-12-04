package com.x4yi.automata.movement;

import javax.annotation.Nullable;

import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;

public final class PathController {

    private static final int STUCK_CHECK_INTERVAL_TICKS = 40;
    private static final int COLLISION_STUCK_INTERVAL_TICKS = 36;
    private static final double MIN_STUCK_PROGRESS_SQ = 0.09D;
    private static final double MIN_GOAL_APPROACH_DELTA = 0.35D;
    private static final double RESUME_PATH_MAX_DIST_SQ = 16.0D;

    @Nullable
    private PathResult activePath;
    private int currentStepIndex;
    private double stuckOriginX;
    private double stuckOriginY;
    private double stuckOriginZ;
    private double bestStepDist = Double.MAX_VALUE;
    private long trackedStepKey = Long.MIN_VALUE;
    private int stuckTicks;
    private int horizonBlockedCount;
    private boolean pausedForDirectControl;
    private long lastStuckGoal = Long.MIN_VALUE;
    private long lastStuckWaypoint = Long.MIN_VALUE;

    public void setPath(@Nullable PathResult path, EntityAutomaton bot) {
        this.activePath = path;
        this.currentStepIndex = path != null && path.length() > 1 ? 1 : 0;
        this.horizonBlockedCount = 0;
        this.pausedForDirectControl = false;
        this.trackedStepKey = Long.MIN_VALUE;
        this.bestStepDist = Double.MAX_VALUE;
        resetStuckTracker(bot);
    }

    public void clear() {
        this.activePath = null;
        this.currentStepIndex = 0;
        this.stuckTicks = 0;
        this.horizonBlockedCount = 0;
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
        horizonBlockedCount = 0;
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
        this.stuckOriginX = bot.posX;
        this.stuckOriginY = bot.posY;
        this.stuckOriginZ = bot.posZ;
        this.stuckTicks = 0;
    }

    public int getStuckTicks() {
        return stuckTicks;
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
        boolean aerialAction = currentAction == PathNodeAction.FLY || currentAction == PathNodeAction.GLIDE_DOWN;
        if (aerialAction) {
            if (stepDist < bestStepDist - MIN_GOAL_APPROACH_DELTA) {
                bestStepDist = stepDist;
                resetStuckTracker(bot);
                return false;
            }
        } else {
            boolean verticalProgress = Math.abs(bot.posY - stuckOriginY) >= 0.45D;
            if (verticalProgress
                    || stepDist < bestStepDist - MIN_GOAL_APPROACH_DELTA
                    || bot.getDistanceSq(stuckOriginX, stuckOriginY, stuckOriginZ) >= MIN_STUCK_PROGRESS_SQ) {
                if (stepDist < bestStepDist) {
                    bestStepDist = stepDist;
                }
                resetStuckTracker(bot);
                return false;
            }
        }
        stuckTicks++;
        int stuckLimit = bot.collidedHorizontally ? COLLISION_STUCK_INTERVAL_TICKS : STUCK_CHECK_INTERVAL_TICKS;
        if (currentAction == PathNodeAction.PILLAR_UP) {
            stuckLimit = Math.max(stuckLimit, 40);
        }
        if (stuckTicks >= stuckLimit) {
            lastStuckGoal = activePath.getStep(activePath.length() - 1);
            lastStuckWaypoint = targetPacked;
            clear();
            return true;
        }
        return false;
    }

    private final BlockPos.MutableBlockPos horizonCursor = new BlockPos.MutableBlockPos();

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
        if (activePath == null || world == null) {
            return false;
        }
        int end = Math.min(activePath.length(), currentStepIndex + lookahead);
        boolean blocked = false;
        long blockedPacked = targetPacked;
        for (int i = currentStepIndex; i < end; i++) {
            byte act = activePath.getAction(i);
            boolean checkWalk = act == PathNodeAction.WALK || act == PathNodeAction.JUMP;
            boolean checkFly = act == PathNodeAction.FLY;
            boolean checkGlide = act == PathNodeAction.GLIDE_DOWN;
            if (!checkWalk && !checkFly && !checkGlide) {
                continue;
            }
            long packed = activePath.getStep(i);
            int fx = PackedPos.unpackX(packed);
            int fy = PackedPos.unpackY(packed);
            int fz = PackedPos.unpackZ(packed);
            horizonCursor.setPos(fx, fy, fz);
            if (!world.isBlockLoaded(horizonCursor)) {
                continue;
            }
            if (checkWalk) {
                boolean feetWaterSwim = com.x4yi.automata.compat.AquaAcrobaticsCompat.isLoaded()
                        && com.x4yi.automata.compat.AquaAcrobaticsCompat.isSwimmableWater(world.getBlockState(horizonCursor));
                if (!isPassableOrOpenable(world, horizonCursor)) {
                    blocked = true;
                    blockedPacked = packed;
                    break;
                }
                if (!feetWaterSwim) {
                    horizonCursor.setPos(fx, fy + 1, fz);
                    if (!isPassableOrOpenable(world, horizonCursor)) {
                        blocked = true;
                        blockedPacked = packed;
                        break;
                    }
                }
            } else {
                if (!isAirFlightColumn(world, fx, fy, fz, checkFly)) {
                    blocked = true;
                    blockedPacked = packed;
                    break;
                }
                if (checkFly && bot != null && i == currentStepIndex) {
                    double dx = (fx + 0.5D) - bot.posX;
                    double dy = fy - bot.posY;
                    double dz = (fz + 0.5D) - bot.posZ;
                    if (dx * dx + dy * dy + dz * dz > 9.0D) {
                        int mx = net.minecraft.util.math.MathHelper.floor(bot.posX + dx * 0.5D);
                        int my = net.minecraft.util.math.MathHelper.floor(bot.posY + dy * 0.5D);
                        int mz = net.minecraft.util.math.MathHelper.floor(bot.posZ + dz * 0.5D);
                        if (!isAirFlightColumn(world, mx, my, mz, true)) {
                            blocked = true;
                            blockedPacked = PackedPos.pack(mx, my, mz);
                            break;
                        }
                    }
                }
            }
        }
        if (!blocked) {
            horizonBlockedCount = 0;
            return false;
        }
        if (++horizonBlockedCount >= 2) {
            lastStuckWaypoint = blockedPacked;
            clear();
            return true;
        }
        return false;
    }

    private boolean isAirFlightColumn(World world, int x, int y, int z, boolean threeTall) {
        horizonCursor.setPos(x, y, z);
        if (!world.isBlockLoaded(horizonCursor)) {
            return true;
        }
        if (!CellClassifier.isAir(world, horizonCursor)) {
            return false;
        }
        horizonCursor.setPos(x, y + 1, z);
        if (!CellClassifier.isAir(world, horizonCursor)) {
            return false;
        }
        if (threeTall) {
            horizonCursor.setPos(x, y + 2, z);
            if (!CellClassifier.isAir(world, horizonCursor)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isPassableOrOpenable(World world, BlockPos pos) {
        if (CellClassifier.isPassable(world, pos)) {
            return true;
        }
        IBlockState state = world.getBlockState(pos);
        return state.getBlock() instanceof BlockDoor || state.getBlock() instanceof BlockFenceGate;
    }
}
