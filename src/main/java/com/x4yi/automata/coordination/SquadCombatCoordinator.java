package com.x4yi.automata.coordination;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

final class SquadCombatCoordinator {

    private static final long FAIR_READY_WINDOW_TICKS = 6L;
    private static final long TURN_PARTICIPANT_STALE_TICKS = 40L;
    private static final long TURN_RELEASE_HANDOFF_TICKS = 3L;
    private static final double MELEE_SLOT_REPLACE_MARGIN = 6.0D;

    private final Long2ObjectOpenHashMap<CombatTurnSlot> combatTurns = new Long2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<TargetSlot> targetAssignments = new Int2ObjectOpenHashMap<>();

    private static long turnKey(int targetId, CombatDomain domain) {
        return (((long) targetId) << 2) | (domain.ordinal() & 3L);
    }

    void pruneExpired(long worldTime) {
        for (ObjectIterator<Long2ObjectMap.Entry<CombatTurnSlot>> it = combatTurns.long2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().expiresAtTick <= worldTime) {
                it.remove();
            }
        }
        for (ObjectIterator<Int2ObjectMap.Entry<TargetSlot>> it = targetAssignments.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().pruneAndIsEmpty(worldTime)) {
                it.remove();
            }
        }
    }

    void purgeBot(int botEntityId) {
        for (ObjectIterator<Long2ObjectMap.Entry<CombatTurnSlot>> it = combatTurns.long2ObjectEntrySet().fastIterator(); it.hasNext();) {
            CombatTurnSlot slot = it.next().getValue();
            if (slot.activeAttackerId == botEntityId) {
                slot.activeAttackerId = -1;
            }
            slot.lastSeenByBot.remove(botEntityId);
            slot.lastAttackByBot.remove(botEntityId);
            if (slot.activeAttackerId == -1 && slot.lastSeenByBot.isEmpty()) {
                it.remove();
            }
        }
        for (ObjectIterator<Int2ObjectMap.Entry<TargetSlot>> it = targetAssignments.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().releaseAndIsEmpty(botEntityId)) {
                it.remove();
            }
        }
    }

    boolean tryClaimAttackTurn(
            int attackerEntityId,
            int targetEntityId,
            CombatDomain domain,
            long worldTime,
            long ttlTicks,
            boolean allowFocusFire) {
        if (allowFocusFire) {
            return true;
        }
        long key = turnKey(targetEntityId, domain);
        long expiresAt = worldTime + Math.max(1L, ttlTicks);
        CombatTurnSlot slot = combatTurns.get(key);
        if (slot == null) {
            slot = new CombatTurnSlot();
            combatTurns.put(key, slot);
        }
        slot.recordParticipant(attackerEntityId, worldTime);
        if (slot.activeAttackerId != -1 && slot.expiresAtTick <= worldTime) {
            slot.lastAttackByBot.put(slot.activeAttackerId, worldTime);
            slot.lastAttackerId = slot.activeAttackerId;
            slot.activeAttackerId = -1;
        }
        if (slot.activeAttackerId == -1 || slot.expiresAtTick <= worldTime) {
            if (slot.activeAttackerId == -1
                    && slot.expiresAtTick > worldTime
                    && slot.lastAttackerId == attackerEntityId
                    && slot.hasOtherReadyParticipant(attackerEntityId, worldTime)) {
                return false;
            }
            if (!slot.isFairNextTurn(attackerEntityId, worldTime)) {
                return false;
            }
            slot.activeAttackerId = attackerEntityId;
            slot.expiresAtTick = expiresAt;
            return true;
        }
        if (slot.activeAttackerId == attackerEntityId) {
            slot.expiresAtTick = expiresAt;
            return true;
        }
        return false;
    }

    void releaseAttackTurn(int attackerEntityId, int targetEntityId, CombatDomain domain, long worldTime) {
        CombatTurnSlot slot = combatTurns.get(turnKey(targetEntityId, domain));
        if (slot != null && slot.activeAttackerId == attackerEntityId) {
            slot.lastAttackByBot.put(attackerEntityId, worldTime);
            slot.lastAttackerId = attackerEntityId;
            slot.activeAttackerId = -1;
            slot.expiresAtTick = slot.hasOtherReadyParticipant(attackerEntityId, worldTime)
                    ? worldTime + TURN_RELEASE_HANDOFF_TICKS
                    : worldTime;
        }
    }

    boolean isTurnHeldByOther(int attackerEntityId, int targetEntityId, CombatDomain domain, long worldTime) {
        CombatTurnSlot existing = combatTurns.get(turnKey(targetEntityId, domain));
        if (existing == null || existing.expiresAtTick <= worldTime) {
            return false;
        }
        return existing.activeAttackerId != -1 && existing.activeAttackerId != attackerEntityId;
    }

    boolean tryClaimTarget(
            int botId,
            int targetId,
            boolean isRanged,
            CombatDomain domain,
            double distSq,
            int maxMeleeSlots,
            long worldTime,
            long ttlTicks) {
        long expiresAt = worldTime + Math.max(1L, ttlTicks);
        TargetSlot slot = targetAssignments.get(targetId);
        if (slot == null) {
            slot = new TargetSlot();
            targetAssignments.put(targetId, slot);
        }
        return slot.tryClaim(botId, isRanged, domain, distSq, maxMeleeSlots, worldTime, expiresAt);
    }

    int getAssignedMeleeCount(
            int targetId,
            int excludeBotId,
            CombatDomain domain,
            double candidateDistSq,
            long worldTime) {
        TargetSlot slot = targetAssignments.get(targetId);
        return slot == null ? 0 : slot.countActiveMelee(excludeBotId, domain, candidateDistSq, worldTime);
    }

    boolean hasAerialCoverage(int targetId, int excludeBotId, long worldTime) {
        TargetSlot slot = targetAssignments.get(targetId);
        return slot != null && slot.hasAerialOrRangedCoverage(excludeBotId, worldTime);
    }

    void releaseTarget(int botId, int targetId) {
        TargetSlot slot = targetAssignments.get(targetId);
        if (slot != null && slot.releaseAndIsEmpty(botId)) {
            targetAssignments.remove(targetId);
        }
    }

    double getAssignedFlankAngleRad(int botId, int targetId, CombatDomain domain, long worldTime) {
        TargetSlot slot = targetAssignments.get(targetId);
        return slot == null ? Double.NaN : slot.getAssignedFlankAngleRad(botId, targetId, domain, worldTime);
    }

    double getAssignedRangedAngleRad(int botId, int targetId, long worldTime) {
        TargetSlot slot = targetAssignments.get(targetId);
        return slot == null ? Double.NaN : slot.getAssignedRangedAngleRad(botId, targetId, worldTime);
    }

    boolean getAssignedMeleeRankAndTotal(
            int botId,
            int targetId,
            CombatDomain domain,
            long worldTime,
            int[] outRankAndTotal) {
        TargetSlot slot = targetAssignments.get(targetId);
        return slot != null && slot.getAssignedMeleeRankAndTotal(botId, domain, worldTime, outRankAndTotal);
    }

    private static final class CombatTurnSlot {
        int activeAttackerId = -1;
        int lastAttackerId = -1;
        long expiresAtTick;
        final Int2LongOpenHashMap lastAttackByBot = new Int2LongOpenHashMap();
        final Int2LongOpenHashMap lastSeenByBot = new Int2LongOpenHashMap();

        CombatTurnSlot() {
            lastAttackByBot.defaultReturnValue(Long.MIN_VALUE);
            lastSeenByBot.defaultReturnValue(Long.MIN_VALUE);
        }

        void recordParticipant(int botId, long now) {
            if (expiresAtTick > now + 200L) {
                activeAttackerId = -1;
                expiresAtTick = now;
            }
            lastSeenByBot.put(botId, now);
            for (var it = lastSeenByBot.int2LongEntrySet().fastIterator(); it.hasNext();) {
                var e = it.next();
                long age = now - e.getLongValue();
                if (age < 0L || age > TURN_PARTICIPANT_STALE_TICKS) {
                    int staleId = e.getIntKey();
                    it.remove();
                    lastAttackByBot.remove(staleId);
                }
            }
        }

        boolean hasOtherReadyParticipant(int selfId, long now) {
            for (var e : lastSeenByBot.int2LongEntrySet()) {
                long age = now - e.getLongValue();
                if (e.getIntKey() != selfId && age >= 0L && age <= FAIR_READY_WINDOW_TICKS) {
                    return true;
                }
            }
            return false;
        }

        boolean isFairNextTurn(int selfId, long now) {
            long selfLast = lastAttackByBot.get(selfId);
            if (selfLast > now) {
                selfLast = Long.MIN_VALUE;
                lastAttackByBot.put(selfId, Long.MIN_VALUE);
            }
            for (var e : lastSeenByBot.int2LongEntrySet()) {
                int otherId = e.getIntKey();
                long age = now - e.getLongValue();
                if (otherId == selfId || age < 0L || age > FAIR_READY_WINDOW_TICKS) {
                    continue;
                }
                long otherLast = lastAttackByBot.get(otherId);
                if (otherLast > now) {
                    otherLast = Long.MIN_VALUE;
                }
                if (otherLast < selfLast) {
                    return false;
                }
            }
            return true;
        }
    }

    private record TargetClaim(boolean ranged, CombatDomain domain, double distSq, long expiresAtTick) {}

    private static final class TargetSlot {
        private final Int2ObjectOpenHashMap<TargetClaim> claims = new Int2ObjectOpenHashMap<>();

        boolean tryClaim(
                int botId,
                boolean isRanged,
                CombatDomain domain,
                double distSq,
                int maxMeleeSlots,
                long now,
                long expiresAt) {
            for (ObjectIterator<Int2ObjectMap.Entry<TargetClaim>> it = claims.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
                if (it.next().getValue().expiresAtTick <= now) {
                    it.remove();
                }
            }
            TargetClaim existing = claims.get(botId);
            if (isRanged || (existing != null && !existing.ranged && existing.domain == domain)) {
                claims.put(botId, new TargetClaim(isRanged, domain, distSq, expiresAt));
                return true;
            }
            int activeMelee = 0;
            int farthestBotId = -1;
            double farthestDistSq = -1.0D;
            for (Int2ObjectMap.Entry<TargetClaim> entry : claims.int2ObjectEntrySet()) {
                TargetClaim claim = entry.getValue();
                if (!claim.ranged && claim.domain == domain) {
                    activeMelee++;
                    if (claim.distSq > farthestDistSq) {
                        farthestDistSq = claim.distSq;
                        farthestBotId = entry.getIntKey();
                    }
                }
            }
            if (activeMelee < maxMeleeSlots) {
                claims.put(botId, new TargetClaim(false, domain, distSq, expiresAt));
                return true;
            }
            if (farthestBotId >= 0 && Math.sqrt(farthestDistSq) > Math.sqrt(distSq) + MELEE_SLOT_REPLACE_MARGIN) {
                claims.remove(farthestBotId);
                claims.put(botId, new TargetClaim(false, domain, distSq, expiresAt));
                return true;
            }
            if (existing != null && existing.ranged) {
                claims.remove(botId);
            }
            return false;
        }

        int countActiveMelee(int excludeBotId, CombatDomain domain, double candidateDistSq, long now) {
            int count = 0;
            double candidateDist = Math.sqrt(Math.max(0.0D, candidateDistSq));
            for (Int2ObjectMap.Entry<TargetClaim> entry : claims.int2ObjectEntrySet()) {
                TargetClaim c = entry.getValue();
                if (c.expiresAtTick <= now || entry.getIntKey() == excludeBotId || c.ranged || c.domain != domain) {
                    continue;
                }
                if (Math.sqrt(Math.max(0.0D, c.distSq)) > candidateDist + MELEE_SLOT_REPLACE_MARGIN) {
                    continue;
                }
                count++;
            }
            return count;
        }

        boolean hasAerialOrRangedCoverage(int excludeBotId, long now) {
            for (Int2ObjectMap.Entry<TargetClaim> entry : claims.int2ObjectEntrySet()) {
                TargetClaim c = entry.getValue();
                if (c.expiresAtTick <= now || entry.getIntKey() == excludeBotId) {
                    continue;
                }
                if (c.domain == CombatDomain.AERIAL || c.ranged) {
                    return true;
                }
            }
            return false;
        }

        double getAssignedFlankAngleRad(int botId, int targetId, CombatDomain domain, long now) {
            TargetClaim self = claims.get(botId);
            if (self == null || self.ranged || self.domain != domain || self.expiresAtTick <= now) {
                return Double.NaN;
            }
            int rank = 0;
            int totalMelee = 0;
            for (Int2ObjectMap.Entry<TargetClaim> entry : claims.int2ObjectEntrySet()) {
                TargetClaim c = entry.getValue();
                if (!c.ranged && c.domain == domain && c.expiresAtTick > now) {
                    totalMelee++;
                    if (entry.getIntKey() < botId) {
                        rank++;
                    }
                }
            }
            if (totalMelee <= 0) {
                return Double.NaN;
            }
            double baseAngle = (((targetId * 2654435761L) & 0xFFFFL) / 65536.0D) * (Math.PI * 2.0D);
            return baseAngle + (rank * (Math.PI * 2.0D) / totalMelee);
        }

        double getAssignedRangedAngleRad(int botId, int targetId, long now) {
            TargetClaim self = claims.get(botId);
            if (self == null || !self.ranged || self.expiresAtTick <= now) {
                return Double.NaN;
            }
            int rank = 0;
            int totalRanged = 0;
            for (Int2ObjectMap.Entry<TargetClaim> entry : claims.int2ObjectEntrySet()) {
                TargetClaim c = entry.getValue();
                if (c.ranged && c.expiresAtTick > now) {
                    totalRanged++;
                    if (entry.getIntKey() < botId) {
                        rank++;
                    }
                }
            }
            if (totalRanged <= 0) {
                return Double.NaN;
            }
            double baseAngle = (((targetId * 2654435761L) & 0xFFFFL) / 65536.0D) * (Math.PI * 2.0D) + (Math.PI / 6.0D);
            return baseAngle + (rank * (Math.PI * 2.0D) / totalRanged);
        }

        boolean getAssignedMeleeRankAndTotal(int botId, CombatDomain domain, long now, int[] outRankAndTotal) {
            TargetClaim self = claims.get(botId);
            if (self == null || self.ranged || self.domain != domain || self.expiresAtTick <= now) {
                return false;
            }
            int rank = 0;
            int totalMelee = 0;
            for (Int2ObjectMap.Entry<TargetClaim> entry : claims.int2ObjectEntrySet()) {
                TargetClaim c = entry.getValue();
                if (!c.ranged && c.domain == domain && c.expiresAtTick > now) {
                    totalMelee++;
                    if (entry.getIntKey() < botId) {
                        rank++;
                    }
                }
            }
            if (totalMelee <= 0) {
                return false;
            }
            outRankAndTotal[0] = rank;
            outRankAndTotal[1] = totalMelee;
            return true;
        }

        boolean releaseAndIsEmpty(int botId) {
            claims.remove(botId);
            return claims.isEmpty();
        }

        boolean pruneAndIsEmpty(long now) {
            for (ObjectIterator<Int2ObjectMap.Entry<TargetClaim>> it = claims.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
                if (it.next().getValue().expiresAtTick <= now) {
                    it.remove();
                }
            }
            return claims.isEmpty();
        }
    }
}
