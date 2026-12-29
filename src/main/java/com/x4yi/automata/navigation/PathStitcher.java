package com.x4yi.automata.navigation;

import javax.annotation.Nullable;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;

public final class PathStitcher {

    private static final int MIN_REMAINING_STEPS = 5;
    private static final int MIN_REJOIN_OFFSET = 3;
    private static final int MAX_STITCH_MANHATTAN_DIST = 18;
    private static final int STITCH_MAX_NODES = 320;
    private static final long STITCH_MAX_DURATION_NANOS = 4_000_000L;
    private static final PathfindingSettings STITCH_SETTINGS = new PathfindingSettings(
            false, false, false, STITCH_MAX_NODES, PathfindingSettings.DEFAULT_MAX_FALL, 0, STITCH_MAX_DURATION_NANOS, false);

    private PathStitcher() {}

    @Nullable
    public static PathResult tryLocalStitch(
            World world,
            EntityAutomaton bot,
            @Nullable PathResult activePath,
            int currentStepIdx) {
        if (world == null || bot == null || activePath == null || !bot.onGround || bot.isInWater() || bot.isFlightActive()) {
            return null;
        }
        int len = activePath.length();
        if (currentStepIdx < 0 || len - currentStepIdx < MIN_REMAINING_STEPS) {
            return null;
        }
        int horizonEnd = Math.min(len - 1, currentStepIdx + 3);
        BlockPos.PooledMutableBlockPos cursor = BlockPos.PooledMutableBlockPos.retain();
        try {
            for (int i = currentStepIdx; i <= horizonEnd; i++) {
                long step = activePath.getStep(i);
                int sx = PackedPos.unpackX(step);
                int sy = PackedPos.unpackY(step);
                int sz = PackedPos.unpackZ(step);
                cursor.setPos(sx, sy, sz);
                WorldCacheManager.invalidateBlock(world, cursor, false);
                cursor.setPos(sx, sy + 1, sz);
                WorldCacheManager.invalidateBlock(world, cursor, false);
            }
        } finally {
            cursor.release();
        }

        int lookahead = Math.max(4, AutomataConfig.pathStitchLookaheadSteps);
        int maxRejoin = Math.min(len - 1, currentStepIdx + lookahead);
        long probePacked = activePath.getStep(maxRejoin);
        BlockPos startPos = new BlockPos(MathHelper.floor(bot.posX), MathHelper.floor(bot.posY + 0.1D), MathHelper.floor(bot.posZ));
        BlockPos probePos = new BlockPos(
                PackedPos.unpackX(probePacked),
                PackedPos.unpackY(probePacked),
                PackedPos.unpackZ(probePacked));
        if (Math.abs(probePos.getX() - startPos.getX()) + Math.abs(probePos.getZ() - startPos.getZ()) > MAX_STITCH_MANHATTAN_DIST * 2) {
            return null;
        }
        WorldCacheManager.ensureCorridorCached(world, startPos, probePos, 1);
        INavigationWorldView view = WorldCacheManager.createCorridorSnapshotView(world, startPos, probePos, 1);
        return tryLocalStitch(view, startPos.getX(), startPos.getY(), startPos.getZ(), activePath, currentStepIdx, lookahead);
    }

    @Nullable
    public static PathResult tryLocalStitch(
            INavigationWorldView world,
            int startX,
            int startY,
            int startZ,
            @Nullable PathResult activePath,
            int currentStepIdx,
            int lookaheadSteps) {
        if (world == null || activePath == null) {
            return null;
        }
        int len = activePath.length();
        if (currentStepIdx < 0 || len - currentStepIdx < MIN_REMAINING_STEPS) {
            return null;
        }
        if (isAerialAction(activePath.getAction(currentStepIdx))) {
            return null;
        }
        int safeLookahead = Math.max(4, lookaheadSteps);
        int minRejoin = Math.min(len - 1, currentStepIdx + MIN_REJOIN_OFFSET);
        int maxRejoin = Math.min(len - 1, currentStepIdx + safeLookahead);
        int rejoinIdx = findRejoinIndex(world, activePath, startX, startZ, minRejoin, maxRejoin);
        if (rejoinIdx < 0) {
            return null;
        }

        long rejoinKey = activePath.getStep(rejoinIdx);
        int rx = PackedPos.unpackX(rejoinKey);
        int ry = PackedPos.unpackY(rejoinKey);
        int rz = PackedPos.unpackZ(rejoinKey);
        if (startX == rx && startY == ry && startZ == rz) {
            return sliceSuffix(activePath, rejoinIdx);
        }

        PathResult prefix = AutomatonPathfinder.findSinglePhasePath(
                world, startX, startY, startZ, rx, ry, rz, STITCH_SETTINGS, null, null);
        if (prefix.getStatus() != PathResult.Status.FOUND || prefix.length() <= 1) {
            return null;
        }
        return splice(prefix, activePath, rejoinIdx);
    }

    private static int findRejoinIndex(
            INavigationWorldView world, PathResult path, int startX, int startZ, int minIdx, int maxIdx) {
        int len = path.length();
        for (int i = minIdx; i <= maxIdx; i++) {
            byte action = path.getAction(i);
            if (isAerialAction(action)
                    || action == PathNodeAction.SPRINT_JUMP
                    || PathNodeAction.isTerrainEdit(action)) {
                continue;
            }
            if (i + 1 < len && path.getAction(i + 1) == PathNodeAction.SPRINT_JUMP) {
                continue;
            }
            long step = path.getStep(i);
            int sx = PackedPos.unpackX(step);
            int sy = PackedPos.unpackY(step);
            int sz = PackedPos.unpackZ(step);
            if (Math.abs(sx - startX) + Math.abs(sz - startZ) > MAX_STITCH_MANHATTAN_DIST) {
                continue;
            }
            if (GroundTransitions.canStandAt(world, sx, sy, sz)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isAerialAction(byte action) {
        return action == PathNodeAction.FLY || action == PathNodeAction.GLIDE_DOWN;
    }

    private static PathResult sliceSuffix(PathResult path, int startIdx) {
        int remaining = path.length() - startIdx;
        long[] steps = new long[remaining];
        byte[] actions = new byte[remaining];
        for (int i = 0; i < remaining; i++) {
            steps[i] = path.getStep(startIdx + i);
            actions[i] = i == 0 ? PathNodeAction.WALK : path.getAction(startIdx + i);
        }
        return new PathResult(steps, actions, path.isComplete(), 0, 0L, path.getStatus());
    }

    private static PathResult splice(PathResult prefix, PathResult suffixPath, int rejoinIdx) {
        int prefixLen = prefix.length();
        int tailLen = suffixPath.length() - (rejoinIdx + 1);
        int totalLen = prefixLen + Math.max(0, tailLen);
        long[] steps = new long[totalLen];
        byte[] actions = new byte[totalLen];
        for (int i = 0; i < prefixLen; i++) {
            steps[i] = prefix.getStep(i);
            actions[i] = prefix.getAction(i);
        }
        for (int i = 0; i < tailLen; i++) {
            int srcIdx = rejoinIdx + 1 + i;
            steps[prefixLen + i] = suffixPath.getStep(srcIdx);
            actions[prefixLen + i] = suffixPath.getAction(srcIdx);
        }
        return new PathResult(
                steps,
                actions,
                suffixPath.isComplete(),
                prefix.getExpandedNodes(),
                prefix.getElapsedNanos(),
                suffixPath.getStatus());
    }
}
