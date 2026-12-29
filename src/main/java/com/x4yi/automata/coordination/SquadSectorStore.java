package com.x4yi.automata.coordination;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.util.ResourceLocation;

final class SquadSectorStore {

    private final ConcurrentHashMap<ZoneKey, ZoneState> zones = new ConcurrentHashMap<>();

    SquadSectorAllocator.SectorBounds resolveSector(
            ResourceLocation jobId,
            int fullMinX,
            int fullMaxX,
            int fullMinZ,
            int fullMaxZ,
            int botId,
            double botX,
            double botZ,
            long worldTime,
            long leaseTtlTicks,
            int minSpan) {
        int loX = Math.min(fullMinX, fullMaxX);
        int hiX = Math.max(fullMinX, fullMaxX);
        int loZ = Math.min(fullMinZ, fullMaxZ);
        int hiZ = Math.max(fullMinZ, fullMaxZ);
        if (jobId == null) {
            return new SquadSectorAllocator.SectorBounds(loX, hiX, loZ, hiZ, 0, 1);
        }
        double safeX = Double.isFinite(botX) ? botX : (loX + hiX + 1.0D) * 0.5D;
        double safeZ = Double.isFinite(botZ) ? botZ : (loZ + hiZ + 1.0D) * 0.5D;
        long safeTtl = Math.max(1L, leaseTtlTicks);
        long expiresAt = safeTtl > Long.MAX_VALUE - worldTime ? Long.MAX_VALUE : worldTime + safeTtl;
        ZoneKey key = new ZoneKey(jobId, loX, hiX, loZ, hiZ);
        final SquadSectorAllocator.SectorBounds[] result = new SquadSectorAllocator.SectorBounds[1];
        zones.compute(key, (k, existing) -> {
            ZoneState zone = existing != null ? existing : new ZoneState();
            zone.pruneExpired(worldTime);
            MemberLease self = zone.members.get(botId);
            if (self == null) {
                self = new MemberLease(botId, safeX, safeZ, -1, expiresAt);
                zone.members.put(botId, self);
            } else {
                self.lastX = safeX;
                self.lastZ = safeZ;
                self.expiresAtTick = expiresAt;
            }

            long spanX = (long) hiX - (long) loX + 1L;
            long spanZ = (long) hiZ - (long) loZ + 1L;
            int activeCount = zone.members.size();
            int effectiveCount = SquadSectorAllocator.computeEffectiveSectorCount(spanX, spanZ, activeCount, minSpan);
            if (effectiveCount <= 1) {
                self.assignedSlot = 0;
                result[0] = new SquadSectorAllocator.SectorBounds(loX, hiX, loZ, hiZ, 0, 1);
                return zone;
            }

            int[] slotLoads = new int[effectiveCount];
            boolean collidedWithLowerId = false;
            for (MemberLease other : zone.members.values()) {
                if (other.botId == botId) {
                    continue;
                }
                int s = other.assignedSlot;
                if (s >= 0 && s < effectiveCount) {
                    slotLoads[s]++;
                    if (s == self.assignedSlot && other.botId < botId) {
                        collidedWithLowerId = true;
                    }
                }
            }

            int minLoad = Integer.MAX_VALUE;
            for (int s = 0; s < effectiveCount; s++) {
                if (slotLoads[s] < minLoad) {
                    minLoad = slotLoads[s];
                }
            }

            boolean keepCurrent = self.assignedSlot >= 0
                    && self.assignedSlot < effectiveCount
                    && (slotLoads[self.assignedSlot] <= minLoad || !collidedWithLowerId);
            int chosenSlot;
            if (keepCurrent) {
                chosenSlot = self.assignedSlot;
            } else {
                chosenSlot = pickNearestLeastLoadedSlot(
                        loX, hiX, loZ, hiZ, effectiveCount, minSpan, slotLoads, minLoad, safeX, safeZ);
                self.assignedSlot = chosenSlot;
            }
            result[0] = SquadSectorAllocator.allocate(loX, hiX, loZ, hiZ, chosenSlot, effectiveCount, minSpan);
            return zone;
        });
        return result[0];
    }

    private static int pickNearestLeastLoadedSlot(
            int loX,
            int hiX,
            int loZ,
            int hiZ,
            int effectiveCount,
            int minSpan,
            int[] slotLoads,
            int minLoad,
            double botX,
            double botZ) {
        int bestSlot = 0;
        double bestDistSq = Double.MAX_VALUE;
        for (int s = 0; s < effectiveCount; s++) {
            if (slotLoads[s] != minLoad) {
                continue;
            }
            SquadSectorAllocator.SectorBounds candidate = SquadSectorAllocator.allocate(
                    loX, hiX, loZ, hiZ, s, effectiveCount, minSpan);
            double distSq = candidate.distanceSqToSector(botX, botZ);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                bestSlot = s;
            }
        }
        return bestSlot;
    }

    void pruneExpired(long worldTime) {
        if (zones.isEmpty()) {
            return;
        }
        for (ZoneKey key : zones.keySet()) {
            zones.computeIfPresent(key, (k, zone) -> {
                zone.pruneExpired(worldTime);
                return zone.members.isEmpty() ? null : zone;
            });
        }
    }

    void purgeBot(int botEntityId) {
        if (zones.isEmpty()) {
            return;
        }
        for (ZoneKey key : zones.keySet()) {
            zones.computeIfPresent(key, (k, zone) -> {
                zone.members.remove(botEntityId);
                return zone.members.isEmpty() ? null : zone;
            });
        }
    }

    private record ZoneKey(ResourceLocation jobId, int minX, int maxX, int minZ, int maxZ) {}

    private static final class ZoneState {
        final Map<Integer, MemberLease> members = new HashMap<>();

        void pruneExpired(long worldTime) {
            Iterator<MemberLease> it = members.values().iterator();
            while (it.hasNext()) {
                if (it.next().expiresAtTick <= worldTime) {
                    it.remove();
                }
            }
        }
    }

    private static final class MemberLease {
        final int botId;
        double lastX;
        double lastZ;
        int assignedSlot;
        long expiresAtTick;

        MemberLease(int botId, double lastX, double lastZ, int assignedSlot, long expiresAtTick) {
            this.botId = botId;
            this.lastX = lastX;
            this.lastZ = lastZ;
            this.assignedSlot = assignedSlot;
            this.expiresAtTick = expiresAtTick;
        }
    }
}
