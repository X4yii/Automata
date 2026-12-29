package com.x4yi.automata.coordination;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import net.minecraft.util.math.BlockPos;

import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathResult;

public final class RouteProtectionRegistry {

    private static final int MAX_CELLS_PER_BOT = 32;
    private static final long DEFAULT_TTL_TICKS = 40L;

    private static final class RouteEntry {
        final int botEntityId;
        final long[] cells;
        final int count;
        final long expiresAtTick;

        RouteEntry(int botEntityId, long[] cells, int count, long expiresAtTick) {
            this.botEntityId = botEntityId;
            this.cells = cells;
            this.count = count;
            this.expiresAtTick = expiresAtTick;
        }
    }

    private final Int2ObjectOpenHashMap<RouteEntry> activeRoutes = new Int2ObjectOpenHashMap<>();

    public synchronized void updateBotRoute(
            int botEntityId,
            PathResult path,
            int currentStepIndex,
            long worldTime) {
        if (path == null || path.isEmpty() || currentStepIndex >= path.length()) {
            activeRoutes.remove(botEntityId);
            return;
        }
        int remaining = Math.min(MAX_CELLS_PER_BOT, path.length() - Math.max(0, currentStepIndex));
        if (remaining <= 0) {
            activeRoutes.remove(botEntityId);
            return;
        }
        long[] cells = new long[remaining];
        int start = Math.max(0, currentStepIndex);
        for (int i = 0; i < remaining; i++) {
            cells[i] = path.getStep(start + i);
        }
        activeRoutes.put(botEntityId, new RouteEntry(botEntityId, cells, remaining, worldTime + DEFAULT_TTL_TICKS));
    }

    public synchronized void updateTrail(
            int botEntityId,
            long[] placedCells,
            int count,
            long worldTime,
            long ttlTicks) {
        if (placedCells == null || count <= 0) {
            activeRoutes.remove(botEntityId);
            return;
        }
        int copyLen = Math.min(MAX_CELLS_PER_BOT, count);
        long[] copy = new long[copyLen];
        System.arraycopy(placedCells, Math.max(0, count - copyLen), copy, 0, copyLen);
        activeRoutes.put(botEntityId, new RouteEntry(botEntityId, copy, copyLen, worldTime + Math.max(1L, ttlTicks)));
    }

    public synchronized void clearBot(int botEntityId) {
        activeRoutes.remove(botEntityId);
    }

    public synchronized void pruneExpired(long worldTime) {
        if (activeRoutes.isEmpty()) {
            return;
        }
        for (ObjectIterator<Int2ObjectMap.Entry<RouteEntry>> it = activeRoutes.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().expiresAtTick <= worldTime) {
                it.remove();
            }
        }
    }

    public synchronized boolean isProtectedForOther(
            int actingBotId,
            BlockPos targetPos,
            int padding,
            long worldTime) {
        if (targetPos == null || activeRoutes.isEmpty()) {
            return false;
        }
        int tx = targetPos.getX();
        int ty = targetPos.getY();
        int tz = targetPos.getZ();
        int pad = Math.max(0, padding);
        for (ObjectIterator<Int2ObjectMap.Entry<RouteEntry>> it = activeRoutes.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            RouteEntry entry = it.next().getValue();
            if (entry.expiresAtTick <= worldTime) {
                it.remove();
                continue;
            }
            if (entry.botEntityId == actingBotId) {
                continue;
            }
            for (int i = 0; i < entry.count; i++) {
                long cell = entry.cells[i];
                int cx = PackedPos.unpackX(cell);
                int cy = PackedPos.unpackY(cell);
                int cz = PackedPos.unpackZ(cell);
                if (Math.abs(tx - cx) <= pad
                        && Math.abs(tz - cz) <= pad
                        && (ty == cy - 1 || ty == cy || ty == cy + 1)) {
                    return true;
                }
            }
        }
        return false;
    }
}
