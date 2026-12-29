package com.x4yi.automata.coordination;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import net.minecraft.util.math.BlockPos;

final class SquadAlertStore {

    private static final double MAX_DOWNED_SEARCH_DIST_SQ = 4096.0D;
    private static final long DOWNED_STALE_TICKS = 60L;

    private final Int2ObjectOpenHashMap<DownedAlert> downedAllies = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<SquadBlackboard.HazardZoneAlert> activeHazardZones = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<VengeanceClaim> vengeanceSlamClaims = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<PriorityAlert> priorityTargets = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<CachedThreatEntry> threatProfileCache = new Int2ObjectOpenHashMap<>();

    synchronized void reportDowned(int entityId, BlockPos pos, long worldTime) {
        downedAllies.put(entityId, new DownedAlert(pos.toImmutable(), worldTime));
    }

    synchronized void clearDowned(int entityId) {
        downedAllies.remove(entityId);
    }

    @Nullable
    synchronized Map.Entry<Integer, BlockPos> findNearestDowned(
            int selfEntityId, BlockPos selfPos, long worldTime, SquadExchangeStore exchanges) {
        int bestId = -1;
        BlockPos bestPos = null;
        double bestDistSq = MAX_DOWNED_SEARCH_DIST_SQ;

        for (Int2ObjectMap.Entry<DownedAlert> entry : downedAllies.int2ObjectEntrySet()) {
            int candidateId = entry.getIntKey();
            if (candidateId == selfEntityId) {
                continue;
            }
            if (worldTime >= 0L && worldTime - entry.getValue().reportedTick > DOWNED_STALE_TICKS) {
                continue;
            }
            if (worldTime >= 0L && exchanges.isDownedBeingRevivedByOther(selfEntityId, candidateId, worldTime)) {
                continue;
            }
            BlockPos pos = entry.getValue().pos;
            double distSq = selfPos.distanceSq(pos);
            if (distSq <= bestDistSq) {
                bestDistSq = distSq;
                bestId = candidateId;
                bestPos = pos;
            }
        }
        return bestPos == null ? null : Map.entry(bestId, bestPos);
    }

    synchronized void reportHazardZone(
            int hazardEntityId,
            double posX,
            double posY,
            double posZ,
            double dirX,
            double dirZ,
            double radius,
            long worldTime,
            long ttlTicks) {
        activeHazardZones.put(
                hazardEntityId,
                new SquadBlackboard.HazardZoneAlert(hazardEntityId, posX, posY, posZ, dirX, dirZ, radius, worldTime + Math.max(1L, ttlTicks)));
    }

    synchronized List<SquadBlackboard.HazardZoneAlert> getActiveHazardZones(long worldTime) {
        if (activeHazardZones.isEmpty()) {
            return Collections.emptyList();
        }
        List<SquadBlackboard.HazardZoneAlert> out = new ArrayList<>(activeHazardZones.size());
        for (ObjectIterator<Int2ObjectMap.Entry<SquadBlackboard.HazardZoneAlert>> it = activeHazardZones.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            SquadBlackboard.HazardZoneAlert alert = it.next().getValue();
            if (alert.expiresAtTick() <= worldTime) {
                it.remove();
                continue;
            }
            out.add(alert);
        }
        return out;
    }

    synchronized boolean tryClaimVengeanceSlam(int botId, int targetId, boolean allowMultiSlam, long worldTime, long ttlTicks) {
        if (allowMultiSlam) {
            return true;
        }
        long expiresAt = worldTime + Math.max(1L, ttlTicks);
        VengeanceClaim existing = vengeanceSlamClaims.get(targetId);
        if (existing == null || existing.expiresAtTick <= worldTime || existing.botEntityId == botId) {
            vengeanceSlamClaims.put(targetId, new VengeanceClaim(botId, expiresAt));
            return true;
        }
        return existing.botEntityId == botId;
    }

    synchronized boolean isVengeanceSlamClaimedByOther(int botId, int targetId, long worldTime) {
        VengeanceClaim existing = vengeanceSlamClaims.get(targetId);
        if (existing == null) {
            return false;
        }
        if (existing.expiresAtTick <= worldTime) {
            vengeanceSlamClaims.remove(targetId);
            return false;
        }
        return existing.botEntityId != botId;
    }

    synchronized void releaseVengeanceSlam(int botId, int targetId) {
        VengeanceClaim existing = vengeanceSlamClaims.get(targetId);
        if (existing != null && existing.botEntityId == botId) {
            vengeanceSlamClaims.remove(targetId);
        }
    }

    synchronized void reportPriorityTarget(int reporterBotId, int targetId, double weightMultiplier, long worldTime, long ttlTicks) {
        double clampedWeight = Math.max(0.10D, Math.min(1.0D, weightMultiplier));
        long expiresAt = worldTime + Math.max(1L, ttlTicks);
        PriorityAlert existing = priorityTargets.get(targetId);
        if (existing == null || existing.expiresAtTick <= worldTime || clampedWeight <= existing.weightMultiplier) {
            priorityTargets.put(targetId, new PriorityAlert(reporterBotId, clampedWeight, expiresAt));
        }
    }

    synchronized double getPriorityMultiplier(int targetId, long worldTime) {
        PriorityAlert existing = priorityTargets.get(targetId);
        if (existing == null) {
            return 1.0D;
        }
        if (existing.expiresAtTick <= worldTime) {
            priorityTargets.remove(targetId);
            return 1.0D;
        }
        return existing.weightMultiplier;
    }

    @SuppressWarnings("unchecked")
    synchronized <T> T getOrComputeThreatProfile(int targetId, long worldTime, long ttlTicks, Supplier<T> computer) {
        CachedThreatEntry existing = threatProfileCache.get(targetId);
        if (existing != null && existing.expiresAtTick > worldTime) {
            return (T) existing.profile;
        }
        T computed = computer.get();
        threatProfileCache.put(targetId, new CachedThreatEntry(computed, worldTime + Math.max(1L, ttlTicks)));
        return computed;
    }

    synchronized void pruneExpired(long worldTime) {
        for (ObjectIterator<Int2ObjectMap.Entry<DownedAlert>> it = downedAllies.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (worldTime - it.next().getValue().reportedTick > DOWNED_STALE_TICKS) {
                it.remove();
            }
        }
        for (ObjectIterator<Int2ObjectMap.Entry<SquadBlackboard.HazardZoneAlert>> it = activeHazardZones.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().expiresAtTick() <= worldTime) {
                it.remove();
            }
        }
        for (ObjectIterator<Int2ObjectMap.Entry<VengeanceClaim>> it = vengeanceSlamClaims.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().expiresAtTick <= worldTime) {
                it.remove();
            }
        }
        for (ObjectIterator<Int2ObjectMap.Entry<PriorityAlert>> it = priorityTargets.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().expiresAtTick <= worldTime) {
                it.remove();
            }
        }
        for (ObjectIterator<Int2ObjectMap.Entry<CachedThreatEntry>> it = threatProfileCache.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().expiresAtTick <= worldTime) {
                it.remove();
            }
        }
    }

    synchronized void purgeBot(int botEntityId) {
        downedAllies.remove(botEntityId);
        for (ObjectIterator<Int2ObjectMap.Entry<VengeanceClaim>> it = vengeanceSlamClaims.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().botEntityId == botEntityId) {
                it.remove();
            }
        }
        for (ObjectIterator<Int2ObjectMap.Entry<PriorityAlert>> it = priorityTargets.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().reporterEntityId == botEntityId) {
                it.remove();
            }
        }
    }

    private record DownedAlert(BlockPos pos, long reportedTick) {}

    private record VengeanceClaim(int botEntityId, long expiresAtTick) {}

    private record PriorityAlert(int reporterEntityId, double weightMultiplier, long expiresAtTick) {}

    private record CachedThreatEntry(Object profile, long expiresAtTick) {}
}
