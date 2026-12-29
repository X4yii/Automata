package com.x4yi.automata.navigation;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import net.minecraft.util.math.BlockPos;

final class DimensionSectionCache {

    private static final int TRIM_INTERVAL = 256;
    private static final int SMALL_CACHE_LIMIT = 16;

    private final int maxEntries;
    private final Long2ObjectOpenHashMap<CacheEntry> entries;
    private final ReentrantReadWriteLock rwLock = new ReentrantReadWriteLock();
    private final AtomicLong accessSeq = new AtomicLong(0L);
    private int removalsSinceTrim;

    DimensionSectionCache(int maxEntries) {
        this.maxEntries = maxEntries;
        this.entries = new Long2ObjectOpenHashMap<>(256, 0.75F);
    }

    boolean containsKey(long key) {
        rwLock.readLock().lock();
        try {
            return entries.containsKey(key);
        } finally {
            rwLock.readLock().unlock();
        }
    }

    boolean needsRefresh(long key, long nowTick) {
        return needsRefresh(key, nowTick, WorldCacheManager.SECTION_REFRESH_INTERVAL_TICKS);
    }

    boolean needsRefresh(long key, long nowTick, long refreshIntervalTicks) {
        rwLock.readLock().lock();
        try {
            CacheEntry entry = entries.get(key);
            if (entry != null) {
                entry.lastAccessSeq = accessSeq.incrementAndGet();
            }
            return WorldCacheManager.shouldRefreshSection(
                    entry != null, entry == null ? -1L : entry.lastRefreshTick, nowTick, refreshIntervalTicks);
        } finally {
            rwLock.readLock().unlock();
        }
    }

    void put(long key, byte[] cells, long nowTick) {
        rwLock.writeLock().lock();
        try {
            entries.put(key, new CacheEntry(cells, nowTick, accessSeq.incrementAndGet()));
            evictIfOverCapacity();
        } finally {
            rwLock.writeLock().unlock();
        }
    }

    void putCellsOnly(long key, byte[] cells) {
        rwLock.writeLock().lock();
        try {
            CacheEntry existing = entries.get(key);
            long tick = existing != null ? existing.lastRefreshTick : 0L;
            entries.put(key, new CacheEntry(cells, tick, accessSeq.incrementAndGet()));
            evictIfOverCapacity();
        } finally {
            rwLock.writeLock().unlock();
        }
    }

    void updateCell(long key, int cellIdx, byte nextCell) {
        rwLock.writeLock().lock();
        try {
            CacheEntry entry = entries.get(key);
            if (entry == null || cellIdx < 0 || cellIdx >= entry.cells.length || entry.cells[cellIdx] == nextCell) {
                return;
            }
            if (!WorldSectionClassifier.isSharedUniform(entry.cells) && !entry.sharedWithSnapshot) {
                entry.cells[cellIdx] = nextCell;
                entry.lastAccessSeq = accessSeq.incrementAndGet();
                return;
            }
            byte[] copy = Arrays.copyOf(entry.cells, entry.cells.length);
            copy[cellIdx] = nextCell;
            entries.put(key, new CacheEntry(
                    WorldSectionClassifier.deduplicateUniformSection(copy),
                    entry.lastRefreshTick,
                    accessSeq.incrementAndGet()));
        } finally {
            rwLock.writeLock().unlock();
        }
    }

    @Nullable
    byte[] getCells(long key) {
        rwLock.readLock().lock();
        try {
            CacheEntry entry = entries.get(key);
            if (entry == null) {
                return null;
            }
            entry.lastAccessSeq = accessSeq.incrementAndGet();
            entry.sharedWithSnapshot = true;
            return entry.cells;
        } finally {
            rwLock.readLock().unlock();
        }
    }

    void remove(long key) {
        rwLock.writeLock().lock();
        try {
            if (entries.remove(key) != null && ++removalsSinceTrim >= TRIM_INTERVAL) {
                removalsSinceTrim = 0;
                entries.trim();
            }
        } finally {
            rwLock.writeLock().unlock();
        }
    }

    int size() {
        rwLock.readLock().lock();
        try {
            return entries.size();
        } finally {
            rwLock.readLock().unlock();
        }
    }

    Long2ObjectOpenHashMap<byte[]> snapshotCopy() {
        rwLock.readLock().lock();
        try {
            Long2ObjectOpenHashMap<byte[]> copy = new Long2ObjectOpenHashMap<>(Math.max(16, entries.size()));
            for (Long2ObjectMap.Entry<CacheEntry> entry : entries.long2ObjectEntrySet()) {
                CacheEntry val = entry.getValue();
                val.sharedWithSnapshot = true;
                copy.put(entry.getLongKey(), val.cells);
            }
            return copy;
        } finally {
            rwLock.readLock().unlock();
        }
    }

    CacheSnapshotViews.FlatCorridorSnapshotView copyFlatCorridor(
            int minCx, int maxCx, int minCz, int maxCz, int minSy, int maxSy, int worldHeight) {
        int spanSy = Math.max(1, maxSy - minSy + 1);
        int spanX = maxCx - minCx + 1;
        int spanZ = maxCz - minCz + 1;
        byte[][] flat = new byte[spanX * spanZ * spanSy][];
        rwLock.readLock().lock();
        try {
            long seq = accessSeq.incrementAndGet();
            for (int cx = minCx; cx <= maxCx; cx++) {
                int xBase = (cx - minCx) * spanZ;
                for (int cz = minCz; cz <= maxCz; cz++) {
                    int zBase = (xBase + (cz - minCz)) * spanSy;
                    for (int sy = minSy; sy <= maxSy; sy++) {
                        CacheEntry entry = entries.get(PackedPos.packSection(cx, sy, cz));
                        if (entry != null) {
                            entry.lastAccessSeq = seq;
                            entry.sharedWithSnapshot = true;
                            flat[zBase + (sy - minSy)] = entry.cells;
                        }
                    }
                }
            }
        } finally {
            rwLock.readLock().unlock();
        }
        return new CacheSnapshotViews.FlatCorridorSnapshotView(flat, minCx, minCz, minSy, spanX, spanZ, spanSy, worldHeight);
    }

    Long2ObjectOpenHashMap<byte[]> copyCorridor(int minCx, int maxCx, int minCz, int maxCz, int worldHeight) {
        int maxSy = Math.max(WorldSectionClassifier.SECTIONS_PER_CHUNK, (worldHeight + 15) >> 4);
        int expected = Math.max(16, (maxCx - minCx + 1) * (maxCz - minCz + 1) * maxSy);
        Long2ObjectOpenHashMap<byte[]> copy = new Long2ObjectOpenHashMap<>(expected);
        rwLock.readLock().lock();
        try {
            long seq = accessSeq.incrementAndGet();
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    for (int sy = 0; sy < maxSy; sy++) {
                        long key = PackedPos.packSection(cx, sy, cz);
                        CacheEntry entry = entries.get(key);
                        if (entry != null) {
                            entry.lastAccessSeq = seq;
                            entry.sharedWithSnapshot = true;
                            copy.put(key, entry.cells);
                        }
                    }
                }
            }
        } finally {
            rwLock.readLock().unlock();
        }
        return copy;
    }

    Long2ObjectOpenHashMap<byte[]> copyLineCorridor(BlockPos start, BlockPos goal, int radiusChunks, int worldHeight) {
        int totalSy = Math.max(WorldSectionClassifier.SECTIONS_PER_CHUNK, (worldHeight + 15) >> 4);
        int minSy = Math.max(0, (Math.min(start.getY(), goal.getY()) - 32) >> 4);
        int maxSy = Math.min(totalSy - 1, (Math.max(start.getY(), goal.getY()) + 48) >> 4);
        Long2ObjectOpenHashMap<byte[]> copy = new Long2ObjectOpenHashMap<>(256);
        int startCx = start.getX() >> 4;
        int startCz = start.getZ() >> 4;
        int goalCx = goal.getX() >> 4;
        int goalCz = goal.getZ() >> 4;
        int steps = Math.max(1, Math.max(Math.abs(goalCx - startCx), Math.abs(goalCz - startCz)));
        rwLock.readLock().lock();
        try {
            long seq = accessSeq.incrementAndGet();
            for (int s = 0; s <= steps; s++) {
                double t = (double) s / (double) steps;
                copyAroundLocked(copy, (int) Math.round(startCx + (goalCx - startCx) * t),
                        (int) Math.round(startCz + (goalCz - startCz) * t), radiusChunks, minSy, maxSy, seq);
            }
        } finally {
            rwLock.readLock().unlock();
        }
        return copy;
    }

    Long2ObjectOpenHashMap<byte[]> copyRegion(BlockPos start, BlockPos goal, int radiusChunks, int worldHeight) {
        int totalSy = Math.max(WorldSectionClassifier.SECTIONS_PER_CHUNK, (worldHeight + 15) >> 4);
        int minSy = Math.max(0, (Math.min(start.getY(), goal.getY()) - 32) >> 4);
        int maxSy = Math.min(totalSy - 1, (Math.max(start.getY(), goal.getY()) + 48) >> 4);
        Long2ObjectOpenHashMap<byte[]> copy = new Long2ObjectOpenHashMap<>(256);
        rwLock.readLock().lock();
        try {
            long seq = accessSeq.incrementAndGet();
            copyAroundLocked(copy, start.getX() >> 4, start.getZ() >> 4, radiusChunks, minSy, maxSy, seq);
            copyAroundLocked(copy, goal.getX() >> 4, goal.getZ() >> 4, radiusChunks, minSy, maxSy, seq);
        } finally {
            rwLock.readLock().unlock();
        }
        return copy;
    }

    private void copyAroundLocked(
            Long2ObjectOpenHashMap<byte[]> dst, int centerCx, int centerCz, int radius, int minSy, int maxSy, long seq) {
        for (int cx = centerCx - radius; cx <= centerCx + radius; cx++) {
            for (int cz = centerCz - radius; cz <= centerCz + radius; cz++) {
                for (int sy = minSy; sy <= maxSy; sy++) {
                    long key = PackedPos.packSection(cx, sy, cz);
                    CacheEntry entry = entries.get(key);
                    if (entry != null) {
                        entry.lastAccessSeq = seq;
                        entry.sharedWithSnapshot = true;
                        dst.put(key, entry.cells);
                    }
                }
            }
        }
    }

    private void evictIfOverCapacity() {
        if (entries.size() <= maxEntries) {
            return;
        }
        if (maxEntries > SMALL_CACHE_LIMIT) {
            long minSeq = Long.MAX_VALUE;
            long maxSeq = Long.MIN_VALUE;
            for (Long2ObjectMap.Entry<CacheEntry> e : entries.long2ObjectEntrySet()) {
                long seq = e.getValue().lastAccessSeq;
                if (seq < minSeq) minSeq = seq;
                if (seq > maxSeq) maxSeq = seq;
            }
            long cutoff = minSeq + Math.max(1L, (maxSeq - minSeq) / 10L);
            int targetSize = maxEntries - Math.max(1, maxEntries / 10);
            for (ObjectIterator<Long2ObjectMap.Entry<CacheEntry>> it = entries.long2ObjectEntrySet().fastIterator();
                    it.hasNext() && entries.size() > targetSize;) {
                if (it.next().getValue().lastAccessSeq <= cutoff) {
                    it.remove();
                }
            }
        }
        while (entries.size() > maxEntries) {
            long oldestKey = Long.MIN_VALUE;
            long oldestSeq = Long.MAX_VALUE;
            for (Long2ObjectMap.Entry<CacheEntry> e : entries.long2ObjectEntrySet()) {
                long seq = e.getValue().lastAccessSeq;
                if (seq < oldestSeq) {
                    oldestSeq = seq;
                    oldestKey = e.getLongKey();
                }
            }
            if (oldestKey == Long.MIN_VALUE) break;
            entries.remove(oldestKey);
        }
    }

    private static final class CacheEntry {
        final byte[] cells;
        final long lastRefreshTick;
        volatile long lastAccessSeq;
        volatile boolean sharedWithSnapshot;

        CacheEntry(byte[] cells, long lastRefreshTick, long accessSeq) {
            this.cells = cells;
            this.lastRefreshTick = lastRefreshTick;
            this.lastAccessSeq = accessSeq;
        }
    }
}
