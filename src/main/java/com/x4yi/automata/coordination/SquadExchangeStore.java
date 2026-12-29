package com.x4yi.automata.coordination;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import net.minecraft.util.math.BlockPos;

final class SquadExchangeStore {

    private static final long REVIVE_HEARTBEAT_TICKS = 20L;
    private static final double REVIVE_TAKEOVER_ADVANTAGE = 4.0D;

    private final Int2ObjectOpenHashMap<SquadBlackboard.ReviveAlert> activeRevives = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<SquadBlackboard.ItemExchangeOffer> activeExchanges = new Int2ObjectOpenHashMap<>();

    synchronized void reportReviveInProgress(int reviverEntityId, int downedEntityId, BlockPos pos, double distSq, long worldTime) {
        activeRevives.put(
                reviverEntityId,
                new SquadBlackboard.ReviveAlert(reviverEntityId, downedEntityId, pos.toImmutable(), distSq, worldTime + REVIVE_HEARTBEAT_TICKS));
    }

    synchronized boolean tryClaimReviveDuty(int reviverEntityId, int downedEntityId, BlockPos pos, double distSq, long worldTime) {
        for (ObjectIterator<Int2ObjectMap.Entry<SquadBlackboard.ReviveAlert>> it = activeRevives.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            SquadBlackboard.ReviveAlert alert = it.next().getValue();
            if (alert.expiresAtTick() <= worldTime) {
                it.remove();
                continue;
            }
            if (alert.downedEntityId() == downedEntityId && alert.reviverEntityId() != reviverEntityId) {
                double existingDist = Math.sqrt(Math.max(0.0D, alert.distSq()));
                double candidateDist = Math.sqrt(Math.max(0.0D, distSq));
                if (candidateDist + REVIVE_TAKEOVER_ADVANTAGE < existingDist) {
                    it.remove();
                    break;
                }
                return false;
            }
        }
        reportReviveInProgress(reviverEntityId, downedEntityId, pos, distSq, worldTime);
        return true;
    }

    synchronized void clearReviveInProgress(int reviverEntityId) {
        activeRevives.remove(reviverEntityId);
    }

    @Nullable
    synchronized SquadBlackboard.ReviveAlert findActiveReviverForSquad(int selfEntityId, long worldTime) {
        SquadBlackboard.ReviveAlert nearest = null;
        for (ObjectIterator<Int2ObjectMap.Entry<SquadBlackboard.ReviveAlert>> it = activeRevives.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            SquadBlackboard.ReviveAlert alert = it.next().getValue();
            if (alert.expiresAtTick() <= worldTime) {
                it.remove();
                continue;
            }
            if (alert.reviverEntityId() != selfEntityId && (nearest == null || alert.distSq() < nearest.distSq())) {
                nearest = alert;
            }
        }
        return nearest;
    }

    synchronized boolean isDownedBeingRevivedByOther(int selfEntityId, int downedEntityId, long worldTime) {
        for (ObjectIterator<Int2ObjectMap.Entry<SquadBlackboard.ReviveAlert>> it = activeRevives.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            SquadBlackboard.ReviveAlert alert = it.next().getValue();
            if (alert.expiresAtTick() <= worldTime) {
                it.remove();
                continue;
            }
            if (alert.downedEntityId() == downedEntityId && alert.reviverEntityId() != selfEntityId) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    synchronized SquadBlackboard.ReviveAlert findNearestActiveReviveAlert(int selfEntityId, BlockPos pos, double maxDistSq, long worldTime) {
        SquadBlackboard.ReviveAlert nearest = null;
        double bestDistSq = maxDistSq;
        for (ObjectIterator<Int2ObjectMap.Entry<SquadBlackboard.ReviveAlert>> it = activeRevives.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            SquadBlackboard.ReviveAlert alert = it.next().getValue();
            if (alert.expiresAtTick() <= worldTime) {
                it.remove();
                continue;
            }
            if (alert.reviverEntityId() == selfEntityId) {
                continue;
            }
            double dSq = alert.pos().distanceSq(pos);
            if (dSq <= bestDistSq) {
                bestDistSq = dSq;
                nearest = alert;
            }
        }
        return nearest;
    }

    synchronized boolean tryBeginExchange(int giverId, int receiverId, BlockPos anchorPos, long worldTime, long ttlTicks) {
        if (giverId == receiverId) {
            return false;
        }
        for (ObjectIterator<Int2ObjectMap.Entry<SquadBlackboard.ItemExchangeOffer>> it = activeExchanges.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            SquadBlackboard.ItemExchangeOffer offer = it.next().getValue();
            if (offer.expiresAtTick() <= worldTime) {
                it.remove();
                continue;
            }
            if (offer.giverEntityId() == giverId
                    || offer.receiverEntityId() == giverId
                    || offer.giverEntityId() == receiverId
                    || offer.receiverEntityId() == receiverId) {
                return offer.giverEntityId() == giverId && offer.receiverEntityId() == receiverId;
            }
        }
        activeExchanges.put(
                giverId,
                new SquadBlackboard.ItemExchangeOffer(
                        giverId, receiverId, SquadBlackboard.ExchangeStage.APPROACHING, anchorPos.toImmutable(), -1L, worldTime + Math.max(1L, ttlTicks)));
        return true;
    }

    synchronized void refreshExchange(int giverId, int receiverId, BlockPos anchorPos, long worldTime, long ttlTicks) {
        SquadBlackboard.ItemExchangeOffer existing = activeExchanges.get(giverId);
        if (existing != null && existing.receiverEntityId() == receiverId && existing.stage() == SquadBlackboard.ExchangeStage.APPROACHING) {
            activeExchanges.put(
                    giverId,
                    new SquadBlackboard.ItemExchangeOffer(
                            giverId, receiverId, SquadBlackboard.ExchangeStage.APPROACHING, anchorPos.toImmutable(), -1L, worldTime + Math.max(1L, ttlTicks)));
        }
    }

    synchronized void markExchangeDropped(int giverId, int receiverId, BlockPos dropPos, long worldTime, long ttlTicks) {
        activeExchanges.put(
                giverId,
                new SquadBlackboard.ItemExchangeOffer(
                        giverId, receiverId, SquadBlackboard.ExchangeStage.DROPPED, dropPos.toImmutable(), worldTime, worldTime + Math.max(1L, ttlTicks)));
    }

    synchronized void completeExchange(int giverId, int receiverId) {
        SquadBlackboard.ItemExchangeOffer existing = activeExchanges.get(giverId);
        if (existing != null && existing.receiverEntityId() == receiverId) {
            activeExchanges.remove(giverId);
        }
    }

    @Nullable
    synchronized SquadBlackboard.ItemExchangeOffer findExchangeForBot(int entityId, long worldTime) {
        for (ObjectIterator<Int2ObjectMap.Entry<SquadBlackboard.ItemExchangeOffer>> it = activeExchanges.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            SquadBlackboard.ItemExchangeOffer offer = it.next().getValue();
            if (offer.expiresAtTick() <= worldTime) {
                it.remove();
                continue;
            }
            if (offer.giverEntityId() == entityId || offer.receiverEntityId() == entityId) {
                return offer;
            }
        }
        return null;
    }

    synchronized void pruneExpired(long worldTime) {
        for (ObjectIterator<Int2ObjectMap.Entry<SquadBlackboard.ReviveAlert>> it = activeRevives.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().expiresAtTick() <= worldTime) {
                it.remove();
            }
        }
        for (ObjectIterator<Int2ObjectMap.Entry<SquadBlackboard.ItemExchangeOffer>> it = activeExchanges.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().expiresAtTick() <= worldTime) {
                it.remove();
            }
        }
    }

    synchronized void purgeBot(int botEntityId) {
        activeRevives.remove(botEntityId);
        for (ObjectIterator<Int2ObjectMap.Entry<SquadBlackboard.ReviveAlert>> it = activeRevives.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            SquadBlackboard.ReviveAlert alert = it.next().getValue();
            if (alert.reviverEntityId() == botEntityId || alert.downedEntityId() == botEntityId) {
                it.remove();
            }
        }
        for (ObjectIterator<Int2ObjectMap.Entry<SquadBlackboard.ItemExchangeOffer>> it = activeExchanges.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            SquadBlackboard.ItemExchangeOffer offer = it.next().getValue();
            if (offer.giverEntityId() == botEntityId || offer.receiverEntityId() == botEntityId) {
                it.remove();
            }
        }
    }
}
