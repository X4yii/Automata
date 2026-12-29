package com.x4yi.automata.ai.jobs;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.util.math.BlockPos;

final class TreePlan {

    private final Set<BlockPos> clusterSet;
    private final Deque<BlockPos> logQueue = new ArrayDeque<>();
    private final BlockPos baseAnchor;
    private final int minY;
    private final int maxY;
    private final boolean twoByTwo;

    TreePlan(
            List<BlockPos> logs,
            Set<BlockPos> clusterSet,
            BlockPos baseAnchor,
            int minY,
            int maxY,
            boolean twoByTwo) {
        this.clusterSet = clusterSet;
        this.baseAnchor = baseAnchor.toImmutable();
        this.minY = minY;
        this.maxY = maxY;
        this.twoByTwo = twoByTwo;

        List<BlockPos> sorted = new ArrayList<>(logs);
        sorted.sort(Comparator.comparingInt(BlockPos::getY)
                .thenComparingInt(p -> isClimbCorner(p) ? 0 : 1)
                .thenComparingDouble(p -> p.distanceSq(baseAnchor)));
        this.logQueue.addAll(sorted);
    }

    boolean isClimbCorner(BlockPos pos) {
        return pos.getX() == baseAnchor.getX() && pos.getZ() == baseAnchor.getZ();
    }

    boolean contains(BlockPos pos) {
        return clusterSet.contains(pos);
    }

    boolean isEmpty() {
        return logQueue.isEmpty();
    }

    @Nullable
    BlockPos pollNext() {
        return logQueue.pollFirst();
    }

    void pushFront(BlockPos pos) {
        if (clusterSet.contains(pos) && !logQueue.contains(pos)) {
            logQueue.addFirst(pos.toImmutable());
        }
    }

    BlockPos getBaseAnchor() {
        return baseAnchor;
    }

    int getMinY() {
        return minY;
    }

    int getMaxY() {
        return maxY;
    }

    boolean isTwoByTwo() {
        return twoByTwo;
    }
}
