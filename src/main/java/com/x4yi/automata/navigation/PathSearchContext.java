package com.x4yi.automata.navigation;

import java.util.Arrays;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.Long2FloatMap;

final class PathSearchContext {

    static final int[] CARDINAL_DX = {1, -1, 0, 0};
    static final int[] CARDINAL_DZ = {0, 0, 1, -1};
    static final int[] DIAG_DX = {1, 1, -1, -1};
    static final int[] DIAG_DZ = {1, -1, 1, -1};

    static final float COST_CARDINAL = 1.0F;
    static final float COST_DIAGONAL = 1.4142135F;
    static final float COST_JUMP_UP = 1.35F;
    static final float COST_FALL_PER_BLOCK = 1.15F;
    static final float COST_SPRINT_JUMP_BASE = 2.10F;
    static final float COST_BREAK_THROUGH = 32.0F;
    static final float COST_ENCLOSED_STEP = 0.35F;
    static final float COST_TURN_PENALTY = 0.15F;
    static final float COST_EDGE_HAZARD_PENALTY = 0.4F;
    static final float COST_WATER_PENALTY = 5.5F;
    static final float COST_OPEN_DOOR = 1.5F;
    static final float COST_FLY_LEVEL = 0.80F;
    static final float COST_FLY_DIAGONAL = COST_FLY_LEVEL * COST_DIAGONAL;
    static final float COST_FLY_VERTICAL = 0.90F;
    static final float COST_FLY_ASCEND = 1.15F;
    static final float COST_FLY_DIAG_ASCEND = 1.50F;
    static final float COST_GLIDE_DOWN = 1.15F;
    static final float COST_GLIDE_DIAG_DOWN = 1.50F;
    static final float COST_GLIDE_VERTICAL = 0.95F;
    static final float COST_TAKEOFF = 1.25F;
    static final float HEURISTIC_FLY_VERTICAL = 0.35F;
    static final int MAX_FLIGHT_ALTITUDE_MARGIN = 18;
    static final float HEURISTIC_WEIGHT = 1.05F;
    static final float[] BARITONE_COEFFICIENTS = {1.5F, 2.0F, 2.5F, 3.0F, 4.0F, 5.0F, 10.0F};

    private PathSearchContext() {}

    static void offerNode(
            INavigationWorldView world,
            ScratchBuffers buf,
            long parentKey,
            int nx,
            int ny,
            int nz,
            float tentativeG,
            byte action,
            int goalX,
            int goalY,
            int goalZ) {
        if (ny < 0 || ny > 255) {
            return;
        }
        float dirPenalty = directionPenalty(buf, parentKey, nx, nz);
        if (action == PathNodeAction.BREAK_THROUGH && dirPenalty > 0.0F) {
            dirPenalty += 2.0F;
        }
        long key = PackedPos.pack(nx, ny, nz);
        float baseG = tentativeG + dirPenalty;

        int existingSlot = buf.table.findSlot(key);
        if (existingSlot >= 0) {
            byte existingState = buf.table.getState(existingSlot);
            if (existingState == PrimitiveNodeTable.STATE_CLOSED) {
                return;
            }
            if (existingState == PrimitiveNodeTable.STATE_OPEN && baseG >= buf.table.getGScore(existingSlot)) {
                return;
            }
        }

        float failurePenalty = buf.activePenalties != null ? Math.max(0.0F, buf.activePenalties.get(key)) : 0.0F;
        float doorPenalty = (world.isClosedDoor(nx, ny, nz) || world.isClosedDoor(nx, ny + 1, nz)) ? COST_OPEN_DOOR : 0.0F;
        boolean isWingAction = action == PathNodeAction.FLY || action == PathNodeAction.GLIDE_DOWN;
        float edgePenalty = isWingAction ? 0.0F : edgeHazardPenalty(world, nx, ny, nz);
        float adjustedG = baseG
                + failurePenalty
                + doorPenalty
                + edgePenalty
                + enclosedPenalty(world, nx, ny, nz)
                + waterPenalty(world, parentKey, nx, ny, nz, goalX, goalY, goalZ);

        int slot = existingSlot >= 0 ? existingSlot : buf.table.findOrInsertSlot(key);
        if (buf.table.getState(slot) == PrimitiveNodeTable.STATE_OPEN && adjustedG >= buf.table.getGScore(slot)) {
            return;
        }
        int addedScaffolds = PathNodeAction.scaffoldBlocksForAction(action);
        int nextScaffolds = addedScaffolds > 0
                ? Math.min(65535, buf.currentScaffolds + addedScaffolds)
                : buf.currentScaffolds;
        buf.table.updateSlot(slot, parentKey, adjustedG, action, PrimitiveNodeTable.STATE_OPEN, (short) nextScaffolds);
        float fScore = adjustedG + heuristic(nx, ny, nz, goalX, goalY, goalZ, buf.allowWingFlight) * HEURISTIC_WEIGHT;
        buf.heap.push(key, fScore);
    }

    static float heuristic(int x, int y, int z, int gx, int gy, int gz, boolean allowWingFlight) {
        int dx = Math.abs(gx - x);
        int dy = Math.abs(gy - y);
        int dz = Math.abs(gz - z);
        int minXZ = Math.min(dx, dz);
        int maxXZ = Math.max(dx, dz);
        float horiz = (minXZ * COST_DIAGONAL) + (maxXZ - minXZ);
        if (allowWingFlight) {
            return horiz * COST_FLY_LEVEL + dy * HEURISTIC_FLY_VERTICAL;
        }
        return horiz + dy * 1.15F;
    }

    static PathResult reconstructPath(
            INavigationWorldView world,
            PrimitiveNodeTable table,
            long endKey,
            long startKey,
            boolean complete,
            PathResult.Status status,
            int expanded,
            long elapsedNanos,
            ScratchBuffers buf) {
        int count = 0;
        long cursor = endKey;
        while (true) {
            buf.ensureReverseCapacity(count + 1);
            int slot = table.findSlot(cursor);
            buf.reverseKeys[count] = cursor;
            buf.reverseActions[count] = slot >= 0 ? table.getAction(slot) : PathNodeAction.WALK;
            count++;
            if (cursor == startKey || slot < 0) {
                break;
            }
            long parent = table.getParent(slot);
            if (parent == cursor) {
                break;
            }
            cursor = parent;
        }

        long[] steps = new long[count];
        byte[] actions = new byte[count];
        for (int i = 0; i < count; i++) {
            int rev = count - 1 - i;
            steps[i] = buf.reverseKeys[rev];
            actions[i] = buf.reverseActions[rev];
        }
        return PathSmoother.smoothWalkSegments(world, steps, actions, count, complete, status, expanded, elapsedNanos, buf);
    }

    static long selectBestPartialKey(
            INavigationWorldView world,
            boolean allowWingFlight,
            int startX,
            int startY,
            int startZ,
            int goalY,
            long startKey,
            float startH,
            long bestKey,
            float bestH,
            long[] coeffBestKeys) {
        boolean bestTrappedUnderCeiling = allowWingFlight
                && goalY > startY
                && bestKey != startKey
                && !FlightTransitions.isAirFlightCell(world, PackedPos.unpackX(bestKey), PackedPos.unpackY(bestKey) + 2, PackedPos.unpackZ(bestKey));
        if (!bestTrappedUnderCeiling && goalY >= startY && bestKey != startKey && bestH < startH - 1.5F) {
            int bdx = PackedPos.unpackX(bestKey) - startX;
            int bdy = PackedPos.unpackY(bestKey) - startY;
            int bdz = PackedPos.unpackZ(bestKey) - startZ;
            if ((bdx * bdx + bdy * bdy + bdz * bdz) >= 4) {
                return bestKey;
            }
        }
        int startIdx = goalY >= startY ? coeffBestKeys.length - 1 : 0;
        int step = goalY >= startY ? -1 : 1;
        for (int i = startIdx; i >= 0 && i < coeffBestKeys.length; i += step) {
            long candidate = coeffBestKeys[i];
            if (candidate == startKey) {
                continue;
            }
            int dx = PackedPos.unpackX(candidate) - startX;
            int dy = PackedPos.unpackY(candidate) - startY;
            int dz = PackedPos.unpackZ(candidate) - startZ;
            if ((dx * dx + dy * dy + dz * dz) >= 16) {
                return candidate;
            }
        }
        return (bestKey != startKey && bestH < startH - 1.5F) ? bestKey : startKey;
    }

    private static float directionPenalty(ScratchBuffers buf, long parentKey, int nx, int nz) {
        if (buf.currentPrevDx == 0 && buf.currentPrevDz == 0) {
            return 0.0F;
        }
        int px = PackedPos.unpackX(parentKey);
        int pz = PackedPos.unpackZ(parentKey);
        int curDx = Integer.compare(nx, px);
        int curDz = Integer.compare(nz, pz);
        if (buf.currentPrevDx != curDx || buf.currentPrevDz != curDz) {
            return COST_TURN_PENALTY;
        }
        return 0.0F;
    }

    private static float edgeHazardPenalty(INavigationWorldView world, int nx, int ny, int nz) {
        for (int dir = 0; dir < 4; dir++) {
            int ax = nx + CARDINAL_DX[dir];
            int az = nz + CARDINAL_DZ[dir];
            if (world.isHazard(ax, ny, az) || world.isHazard(ax, ny - 1, az)) {
                return COST_EDGE_HAZARD_PENALTY;
            }
            if (world.isPassable(ax, ny - 1, az)
                    && world.isPassable(ax, ny - 2, az)
                    && world.isPassable(ax, ny - 3, az)) {
                return COST_EDGE_HAZARD_PENALTY;
            }
        }
        return 0.0F;
    }

    private static float enclosedPenalty(INavigationWorldView world, int nx, int ny, int nz) {
        return world.isPassable(nx, ny + 2, nz) ? 0.0F : COST_ENCLOSED_STEP;
    }

    private static float waterPenalty(
            INavigationWorldView world,
            long parentKey,
            int nx,
            int ny,
            int nz,
            int goalX,
            int goalY,
            int goalZ) {
        if (!(world.isWater(nx, ny, nz) || world.isWater(nx, ny - 1, nz))) {
            return 0.0F;
        }
        int px = PackedPos.unpackX(parentKey);
        int py = PackedPos.unpackY(parentKey);
        int pz = PackedPos.unpackZ(parentKey);
        boolean alreadyInWater = world.isWater(px, py, pz) || world.isWater(px, py - 1, pz);
        boolean goalInWater = world.isWater(goalX, goalY, goalZ) || world.isWater(goalX, goalY - 1, goalZ);
        return (alreadyInWater || goalInWater) ? 1.0F : COST_WATER_PENALTY;
    }

    static final class ScratchBuffers {
        final PrimitiveMinHeap heap;
        final PrimitiveNodeTable table;
        final long[] coeffBestKeys = new long[BARITONE_COEFFICIENTS.length];
        final float[] coeffBestScores = new float[BARITONE_COEFFICIENTS.length];
        long[] reverseKeys;
        byte[] reverseActions;
        int currentScaffolds;
        int currentPrevDx;
        int currentPrevDz;
        int followerCount;
        boolean allowWingFlight;
        @Nullable
        Long2FloatMap activePenalties;

        ScratchBuffers(int expectedNodes) {
            this.heap = new PrimitiveMinHeap(expectedNodes);
            this.table = new PrimitiveNodeTable(expectedNodes);
            this.reverseKeys = new long[256];
            this.reverseActions = new byte[256];
        }

        void reset() {
            heap.clear();
            heap.shrinkIfLarger(32768, 8192);
            table.clear();
            table.shrinkIfLarger(65536, 8192);
            if (reverseKeys.length > 4096) {
                reverseKeys = new long[256];
                reverseActions = new byte[256];
            }
        }

        void ensureReverseCapacity(int needed) {
            if (needed > reverseKeys.length) {
                int next = Math.max(needed, reverseKeys.length << 1);
                reverseKeys = Arrays.copyOf(reverseKeys, next);
                reverseActions = Arrays.copyOf(reverseActions, next);
            }
        }
    }
}
