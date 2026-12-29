package com.x4yi.automata.coordination;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.util.math.BlockPos;

final class BuildClaimStore {

    private static final int BUILD_CLAIM_VERTICAL_BAND = 3;
    private static final double YIELD_VERTICAL_BAND = 2.5D;

    private final ConcurrentHashMap<Integer, SquadBlackboard.BuildSpaceClaim> claims = new ConcurrentHashMap<>();
    private final Object writeLock = new Object();

    void claim(int builderId, BlockPos pos, long worldTime, long ttlTicks) {
        if (pos == null) {
            return;
        }
        synchronized (writeLock) {
            SquadBlackboard.BuildSpaceClaim existing = claims.get(builderId);
            long claimedAt = existing != null && existing.expiresAtTick() > worldTime ? existing.claimedAtTick() : worldTime;
            claims.put(
                    builderId,
                    new SquadBlackboard.BuildSpaceClaim(builderId, pos.toImmutable(), claimedAt, worldTime + Math.max(1L, ttlTicks)));
        }
    }

    boolean tryClaim(int builderId, BlockPos pos, double radiusSq, long worldTime, long ttlTicks) {
        if (pos == null) {
            return false;
        }
        synchronized (writeLock) {
            SquadBlackboard.BuildSpaceClaim self = claims.get(builderId);
            long selfClaimedAt = self != null && self.expiresAtTick() > worldTime ? self.claimedAtTick() : worldTime;
            for (Map.Entry<Integer, SquadBlackboard.BuildSpaceClaim> entry : claims.entrySet()) {
                SquadBlackboard.BuildSpaceClaim other = entry.getValue();
                if (other.expiresAtTick() <= worldTime) {
                    claims.remove(entry.getKey(), other);
                    continue;
                }
                if (other.builderEntityId() == builderId) {
                    continue;
                }
                if (Math.abs(other.pos().getY() - pos.getY()) > BUILD_CLAIM_VERTICAL_BAND) {
                    continue;
                }
                double dx = other.pos().getX() - pos.getX();
                double dz = other.pos().getZ() - pos.getZ();
                if (dx * dx + dz * dz <= radiusSq) {
                    boolean otherHasPriority = other.claimedAtTick() < selfClaimedAt
                            || (other.claimedAtTick() == selfClaimedAt && other.builderEntityId() < builderId);
                    if (otherHasPriority) {
                        if (self != null) {
                            claims.remove(builderId);
                        }
                        return false;
                    }
                }
            }
            claims.put(
                    builderId,
                    new SquadBlackboard.BuildSpaceClaim(builderId, pos.toImmutable(), selfClaimedAt, worldTime + Math.max(1L, ttlTicks)));
            return true;
        }
    }

    void release(int builderId) {
        synchronized (writeLock) {
            claims.remove(builderId);
        }
    }

    boolean isBuilderClaiming(int builderId, long worldTime) {
        SquadBlackboard.BuildSpaceClaim claim = claims.get(builderId);
        return claim != null && claim.expiresAtTick() > worldTime;
    }

    boolean isPositionClaimedByOther(int botId, BlockPos pos, double radiusSq, long worldTime) {
        if (pos == null || claims.isEmpty()) {
            return false;
        }
        for (Map.Entry<Integer, SquadBlackboard.BuildSpaceClaim> entry : claims.entrySet()) {
            SquadBlackboard.BuildSpaceClaim claim = entry.getValue();
            if (claim.expiresAtTick() <= worldTime) {
                claims.remove(entry.getKey(), claim);
                continue;
            }
            if (claim.builderEntityId() == botId) {
                continue;
            }
            if (Math.abs(claim.pos().getY() - pos.getY()) > BUILD_CLAIM_VERTICAL_BAND) {
                continue;
            }
            double dx = claim.pos().getX() - pos.getX();
            double dz = claim.pos().getZ() - pos.getZ();
            if (dx * dx + dz * dz <= radiusSq) {
                return true;
            }
        }
        return false;
    }

    boolean computeYieldVector(
            int botId,
            double botX,
            double botY,
            double botZ,
            double radiusSq,
            long worldTime,
            double[] outVec) {
        outVec[0] = 0.0D;
        outVec[1] = 0.0D;
        if (claims.isEmpty()) {
            return false;
        }
        boolean yielded = false;
        for (Map.Entry<Integer, SquadBlackboard.BuildSpaceClaim> entry : claims.entrySet()) {
            SquadBlackboard.BuildSpaceClaim claim = entry.getValue();
            if (claim.expiresAtTick() <= worldTime) {
                claims.remove(entry.getKey(), claim);
                continue;
            }
            if (claim.builderEntityId() == botId) {
                continue;
            }
            if (Math.abs(botY - claim.pos().getY()) > YIELD_VERTICAL_BAND) {
                continue;
            }
            double dx = botX - (claim.pos().getX() + 0.5D);
            double dz = botZ - (claim.pos().getZ() + 0.5D);
            double distSq = dx * dx + dz * dz;
            if (distSq <= radiusSq) {
                if (distSq < 1.0E-4D) {
                    outVec[0] += ((botId & 1) == 0 ? 1.0D : -1.0D);
                } else {
                    double invDist = 1.0D / Math.sqrt(distSq);
                    outVec[0] += dx * invDist;
                    outVec[1] += dz * invDist;
                }
                yielded = true;
            }
        }
        return yielded;
    }

    void pruneExpired(long worldTime) {
        synchronized (writeLock) {
            if (claims.isEmpty()) {
                return;
            }
            claims.entrySet().removeIf(entry -> entry.getValue().expiresAtTick() <= worldTime);
        }
    }

    void purgeBot(int botEntityId) {
        synchronized (writeLock) {
            claims.remove(botEntityId);
        }
    }
}
