package com.x4yi.automata.navigation;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.util.math.BlockPos;

import com.x4yi.automata.config.AutomataConfig;

public final class RouteViabilityService {

    public enum Verdict {
        NATURAL_AVAILABLE,
        NATURAL_EXHAUSTED,
        UNKNOWN
    }

    private static final int MAX_ENTRIES_PER_DIM = 96;
    private static final int REGION_SHIFT = 2;

    private static final class CacheEntry {
        final Verdict verdict;
        final long expireTick;
        final int minChunkX;
        final int maxChunkX;
        final int minChunkZ;
        final int maxChunkZ;

        CacheEntry(Verdict verdict, long expireTick, int minChunkX, int maxChunkX, int minChunkZ, int maxChunkZ) {
            this.verdict = verdict;
            this.expireTick = expireTick;
            this.minChunkX = minChunkX;
            this.maxChunkX = maxChunkX;
            this.minChunkZ = minChunkZ;
            this.maxChunkZ = maxChunkZ;
        }

        boolean intersectsChunk(int cx, int cz) {
            return cx >= minChunkX - 1 && cx <= maxChunkX + 1 && cz >= minChunkZ - 1 && cz <= maxChunkZ + 1;
        }
    }

    private static final Map<Integer, ConcurrentHashMap<Long, CacheEntry>> CACHE = new ConcurrentHashMap<>();
    private static final Map<Integer, AtomicLong> GENERATIONS = new ConcurrentHashMap<>();

    private RouteViabilityService() {}

    public static long captureGeneration(int dimensionId) {
        return GENERATIONS.computeIfAbsent(dimensionId, k -> new AtomicLong(0L)).get();
    }

    public static long pairKey(BlockPos start, BlockPos goal) {
        int sx = start.getX() >> REGION_SHIFT;
        int sy = start.getY() >> REGION_SHIFT;
        int sz = start.getZ() >> REGION_SHIFT;
        int gx = goal.getX() >> REGION_SHIFT;
        int gy = goal.getY() >> REGION_SHIFT;
        int gz = goal.getZ() >> REGION_SHIFT;
        long h1 = PackedPos.pack(sx, sy & 255, sz);
        long h2 = PackedPos.pack(gx, gy & 255, gz);
        return h1 * 0x9E3779B97F4A7C15L ^ Long.rotateLeft(h2, 23);
    }

    public static Verdict getCachedVerdict(int dimensionId, BlockPos start, BlockPos goal, long nowTick) {
        ConcurrentHashMap<Long, CacheEntry> dimCache = CACHE.get(dimensionId);
        if (dimCache == null) {
            return Verdict.UNKNOWN;
        }
        long key = pairKey(start, goal);
        CacheEntry entry = dimCache.get(key);
        if (entry == null) {
            return Verdict.UNKNOWN;
        }
        if (nowTick >= entry.expireTick) {
            dimCache.remove(key, entry);
            return Verdict.UNKNOWN;
        }
        return entry.verdict;
    }

    public static void recordVerdict(
            int dimensionId,
            BlockPos start,
            BlockPos goal,
            Verdict verdict,
            long nowTick) {
        recordVerdict(dimensionId, start, goal, verdict, nowTick, captureGeneration(dimensionId));
    }

    public static void recordVerdict(
            int dimensionId,
            BlockPos start,
            BlockPos goal,
            Verdict verdict,
            long nowTick,
            long expectedGeneration) {
        if (verdict == Verdict.UNKNOWN) {
            return;
        }
        if (captureGeneration(dimensionId) != expectedGeneration) {
            return;
        }
        ConcurrentHashMap<Long, CacheEntry> dimCache = CACHE.computeIfAbsent(dimensionId, k -> new ConcurrentHashMap<>());
        if (dimCache.size() >= MAX_ENTRIES_PER_DIM) {
            pruneExpired(dimCache, nowTick);
            if (dimCache.size() >= MAX_ENTRIES_PER_DIM) {
                dimCache.clear();
            }
        }
        int minCx = Math.min(start.getX() >> 4, goal.getX() >> 4);
        int maxCx = Math.max(start.getX() >> 4, goal.getX() >> 4);
        int minCz = Math.min(start.getZ() >> 4, goal.getZ() >> 4);
        int maxCz = Math.max(start.getZ() >> 4, goal.getZ() >> 4);
        long expire = nowTick + Math.max(5, AutomataConfig.routeViabilityCacheTtlTicks);
        dimCache.put(pairKey(start, goal), new CacheEntry(verdict, expire, minCx, maxCx, minCz, maxCz));
    }

    public static void invalidateBlock(int dimensionId, BlockPos pos) {
        GENERATIONS.computeIfAbsent(dimensionId, k -> new AtomicLong(0L)).incrementAndGet();
        ConcurrentHashMap<Long, CacheEntry> dimCache = CACHE.get(dimensionId);
        if (dimCache == null || dimCache.isEmpty()) {
            return;
        }
        int cx = pos.getX() >> 4;
        int cz = pos.getZ() >> 4;
        Iterator<Map.Entry<Long, CacheEntry>> it = dimCache.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue().intersectsChunk(cx, cz)) {
                it.remove();
            }
        }
    }

    public static void clearDimension(int dimensionId) {
        GENERATIONS.remove(dimensionId);
        CACHE.remove(dimensionId);
    }

    public static void clearAll() {
        CACHE.clear();
        GENERATIONS.clear();
    }

    private static void pruneExpired(ConcurrentHashMap<Long, CacheEntry> dimCache, long nowTick) {
        Iterator<Map.Entry<Long, CacheEntry>> it = dimCache.entrySet().iterator();
        while (it.hasNext()) {
            if (nowTick >= it.next().getValue().expireTick) {
                it.remove();
            }
        }
    }
}
