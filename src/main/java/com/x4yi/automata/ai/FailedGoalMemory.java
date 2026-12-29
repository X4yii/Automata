package com.x4yi.automata.ai;

import java.util.List;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.Long2FloatMap;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;

import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;

final class FailedGoalMemory {

    private static final long FAILED_GOAL_BASE_COOLDOWN_TICKS = 30L;
    private static final int FAILED_MEMORY_CAPACITY = 16;

    private final long[] failedGoalKeys = new long[FAILED_MEMORY_CAPACITY];
    private final long[] failedUntilTicks = new long[FAILED_MEMORY_CAPACITY];
    private final int[] failedCounts = new int[FAILED_MEMORY_CAPACITY];
    private final Long2FloatOpenHashMap failurePenalties = new Long2FloatOpenHashMap();
    private final Long2LongOpenHashMap failureExpiry = new Long2LongOpenHashMap();
    private int failedCursor;

    boolean isGoalOnCooldown(BlockPos goal, long now) {
        long key = PackedPos.pack(goal.getX(), goal.getY(), goal.getZ());
        for (int i = 0; i < FAILED_MEMORY_CAPACITY; i++) {
            if (failedGoalKeys[i] == key && failedUntilTicks[i] > now) {
                return true;
            }
        }
        return false;
    }

    void recordFailedGoal(BlockPos goal, long now) {
        long key = PackedPos.pack(goal.getX(), goal.getY(), goal.getZ());
        for (int i = 0; i < FAILED_MEMORY_CAPACITY; i++) {
            if (failedGoalKeys[i] == key) {
                int count = Math.min(3, failedCounts[i] + 1);
                failedCounts[i] = count;
                failedUntilTicks[i] = now + (FAILED_GOAL_BASE_COOLDOWN_TICKS << count);
                return;
            }
        }
        failedGoalKeys[failedCursor] = key;
        failedCounts[failedCursor] = 0;
        failedUntilTicks[failedCursor] = now + FAILED_GOAL_BASE_COOLDOWN_TICKS;
        failedCursor = (failedCursor + 1) % FAILED_MEMORY_CAPACITY;
    }

    void clearFailedGoal(BlockPos goal) {
        long key = PackedPos.pack(goal.getX(), goal.getY(), goal.getZ());
        for (int i = 0; i < FAILED_MEMORY_CAPACITY; i++) {
            if (failedGoalKeys[i] == key) {
                failedUntilTicks[i] = 0L;
                failedCounts[i] = 0;
            }
        }
    }

    void clearAllFailedGoals() {
        for (int i = 0; i < FAILED_MEMORY_CAPACITY; i++) {
            failedUntilTicks[i] = 0L;
            failedCounts[i] = 0;
        }
    }

    void recordMovementFailure(long packedPos, long now, float delta) {
        if (packedPos == Long.MIN_VALUE) {
            return;
        }
        float updated = Math.min(260.0F, failurePenalties.get(packedPos) + delta);
        failurePenalties.put(packedPos, updated);
        failureExpiry.put(packedPos, now + 360L);
    }

    @Nullable
    Long2FloatMap snapshotActivePenalties(EntityAutomaton bot, List<Entity> hazardEntities, long now) {
        Long2FloatOpenHashMap map = null;
        if (!failurePenalties.isEmpty()) {
            LongIterator it = failureExpiry.keySet().iterator();
            while (it.hasNext()) {
                long k = it.nextLong();
                if (now >= failureExpiry.get(k)) {
                    it.remove();
                    failurePenalties.remove(k);
                }
            }
            if (!failurePenalties.isEmpty()) {
                map = new Long2FloatOpenHashMap(failurePenalties);
            }
        }
        double botHalfW = bot.width * 0.5D;
        for (int i = 0, n = hazardEntities.size(); i < n; i++) {
            Entity entity = hazardEntities.get(i);
            if (!ExplosiveHazardDetector.isStaticAreaHazard(entity)) {
                continue;
            }
            if (map == null) {
                map = new Long2FloatOpenHashMap();
            }
            double minClearance = ExplosiveHazardDetector.computeEffectiveStaticHazardRadius(entity)
                    + botHalfW
                    + ExplosiveHazardDetector.STATIC_HAZARD_MARGIN_BLOCKS;
            int r = MathHelper.ceil(minClearance);
            double rSq = minClearance * minClearance;
            int cx = MathHelper.floor(entity.posX);
            int cy = MathHelper.floor(entity.posY);
            int cz = MathHelper.floor(entity.posZ);
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dz * dz > rSq) {
                        continue;
                    }
                    for (int dy = 0; dy <= 1; dy++) {
                        long packed = PackedPos.pack(cx + dx, cy + dy, cz + dz);
                        if (map.get(packed) < 90.0F) {
                            map.put(packed, 90.0F);
                        }
                    }
                }
            }
        }
        return map;
    }
}
