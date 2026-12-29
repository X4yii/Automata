package com.x4yi.automata.navigation;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.ExplosionEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.ai.BudgetedTickScheduler;
import com.x4yi.automata.coordination.ParkourSlotCoordinator;

@Mod.EventBusSubscriber(modid = AutomataMod.MOD_ID)
public final class WorldCacheManager {

    private static final int MAX_SECTIONS_PER_DIMENSION = 8192;
    private static final int MAX_SECTIONS_CACHED_PER_CALL = 16;
    private static final int MAX_SECTIONS_PER_SERVER_TICK = 48;
    private static final int MAX_CORRIDOR_CHUNK_AREA = 121;
    static final long SECTION_REFRESH_INTERVAL_TICKS = 600L;

    private static long lastBudgetTick = Long.MIN_VALUE;
    private static int remainingTickSectionBudget = MAX_SECTIONS_PER_SERVER_TICK;

    private static final Map<Integer, DimensionSectionCache> DIMENSION_CACHES = new ConcurrentHashMap<>();

    private WorldCacheManager() {}

    static byte[] deduplicateUniformSection(byte[] cells) {
        return WorldSectionClassifier.deduplicateUniformSection(cells);
    }

    static byte classifyCollisionBox(@Nullable AxisAlignedBB box) {
        return WorldSectionClassifier.classifyCollisionBox(box);
    }

    public static INavigationWorldView createSnapshotView(int dimensionId) {
        return createSnapshotView(dimensionId, 256);
    }

    public static INavigationWorldView createSnapshotView(World world) {
        return createSnapshotView(world.provider.getDimension(), Math.max(256, world.getHeight()));
    }

    static INavigationWorldView createSnapshotView(int dimensionId, int worldHeight) {
        DimensionSectionCache cache = DIMENSION_CACHES.get(dimensionId);
        Long2ObjectOpenHashMap<byte[]> snapshot = cache == null ? null : cache.snapshotCopy();
        return new CacheSnapshotViews.SnapshotView(snapshot, worldHeight);
    }

    public static INavigationWorldView createCorridorSnapshotView(
            World world, BlockPos start, BlockPos goal, int paddingChunks) {
        int dim = world.provider.getDimension();
        int worldHeight = Math.max(256, world.getHeight());
        DimensionSectionCache cache = DIMENSION_CACHES.get(dim);
        if (cache == null) {
            return new CacheSnapshotViews.SnapshotView(null, worldHeight);
        }
        int minCx = (Math.min(start.getX(), goal.getX()) >> 4) - paddingChunks;
        int maxCx = (Math.max(start.getX(), goal.getX()) >> 4) + paddingChunks;
        int minCz = (Math.min(start.getZ(), goal.getZ()) >> 4) - paddingChunks;
        int maxCz = (Math.max(start.getZ(), goal.getZ()) >> 4) + paddingChunks;
        if ((maxCx - minCx + 1) * (maxCz - minCz + 1) > MAX_CORRIDOR_CHUNK_AREA) {
            return new CacheSnapshotViews.SnapshotView(
                    cache.copyLineCorridor(start, goal, Math.min(2, Math.max(1, paddingChunks)), worldHeight), worldHeight);
        }
        int totalSy = Math.max(WorldSectionClassifier.SECTIONS_PER_CHUNK, (worldHeight + 15) >> 4);
        int minSy = Math.max(0, (Math.min(start.getY(), goal.getY()) - 32) >> 4);
        int maxSy = Math.min(totalSy - 1, (Math.max(start.getY(), goal.getY()) + 48) >> 4);
        return cache.copyFlatCorridor(minCx, maxCx, minCz, maxCz, minSy, maxSy, worldHeight);
    }

    public static void clearAll() {
        DIMENSION_CACHES.clear();
    }

    public static void invalidateAround(World world, BlockPos pos) {
        if (world == null || world.isRemote || world.provider == null || pos == null) {
            return;
        }
        DimensionSectionCache cache = DIMENSION_CACHES.get(world.provider.getDimension());
        if (cache == null) {
            return;
        }
        int cx = pos.getX() >> 4;
        int cz = pos.getZ() >> 4;
        int sy = Math.max(0, Math.min(WorldSectionClassifier.SECTIONS_PER_CHUNK - 1, pos.getY() >> 4));
        cache.remove(PackedPos.packSection(cx, sy, cz));
        if (sy > 0) cache.remove(PackedPos.packSection(cx, sy - 1, cz));
        if (sy + 1 < WorldSectionClassifier.SECTIONS_PER_CHUNK) cache.remove(PackedPos.packSection(cx, sy + 1, cz));
    }

    public static void ensureRegionCached(World world, BlockPos center, int chunkRadius) {
        if (world.isRemote) {
            return;
        }
        int dim = world.provider.getDimension();
        DimensionSectionCache cache = DIMENSION_CACHES.computeIfAbsent(dim, k -> new DimensionSectionCache(MAX_SECTIONS_PER_DIMENSION));
        long nowTick = world.getTotalWorldTime();
        int centerChunkX = center.getX() >> 4;
        int centerChunkZ = center.getZ() >> 4;
        int budget = MAX_SECTIONS_CACHED_PER_CALL;
        for (int dx = -chunkRadius; dx <= chunkRadius && budget > 0; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius && budget > 0; dz++) {
                budget -= cacheChunkIfLoaded(world, cache, centerChunkX + dx, centerChunkZ + dz, nowTick, budget);
            }
        }
    }

    public static boolean ensureCorridorCached(World world, BlockPos start, BlockPos goal, int paddingChunks) {
        if (world.isRemote) {
            return true;
        }
        int dim = world.provider.getDimension();
        DimensionSectionCache cache = DIMENSION_CACHES.computeIfAbsent(dim, k -> new DimensionSectionCache(MAX_SECTIONS_PER_DIMENSION));
        long nowTick = world.getTotalWorldTime();
        int minCx = (Math.min(start.getX(), goal.getX()) >> 4) - paddingChunks;
        int maxCx = (Math.max(start.getX(), goal.getX()) >> 4) + paddingChunks;
        int minCz = (Math.min(start.getZ(), goal.getZ()) >> 4) - paddingChunks;
        int maxCz = (Math.max(start.getZ(), goal.getZ()) >> 4) + paddingChunks;
        int totalSy = Math.max(WorldSectionClassifier.SECTIONS_PER_CHUNK, (world.getHeight() + 15) >> 4);
        int minSy = Math.max(0, (Math.min(start.getY(), goal.getY()) - 16) >> 4);
        int maxSy = Math.min(totalSy - 1, (Math.max(start.getY(), goal.getY()) + 24) >> 4);
        int budget = Math.min(MAX_SECTIONS_CACHED_PER_CALL, getRemainingTickBudget(nowTick));
        if (budget <= 0) {
            cacheChunkIfLoaded(world, cache, start.getX() >> 4, start.getZ() >> 4, minSy, maxSy, nowTick, 2);
            return true;
        }
        budget -= cacheChunkIfLoaded(world, cache, start.getX() >> 4, start.getZ() >> 4, minSy, maxSy, nowTick, budget);
        if ((maxCx - minCx + 1) * (maxCz - minCz + 1) > MAX_CORRIDOR_CHUNK_AREA) {
            int startCx = start.getX() >> 4;
            int startCz = start.getZ() >> 4;
            int goalCx = goal.getX() >> 4;
            int goalCz = goal.getZ() >> 4;
            int steps = Math.max(1, Math.max(Math.abs(goalCx - startCx), Math.abs(goalCz - startCz)));
            int rad = Math.min(2, Math.max(1, paddingChunks));
            for (int s = 0; s <= steps && budget > 0; s++) {
                double t = (double) s / (double) steps;
                int ccx = (int) Math.round(startCx + (goalCx - startCx) * t);
                int ccz = (int) Math.round(startCz + (goalCz - startCz) * t);
                for (int dx = -rad; dx <= rad && budget > 0; dx++) {
                    for (int dz = -rad; dz <= rad && budget > 0; dz++) {
                        budget -= cacheChunkIfLoaded(world, cache, ccx + dx, ccz + dz, minSy, maxSy, nowTick, budget);
                    }
                }
            }
            return true;
        }
        for (int cx = minCx; cx <= maxCx && budget > 0; cx++) {
            for (int cz = minCz; cz <= maxCz && budget > 0; cz++) {
                budget -= cacheChunkIfLoaded(world, cache, cx, cz, minSy, maxSy, nowTick, budget);
            }
        }
        return true;
    }

    private static int getRemainingTickBudget(long nowTick) {
        if (nowTick != lastBudgetTick) {
            lastBudgetTick = nowTick;
            remainingTickSectionBudget = MAX_SECTIONS_PER_SERVER_TICK;
        }
        return remainingTickSectionBudget;
    }

    private static int cacheChunkIfLoaded(World world, DimensionSectionCache cache, int cx, int cz, long nowTick, int budget) {
        int totalSy = Math.max(WorldSectionClassifier.SECTIONS_PER_CHUNK, (world.getHeight() + 15) >> 4);
        return cacheChunkIfLoaded(world, cache, cx, cz, 0, totalSy - 1, nowTick, budget);
    }

    private static int cacheChunkIfLoaded(
            World world, DimensionSectionCache cache, int cx, int cz, int minSy, int maxSy, long nowTick, int budget) {
        if (budget <= 0 || !world.isBlockLoaded(new BlockPos((cx << 4) + 8, 64, (cz << 4) + 8))) {
            return 0;
        }
        Chunk chunk = world.getChunk(cx, cz);
        int sectionLimit = Math.min(maxSy, chunk.getBlockStorageArray().length - 1);
        long refreshInterval = BudgetedTickScheduler.scaleInterval(
                (int) SECTION_REFRESH_INTERVAL_TICKS,
                BudgetedTickScheduler.getServerMspt(world.getMinecraftServer()));
        int cached = 0;
        for (int sy = Math.max(0, minSy); sy <= sectionLimit && cached < budget; sy++) {
            long key = PackedPos.packSection(cx, sy, cz);
            if (cache.needsRefresh(key, nowTick, refreshInterval)) {
                byte[] section = WorldSectionClassifier.snapshotSection(world, chunk, sy);
                cache.put(key, section, nowTick);
                if (section != WorldSectionClassifier.EMPTY_SECTION) {
                    cached++;
                    if (remainingTickSectionBudget > 0) {
                        remainingTickSectionBudget--;
                    }
                }
            }
        }
        return cached;
    }

    static boolean shouldRefreshSection(boolean hasSection, long lastRefreshTick, long nowTick) {
        return shouldRefreshSection(hasSection, lastRefreshTick, nowTick, SECTION_REFRESH_INTERVAL_TICKS);
    }

    static boolean shouldRefreshSection(boolean hasSection, long lastRefreshTick, long nowTick, long refreshIntervalTicks) {
        return !hasSection || lastRefreshTick < 0L || nowTick < lastRefreshTick
                || nowTick - lastRefreshTick >= Math.max(1L, refreshIntervalTicks);
    }

    public static void invalidateBlock(World world, BlockPos pos) {
        invalidateBlock(world, pos, true);
    }

    public static void invalidateBlock(World world, BlockPos pos, boolean invalidateViability) {
        if (world.isRemote || pos.getY() < 0 || pos.getY() >= world.getHeight()) {
            return;
        }
        int dim = world.provider.getDimension();
        DimensionSectionCache cache = DIMENSION_CACHES.get(dim);
        if (cache == null) {
            return;
        }
        long key = PackedPos.packSection(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
        if (cache.containsKey(key) && world.isBlockLoaded(pos)) {
            byte nextCell = WorldSectionClassifier.classifyBlock(world, pos, world.getBlockState(pos));
            cache.updateCell(key, WorldSectionClassifier.index(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15), nextCell);
        }
        if (invalidateViability) {
            RouteViabilityService.invalidateBlock(dim, pos);
        }
    }

    @SubscribeEvent public static void onBlockBreak(BlockEvent.BreakEvent event) { invalidateBlock(event.getWorld(), event.getPos()); }
    @SubscribeEvent public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) { invalidateBlock(event.getWorld(), event.getPos()); }

    @SubscribeEvent
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        World world = event.getWorld();
        if (world.isRemote) return;
        int dim = world.provider.getDimension();
        DimensionSectionCache cache = DIMENSION_CACHES.get(dim);
        List<BlockPos> affected = event.getAffectedBlocks();
        if (cache == null || affected.isEmpty()) return;
        long lastSectionKey = Long.MIN_VALUE;
        for (int i = 0, n = affected.size(); i < n; i++) {
            BlockPos pos = affected.get(i);
            if (pos.getY() < 0 || pos.getY() >= world.getHeight()) continue;
            long sectionKey = PackedPos.packSection(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
            if (sectionKey != lastSectionKey) {
                cache.remove(sectionKey);
                lastSectionKey = sectionKey;
            }
            RouteViabilityService.invalidateBlock(dim, pos);
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        World world = event.getWorld();
        if (world == null || world.isRemote || world.provider == null) return;
        DimensionSectionCache cache = DIMENSION_CACHES.get(world.provider.getDimension());
        if (cache == null) return;
        Chunk chunk = event.getChunk();
        int sectionCount = Math.max(WorldSectionClassifier.SECTIONS_PER_CHUNK, chunk.getBlockStorageArray().length);
        for (int sy = 0; sy < sectionCount; sy++) {
            cache.remove(PackedPos.packSection(chunk.x, sy, chunk.z));
        }
    }

    @SubscribeEvent
    public static void onWorldUnload(WorldEvent.Unload event) {
        World world = event.getWorld();
        if (world != null && !world.isRemote && world.provider != null) {
            int dim = world.provider.getDimension();
            DIMENSION_CACHES.remove(dim);
            RouteViabilityService.clearDimension(dim);
            ParkourSlotCoordinator.clearDimension(dim);
        }
    }
}
