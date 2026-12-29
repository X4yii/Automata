package com.x4yi.automata.movement;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import com.x4yi.automata.config.AutomataConfig;

public final class ParkourAttemptTracker {

    private final Long2IntOpenHashMap failedJumpCounts = new Long2IntOpenHashMap();
    private long cooldownUntilTick;
    private int totalRecentFailures;

    public static long pairKey(long takeoffKey, long landingKey) {
        return takeoffKey * 0x9E3779B97F4A7C15L ^ Long.rotateLeft(landingKey, 19);
    }

    public boolean recordFailure(long takeoffKey, long landingKey, long nowTick) {
        long key = pairKey(takeoffKey, landingKey);
        int next = failedJumpCounts.get(key) + 1;
        if (failedJumpCounts.size() > 64) {
            failedJumpCounts.clear();
        }
        failedJumpCounts.put(key, next);
        totalRecentFailures = Math.min(20, totalRecentFailures + 1);
        cooldownUntilTick = nowTick + Math.max(5, AutomataConfig.parkourRetryCooldownTicks);
        return next >= Math.max(1, AutomataConfig.parkourMaxAttempts);
    }

    public void recordSuccess(long takeoffKey, long landingKey) {
        failedJumpCounts.remove(pairKey(takeoffKey, landingKey));
        if (totalRecentFailures > 0) {
            totalRecentFailures--;
        }
        cooldownUntilTick = 0L;
    }

    public boolean isOnCooldown(long nowTick) {
        return nowTick < cooldownUntilTick;
    }

    public int getFailedAttempts(long takeoffKey, long landingKey) {
        return failedJumpCounts.get(pairKey(takeoffKey, landingKey));
    }

    public int getTotalRecentFailures() {
        return totalRecentFailures;
    }

    public void clearAll() {
        failedJumpCounts.clear();
        cooldownUntilTick = 0L;
        totalRecentFailures = 0;
    }
}
