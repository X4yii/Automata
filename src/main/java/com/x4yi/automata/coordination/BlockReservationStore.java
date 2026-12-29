package com.x4yi.automata.coordination;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.util.math.BlockPos;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.navigation.PackedPos;

final class BlockReservationStore {

    private static final double REFRESH_DIST_EPSILON_SQ = 1.0D;

    private final ConcurrentHashMap<Long, SquadBlackboard.BlockReservation> reservations = new ConcurrentHashMap<>();

    boolean tryReserve(
            int entityId,
            BlockPos pos,
            double selfDistSq,
            boolean activelyBreaking,
            boolean canInteractNow,
            long worldTime,
            long ttlTicks) {
        if (pos == null) {
            return false;
        }
        double safeDistSq = Double.isFinite(selfDistSq) && selfDistSq >= 0.0D
                ? selfDistSq
                : Double.POSITIVE_INFINITY;
        long safeTtl = Math.max(1L, ttlTicks);
        long expiresAt = safeTtl > Long.MAX_VALUE - worldTime ? Long.MAX_VALUE : worldTime + safeTtl;
        double advantage = Math.max(0.0D, AutomataConfig.reservationTakeoverAdvantageBlocks);
        double farDist = Math.max(0.0D, AutomataConfig.reservationTakeoverFarHolderDistBlocks);
        double farHolderDistSq = farDist * farDist;
        long refreshInterval = Math.max(1L, AutomataConfig.reservationRefreshIntervalTicks);
        long key = PackedPos.pack(pos.getX(), pos.getY(), pos.getZ());
        final boolean[] acquired = {false};
        reservations.compute(key, (k, existing) -> {
            if (existing != null && existing.ownerEntityId() == entityId && existing.expiresAtTick() > worldTime) {
                acquired[0] = true;
                long remaining = existing.expiresAtTick() - worldTime;
                boolean sameMode = existing.activelyBreaking() == activelyBreaking;
                boolean freshEnough = remaining > Math.max(1L, safeTtl - refreshInterval);
                boolean similarDist = existing.claimerDistSq() == safeDistSq
                        || (Double.isFinite(existing.claimerDistSq())
                                && Double.isFinite(safeDistSq)
                                && Math.abs(existing.claimerDistSq() - safeDistSq) < REFRESH_DIST_EPSILON_SQ);
                if (sameMode && freshEnough && similarDist) {
                    return existing;
                }
                return new SquadBlackboard.BlockReservation(entityId, expiresAt, safeDistSq, activelyBreaking);
            }
            if (existing == null
                    || existing.expiresAtTick() <= worldTime
                    || canTakeOver(existing, safeDistSq, canInteractNow, advantage, farHolderDistSq)) {
                acquired[0] = true;
                return new SquadBlackboard.BlockReservation(entityId, expiresAt, safeDistSq, activelyBreaking);
            }
            return existing;
        });
        return acquired[0];
    }

    void release(int entityId, BlockPos pos) {
        if (pos == null) {
            return;
        }
        long key = PackedPos.pack(pos.getX(), pos.getY(), pos.getZ());
        reservations.computeIfPresent(key, (k, existing) -> existing.ownerEntityId() == entityId ? null : existing);
    }

    boolean isReservedByOther(
            int entityId,
            BlockPos pos,
            double selfDistSq,
            boolean canInteractNow,
            long worldTime) {
        if (pos == null) {
            return false;
        }
        long key = PackedPos.pack(pos.getX(), pos.getY(), pos.getZ());
        SquadBlackboard.BlockReservation existing = reservations.get(key);
        if (existing == null) {
            return false;
        }
        if (existing.expiresAtTick() <= worldTime) {
            reservations.remove(key, existing);
            return false;
        }
        if (existing.ownerEntityId() == entityId) {
            return false;
        }
        double safeDistSq = Double.isFinite(selfDistSq) && selfDistSq >= 0.0D
                ? selfDistSq
                : Double.POSITIVE_INFINITY;
        double advantage = Math.max(0.0D, AutomataConfig.reservationTakeoverAdvantageBlocks);
        double farDist = Math.max(0.0D, AutomataConfig.reservationTakeoverFarHolderDistBlocks);
        return !canTakeOver(existing, safeDistSq, canInteractNow, advantage, farDist * farDist);
    }

    static boolean canTakeOver(
            SquadBlackboard.BlockReservation existing,
            double challengerDistSq,
            boolean challengerCanInteractNow,
            double advantageBlocks,
            double farHolderDistSq) {
        if (existing == null || existing.activelyBreaking()) {
            return false;
        }
        if (!Double.isFinite(challengerDistSq) || challengerDistSq < 0.0D) {
            return false;
        }
        double holderDistSq = existing.claimerDistSq();
        if (!Double.isFinite(holderDistSq)) {
            return true;
        }
        if (challengerDistSq >= holderDistSq) {
            return false;
        }
        if (challengerCanInteractNow && holderDistSq > farHolderDistSq) {
            return true;
        }
        double safeAdv = Math.max(0.0D, advantageBlocks);
        double advSq = safeAdv * safeAdv;
        double diff = holderDistSq - challengerDistSq - advSq;
        return diff > 0.0D && (diff * diff) > (4.0D * advSq * challengerDistSq);
    }

    Map<Long, SquadBlackboard.BlockReservation> getSnapshot() {
        if (reservations.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(new HashMap<>(reservations));
    }

    void pruneExpired(long worldTime) {
        if (reservations.isEmpty()) {
            return;
        }
        reservations.entrySet().removeIf(entry -> entry.getValue().expiresAtTick() <= worldTime);
    }

    void purgeBot(int botEntityId) {
        if (reservations.isEmpty()) {
            return;
        }
        reservations.entrySet().removeIf(entry -> entry.getValue().ownerEntityId() == botEntityId);
    }
}
