package com.x4yi.automata.navigation;

import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.Long2FloatMap;

public final class AutomatonPathfinder {

    private static final ThreadLocal<PathSearchContext.ScratchBuffers> SCRATCH =
            ThreadLocal.withInitial(() -> new PathSearchContext.ScratchBuffers(PathfindingSettings.DEFAULT_MAX_NODES));

    private AutomatonPathfinder() {}

    public static PathResult findPath(
            INavigationWorldView world,
            int startX,
            int startY,
            int startZ,
            int goalX,
            int goalY,
            int goalZ,
            PathfindingSettings settings,
            @Nullable AtomicBoolean cancelled) {
        return findPath(world, startX, startY, startZ, goalX, goalY, goalZ, settings, cancelled, null);
    }

    public static PathResult findPath(
            INavigationWorldView world,
            int startX,
            int startY,
            int startZ,
            int goalX,
            int goalY,
            int goalZ,
            PathfindingSettings settings,
            @Nullable AtomicBoolean cancelled,
            @Nullable Long2FloatMap nodePenalties) {
        return findPath(world, startX, startY, startZ, goalX, goalY, goalZ, settings, cancelled, nodePenalties, RiskAssessor.RiskContext.DEFAULT, 0);
    }

    public static PathResult findPath(
            INavigationWorldView world,
            int startX,
            int startY,
            int startZ,
            int goalX,
            int goalY,
            int goalZ,
            PathfindingSettings settings,
            @Nullable AtomicBoolean cancelled,
            @Nullable Long2FloatMap nodePenalties,
            @Nullable RiskAssessor.RiskContext riskContext,
            int followerCount) {
        if (!settings.allowScaffolding() && !settings.allowBreakThrough()) {
            return runSinglePass(world, startX, startY, startZ, goalX, goalY, goalZ, settings, cancelled, nodePenalties, followerCount);
        }
        PathResult phaseA = runSinglePass(
                world, startX, startY, startZ, goalX, goalY, goalZ,
                settings.naturalOnly(), cancelled, nodePenalties, followerCount);
        if (phaseA.getStatus() == PathResult.Status.CANCELLED) {
            return phaseA;
        }
        if (phaseA.getStatus() == PathResult.Status.FOUND) {
            if (!hasSprintJump(phaseA) || RiskAssessor.shouldPreferParkourOverConstruction(world, phaseA, riskContext)) {
                return phaseA;
            }
            PathResult phaseB = runSinglePass(
                    world, startX, startY, startZ, goalX, goalY, goalZ,
                    settings.withoutParkour(), cancelled, nodePenalties, followerCount);
            if (phaseB.getStatus() == PathResult.Status.CANCELLED) {
                return phaseB;
            }
            return phaseB.isComplete() ? phaseB : phaseA;
        }
        if (phaseA.getStatus() == PathResult.Status.BUDGET_HIT && !phaseA.isEmpty()) {
            return phaseA;
        }
        return runSinglePass(world, startX, startY, startZ, goalX, goalY, goalZ, settings, cancelled, nodePenalties, followerCount);
    }

    public static PathResult findSinglePhasePath(
            INavigationWorldView world,
            int startX,
            int startY,
            int startZ,
            int goalX,
            int goalY,
            int goalZ,
            PathfindingSettings settings,
            @Nullable AtomicBoolean cancelled,
            @Nullable Long2FloatMap nodePenalties) {
        return runSinglePass(world, startX, startY, startZ, goalX, goalY, goalZ, settings, cancelled, nodePenalties, 0);
    }

    public static int traceSafeFallY(INavigationWorldView world, int x, int startY, int z, int maxFall) {
        return GroundTransitions.traceSafeFallY(world, x, startY, z, maxFall);
    }

    private static boolean hasSprintJump(PathResult result) {
        for (int i = 0, len = result.length(); i < len; i++) {
            if (result.getAction(i) == PathNodeAction.SPRINT_JUMP) {
                return true;
            }
        }
        return false;
    }

    private static PathResult runSinglePass(
            INavigationWorldView world,
            int startX,
            int startY,
            int startZ,
            int goalX,
            int goalY,
            int goalZ,
            PathfindingSettings settings,
            @Nullable AtomicBoolean cancelled,
            @Nullable Long2FloatMap nodePenalties,
            int followerCount) {
        long startNanos = System.nanoTime();
        long startKey = PackedPos.pack(startX, startY, startZ);
        long goalKey = PackedPos.pack(goalX, goalY, goalZ);
        if (startKey == goalKey) {
            return new PathResult(new long[] {startKey}, new byte[] {PathNodeAction.WALK}, true, 0, System.nanoTime() - startNanos, PathResult.Status.FOUND);
        }

        PathSearchContext.ScratchBuffers buf = SCRATCH.get();
        buf.reset();
        buf.activePenalties = nodePenalties;
        buf.allowWingFlight = settings.allowWingFlight();
        buf.followerCount = Math.max(0, followerCount);
        try {
            buf.table.putOrUpdate(startKey, startKey, 0.0F, PathNodeAction.WALK, PrimitiveNodeTable.STATE_OPEN);
            float startH = PathSearchContext.heuristic(startX, startY, startZ, goalX, goalY, goalZ, buf.allowWingFlight);
            buf.heap.push(startKey, startH);

            long bestKey = startKey;
            float bestH = startH;
            long[] coeffBestKeys = buf.coeffBestKeys;
            float[] coeffBestScores = buf.coeffBestScores;
            for (int i = 0; i < PathSearchContext.BARITONE_COEFFICIENTS.length; i++) {
                coeffBestKeys[i] = startKey;
                coeffBestScores[i] = PathSearchContext.BARITONE_COEFFICIENTS[i] * startH;
            }

            int expanded = 0;
            int maxNodes = Math.max(64, settings.maxExpandedNodes());
            long maxDurationNanos = settings.maxDurationNanos();
            int maxFlightY = Math.min(253, Math.max(startY, goalY) + PathSearchContext.MAX_FLIGHT_ALTITUDE_MARGIN);
            boolean timedOut = false;

            while (!buf.heap.isEmpty() && expanded < maxNodes) {
                if ((expanded & 63) == 0) {
                    if (cancelled != null && cancelled.get()) {
                        return PathResult.CANCELLED_EMPTY;
                    }
                    if (expanded > 0 && maxDurationNanos > 0L && (System.nanoTime() - startNanos) >= maxDurationNanos) {
                        timedOut = true;
                        break;
                    }
                }

                long currentKey = buf.heap.popKey();
                int currentSlot = buf.table.findSlot(currentKey);
                if (currentSlot < 0 || buf.table.getState(currentSlot) == PrimitiveNodeTable.STATE_CLOSED) {
                    continue;
                }

                buf.table.setClosed(currentSlot);
                float currentG = buf.table.getGScore(currentSlot);
                buf.currentScaffolds = buf.table.getScaffoldsUsed(currentSlot);
                byte currentAction = buf.table.getAction(currentSlot);
                long grandParent = buf.table.getParent(currentSlot);
                if (grandParent == currentKey) {
                    buf.currentPrevDx = 0;
                    buf.currentPrevDz = 0;
                } else {
                    buf.currentPrevDx = Integer.compare(PackedPos.unpackX(currentKey), PackedPos.unpackX(grandParent));
                    buf.currentPrevDz = Integer.compare(PackedPos.unpackZ(currentKey), PackedPos.unpackZ(grandParent));
                }
                expanded++;

                int cx = PackedPos.unpackX(currentKey);
                int cy = PackedPos.unpackY(currentKey);
                int cz = PackedPos.unpackZ(currentKey);
                if (currentKey == goalKey) {
                    return PathSearchContext.reconstructPath(world, buf.table, currentKey, startKey, true, PathResult.Status.FOUND, expanded, System.nanoTime() - startNanos, buf);
                }

                float currentH = PathSearchContext.heuristic(cx, cy, cz, goalX, goalY, goalZ, buf.allowWingFlight);
                if (currentH < bestH) {
                    bestH = currentH;
                    bestKey = currentKey;
                }
                for (int i = 0; i < PathSearchContext.BARITONE_COEFFICIENTS.length; i++) {
                    float fCoeff = currentG + PathSearchContext.BARITONE_COEFFICIENTS[i] * currentH;
                    if (fCoeff < coeffBestScores[i]) {
                        coeffBestScores[i] = fCoeff;
                        coeffBestKeys[i] = currentKey;
                    }
                }

                expandNode(world, buf, settings, currentKey, cx, cy, cz, currentG, goalX, goalY, goalZ, maxFlightY, currentAction);
            }

            boolean budgetHit = (timedOut || expanded >= maxNodes) && !buf.heap.isEmpty();
            long partialKey = PathSearchContext.selectBestPartialKey(
                    world, buf.allowWingFlight, startX, startY, startZ, goalY, startKey, startH, bestKey, bestH, coeffBestKeys);
            boolean reached = partialKey == goalKey;
            PathResult.Status status = reached
                    ? PathResult.Status.FOUND
                    : (budgetHit ? PathResult.Status.BUDGET_HIT : PathResult.Status.EXHAUSTED);
            if (!reached && partialKey == startKey) {
                return new PathResult(new long[0], new byte[0], false, expanded, System.nanoTime() - startNanos, status);
            }
            return PathSearchContext.reconstructPath(world, buf.table, partialKey, startKey, reached, status, expanded, System.nanoTime() - startNanos, buf);
        } finally {
            buf.activePenalties = null;
        }
    }

    private static void expandNode(
            INavigationWorldView world,
            PathSearchContext.ScratchBuffers buf,
            PathfindingSettings settings,
            long parentKey,
            int cx,
            int cy,
            int cz,
            float currentG,
            int goalX,
            int goalY,
            int goalZ,
            int maxFlightY,
            byte parentAction) {
        boolean virtualSupport = PathNodeAction.isScaffoldAction(parentAction);
        byte belowCell = virtualSupport ? BlockCellType.SOLID : world.getCellType(cx, cy - 1, cz);
        boolean grounded = virtualSupport
                || belowCell == BlockCellType.SOLID
                || belowCell == BlockCellType.UNBREAKABLE
                || belowCell == BlockCellType.LOW_SOLID
                || belowCell == BlockCellType.TALL_OBSTACLE;
        boolean onLowSupport = !virtualSupport && belowCell == BlockCellType.LOW_SOLID;
        byte feetCell = world.getCellType(cx, cy, cz);
        boolean inWater = feetCell == BlockCellType.WATER || belowCell == BlockCellType.WATER;
        boolean canScaffoldMore = settings.allowScaffolding()
                && (settings.availableScaffoldBlocks() == Integer.MAX_VALUE
                        || buf.currentScaffolds < settings.availableScaffoldBlocks());

        if (grounded || inWater) {
            GroundTransitions.expandCardinalGround(
                    world, buf, settings, parentKey, cx, cy, cz, currentG, goalX, goalY, goalZ, grounded, onLowSupport, canScaffoldMore);
            if (grounded && settings.allowSprintJump() && world.isPassable(cx, cy + 2, cz)) {
                ParkourTransitions.tryDiagonalParkourJumps(world, buf, parentKey, cx, cy, cz, currentG, goalX, goalY, goalZ, onLowSupport);
            }
            if (feetCell == BlockCellType.WATER) {
                GroundTransitions.expandWaterVertical(world, buf, parentKey, cx, cy, cz, currentG, goalX, goalY, goalZ);
            }
            if (grounded && !onLowSupport && canScaffoldMore) {
                ScaffoldTransitions.tryPillarUp(world, buf, parentKey, cx, cy, cz, currentG, goalX, goalY, goalZ);
            }
            GroundTransitions.expandDiagonals(world, buf, settings, parentKey, cx, cy, cz, currentG, goalX, goalY, goalZ, grounded);
        } else if (!settings.allowWingFlight()) {
            int landY = GroundTransitions.traceSafeFallY(world, cx, cy, cz, settings.maxFallDistance());
            if (landY != Integer.MIN_VALUE && landY < cy) {
                float fallCost = (cy - landY) * PathSearchContext.COST_FALL_PER_BLOCK;
                PathSearchContext.offerNode(world, buf, parentKey, cx, landY, cz, currentG + fallCost, PathNodeAction.FALL, goalX, goalY, goalZ);
            }
        }
        if (settings.allowWingFlight()) {
            FlightTransitions.tryWingFlightMoves(world, buf, parentKey, parentAction, cx, cy, cz, currentG, goalX, goalY, goalZ, maxFlightY);
        }
    }
}
