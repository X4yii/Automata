package com.x4yi.automata.ai.jobs;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import net.minecraft.util.math.BlockPos;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.navigation.PackedPos;

public final class AreaBlacklistTracker {

    private static final int MAX_BACKOFF_SHIFT = 4;
    private static final int REGION_SHIFT = 2;
    private static final int REGION_ESCALATION_THRESHOLD = 3;
    private static final int MAX_REGION_FAILURES = 16;
    private static final int PRUNE_THRESHOLD = 64;
    private static final int FAILURE_MAP_PRUNE_LIMIT = 256;

    private final Long2LongOpenHashMap unreachableUntil = new Long2LongOpenHashMap();
    private final Long2IntOpenHashMap failureCounts = new Long2IntOpenHashMap();
    private final Long2LongOpenHashMap failureDecayUntil = new Long2LongOpenHashMap();
    private final Long2IntOpenHashMap regionFailures = new Long2IntOpenHashMap();
    private final Long2LongOpenHashMap regionDecayUntil = new Long2LongOpenHashMap();
    private final long baseDurationTicks;
    private final long maxDurationTicks;

    public AreaBlacklistTracker() {
        this(AutomataConfig.workBlacklistBaseTicks, AutomataConfig.workBlacklistMaxTicks);
    }

    public AreaBlacklistTracker(long baseDurationTicks) {
        this(baseDurationTicks, Math.max(baseDurationTicks * 8L, AutomataConfig.workBlacklistMaxTicks));
    }

    public AreaBlacklistTracker(long baseDurationTicks, long maxDurationTicks) {
        this.baseDurationTicks = Math.max(1L, baseDurationTicks);
        this.maxDurationTicks = Math.max(this.baseDurationTicks, maxDurationTicks);
        this.unreachableUntil.defaultReturnValue(Long.MIN_VALUE);
        this.failureCounts.defaultReturnValue(0);
        this.failureDecayUntil.defaultReturnValue(Long.MIN_VALUE);
        this.regionFailures.defaultReturnValue(0);
        this.regionDecayUntil.defaultReturnValue(Long.MIN_VALUE);
    }

    public boolean isBlacklisted(BlockPos pos, long now) {
        if (pos == null) {
            return false;
        }
        long key = pos.toLong();
        long until = unreachableUntil.get(key);
        if (until == Long.MIN_VALUE) {
            return false;
        }
        if (now >= until) {
            unreachableUntil.remove(key);
            return false;
        }
        return true;
    }

    public void blacklist(BlockPos pos, long now) {
        if (pos == null) {
            return;
        }
        long key = pos.toLong();
        long regionKey = regionKeyFor(pos);
        long decayExpiry = failureDecayUntil.get(key);
        int prevCount = (decayExpiry != Long.MIN_VALUE && now < decayExpiry) ? failureCounts.get(key) : 0;
        long regionExpiry = regionDecayUntil.get(regionKey);
        int prevRegion = (regionExpiry != Long.MIN_VALUE && now < regionExpiry) ? regionFailures.get(regionKey) : 0;
        int regionCount = Math.min(MAX_REGION_FAILURES, prevRegion + 1);
        regionFailures.put(regionKey, regionCount);
        regionDecayUntil.put(regionKey, now + maxDurationTicks * 2L);

        int effectiveShift = Math.min(MAX_BACKOFF_SHIFT, prevCount + (regionCount >= REGION_ESCALATION_THRESHOLD ? 1 : 0));
        long duration = computeBackoffDuration(baseDurationTicks, maxDurationTicks, effectiveShift);
        unreachableUntil.put(key, now + duration);
        failureCounts.put(key, Math.min(MAX_BACKOFF_SHIFT, prevCount + 1));
        failureDecayUntil.put(key, now + Math.max(duration * 2L, maxDurationTicks));
        pruneIfNeeded(now);
    }

    public int getFailureCount(BlockPos pos) {
        return pos == null ? 0 : failureCounts.get(pos.toLong());
    }

    public long getRemainingTicks(BlockPos pos, long now) {
        if (pos == null) {
            return 0L;
        }
        long until = unreachableUntil.get(pos.toLong());
        if (until == Long.MIN_VALUE || now >= until) {
            return 0L;
        }
        return until - now;
    }

    public boolean blacklistStuckGoalIfPresent(AutomatonAIContext ctx, long now) {
        long stuckGoal = ctx.getMovement().getLastStuckGoal();
        if (stuckGoal == Long.MIN_VALUE) {
            return false;
        }
        BlockPos pos = new BlockPos(
                PackedPos.unpackX(stuckGoal),
                PackedPos.unpackY(stuckGoal),
                PackedPos.unpackZ(stuckGoal));
        blacklist(pos, now);
        return true;
    }

    public boolean hasActiveEntries(long now) {
        for (ObjectIterator<Long2LongMap.Entry> it = unreachableUntil.long2LongEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getLongValue() > now) {
                return true;
            }
            it.remove();
        }
        return false;
    }

    public void clear() {
        unreachableUntil.clear();
        failureCounts.clear();
        failureDecayUntil.clear();
        regionFailures.clear();
        regionDecayUntil.clear();
    }

    static long computeBackoffDuration(long baseTicks, long maxTicks, int shift) {
        int clamped = Math.max(0, Math.min(MAX_BACKOFF_SHIFT, shift));
        long scaled = baseTicks << clamped;
        if (scaled < baseTicks) {
            return maxTicks;
        }
        return Math.min(maxTicks, scaled);
    }

    private static long regionKeyFor(BlockPos pos) {
        return PackedPos.pack(
                pos.getX() >> REGION_SHIFT,
                (pos.getY() >> REGION_SHIFT) & 255,
                pos.getZ() >> REGION_SHIFT);
    }

    private void pruneIfNeeded(long now) {
        if (unreachableUntil.size() > PRUNE_THRESHOLD) {
            for (ObjectIterator<Long2LongMap.Entry> it = unreachableUntil.long2LongEntrySet().fastIterator(); it.hasNext();) {
                if (it.next().getLongValue() <= now) {
                    it.remove();
                }
            }
        }
        if (failureDecayUntil.size() > FAILURE_MAP_PRUNE_LIMIT) {
            for (ObjectIterator<Long2LongMap.Entry> it = failureDecayUntil.long2LongEntrySet().fastIterator(); it.hasNext();) {
                Long2LongMap.Entry entry = it.next();
                if (entry.getLongValue() <= now) {
                    failureCounts.remove(entry.getLongKey());
                    it.remove();
                }
            }
        }
        if (regionDecayUntil.size() > FAILURE_MAP_PRUNE_LIMIT) {
            for (ObjectIterator<Long2LongMap.Entry> it = regionDecayUntil.long2LongEntrySet().fastIterator(); it.hasNext();) {
                Long2LongMap.Entry entry = it.next();
                if (entry.getLongValue() <= now) {
                    regionFailures.remove(entry.getLongKey());
                    it.remove();
                }
            }
        }
    }
}
