package com.x4yi.automata.coordination;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;

public class SquadBlackboard {

    private final BlockReservationStore blockReservations = new BlockReservationStore();
    private final SquadSectorStore sectorAssignments = new SquadSectorStore();
    private final BuildClaimStore buildClaims = new BuildClaimStore();
    private final SquadAlertStore alerts = new SquadAlertStore();
    private final SquadExchangeStore exchanges = new SquadExchangeStore();
    private final SquadCombatCoordinator combatCoordinator = new SquadCombatCoordinator();
    private final RouteProtectionRegistry routeProtection = new RouteProtectionRegistry();
    private final BuilderElection builderElection = new BuilderElection();
    private final AtomicLong lastPrunedTick = new AtomicLong(-1L);

    public boolean tryReserveBlock(int entityId, BlockPos pos, double selfDistSq, boolean activelyBreaking, boolean canInteractNow, long worldTime, long ttlTicks) {
        return blockReservations.tryReserve(entityId, pos, selfDistSq, activelyBreaking, canInteractNow, worldTime, ttlTicks);
    }

    public void releaseBlock(int entityId, BlockPos pos) { blockReservations.release(entityId, pos); }

    public boolean isReservedByOther(int entityId, BlockPos pos, double selfDistSq, boolean canInteractNow, long worldTime) {
        return blockReservations.isReservedByOther(entityId, pos, selfDistSq, canInteractNow, worldTime);
    }

    public SquadSectorAllocator.SectorBounds resolveSector(ResourceLocation jobId, int minX, int maxX, int minZ, int maxZ, int botId, double botX, double botZ, long worldTime, long leaseTtlTicks, int minSpan) {
        return sectorAssignments.resolveSector(jobId, minX, maxX, minZ, maxZ, botId, botX, botZ, worldTime, leaseTtlTicks, minSpan);
    }

    public Map<Long, BlockReservation> getActiveReservationsSnapshot() { return blockReservations.getSnapshot(); }

    public void reportDowned(int entityId, BlockPos pos, long worldTime) { alerts.reportDowned(entityId, pos, worldTime); }

    public void clearDowned(int entityId) { alerts.clearDowned(entityId); }

    @Nullable
    public Map.Entry<Integer, BlockPos> findNearestDowned(int selfEntityId, BlockPos selfPos) {
        return alerts.findNearestDowned(selfEntityId, selfPos, -1L, exchanges);
    }

    @Nullable
    public Map.Entry<Integer, BlockPos> findNearestDowned(int selfEntityId, BlockPos selfPos, long worldTime) {
        return alerts.findNearestDowned(selfEntityId, selfPos, worldTime, exchanges);
    }

    public void pruneExpired(long worldTime) {
        long prev = lastPrunedTick.get();
        if (prev == worldTime || !lastPrunedTick.compareAndSet(prev, worldTime)) {
            return;
        }
        blockReservations.pruneExpired(worldTime);
        sectorAssignments.pruneExpired(worldTime);
        buildClaims.pruneExpired(worldTime);
        alerts.pruneExpired(worldTime);
        exchanges.pruneExpired(worldTime);
        synchronized (combatCoordinator) { combatCoordinator.pruneExpired(worldTime); }
        builderElection.pruneExpired(worldTime);
        routeProtection.pruneExpired(worldTime);
    }

    public void purgeBot(int botEntityId) {
        blockReservations.purgeBot(botEntityId);
        sectorAssignments.purgeBot(botEntityId);
        buildClaims.purgeBot(botEntityId);
        alerts.purgeBot(botEntityId);
        exchanges.purgeBot(botEntityId);
        synchronized (combatCoordinator) { combatCoordinator.purgeBot(botEntityId); }
        routeProtection.clearBot(botEntityId);
        builderElection.purgeBot(botEntityId);
    }

    public void reportReviveInProgress(int reviverEntityId, int downedEntityId, BlockPos pos, long worldTime) {
        exchanges.reportReviveInProgress(reviverEntityId, downedEntityId, pos, 0.0D, worldTime);
    }

    public void reportReviveInProgress(int reviverEntityId, int downedEntityId, BlockPos pos, double distSq, long worldTime) {
        exchanges.reportReviveInProgress(reviverEntityId, downedEntityId, pos, distSq, worldTime);
    }

    public boolean tryClaimReviveDuty(int reviverEntityId, int downedEntityId, BlockPos pos, double distSq, long worldTime) {
        return exchanges.tryClaimReviveDuty(reviverEntityId, downedEntityId, pos, distSq, worldTime);
    }

    public void clearReviveInProgress(int reviverEntityId) { exchanges.clearReviveInProgress(reviverEntityId); }

    @Nullable
    public ReviveAlert findActiveReviverForSquad(int selfEntityId, long worldTime) {
        return exchanges.findActiveReviverForSquad(selfEntityId, worldTime);
    }

    public boolean isDownedBeingRevivedByOther(int selfEntityId, int downedEntityId, long worldTime) {
        return exchanges.isDownedBeingRevivedByOther(selfEntityId, downedEntityId, worldTime);
    }

    @Nullable
    public ReviveAlert findNearestActiveReviveAlert(int selfEntityId, BlockPos pos, double maxDistSq, long worldTime) {
        return exchanges.findNearestActiveReviveAlert(selfEntityId, pos, maxDistSq, worldTime);
    }

    public boolean tryClaimAttackTurn(int attackerEntityId, int targetEntityId, long worldTime, long ttlTicks) {
        return tryClaimAttackTurn(attackerEntityId, targetEntityId, CombatDomain.GROUND, worldTime, ttlTicks, false);
    }

    public boolean tryClaimAttackTurn(int attackerEntityId, int targetEntityId, long worldTime, long ttlTicks, boolean allowFocusFire) {
        return tryClaimAttackTurn(attackerEntityId, targetEntityId, CombatDomain.GROUND, worldTime, ttlTicks, allowFocusFire);
    }

    public boolean tryClaimAttackTurn(int attackerEntityId, int targetEntityId, CombatDomain domain, long worldTime, long ttlTicks, boolean allowFocusFire) {
        synchronized (combatCoordinator) {
            return combatCoordinator.tryClaimAttackTurn(attackerEntityId, targetEntityId, domain, worldTime, ttlTicks, allowFocusFire);
        }
    }

    public void releaseAttackTurn(int attackerEntityId, int targetEntityId, long worldTime) {
        releaseAttackTurn(attackerEntityId, targetEntityId, CombatDomain.GROUND, worldTime);
    }

    public void releaseAttackTurn(int attackerEntityId, int targetEntityId, CombatDomain domain, long worldTime) {
        synchronized (combatCoordinator) { combatCoordinator.releaseAttackTurn(attackerEntityId, targetEntityId, domain, worldTime); }
    }

    public boolean isTurnHeldByOther(int attackerEntityId, int targetEntityId, long worldTime) {
        return isTurnHeldByOther(attackerEntityId, targetEntityId, CombatDomain.GROUND, worldTime);
    }

    public boolean isTurnHeldByOther(int attackerEntityId, int targetEntityId, CombatDomain domain, long worldTime) {
        synchronized (combatCoordinator) { return combatCoordinator.isTurnHeldByOther(attackerEntityId, targetEntityId, domain, worldTime); }
    }

    public boolean tryBeginExchange(int giverId, int receiverId, BlockPos anchorPos, long worldTime, long ttlTicks) {
        return exchanges.tryBeginExchange(giverId, receiverId, anchorPos, worldTime, ttlTicks);
    }

    public void refreshExchange(int giverId, int receiverId, BlockPos anchorPos, long worldTime, long ttlTicks) {
        exchanges.refreshExchange(giverId, receiverId, anchorPos, worldTime, ttlTicks);
    }

    public void markExchangeDropped(int giverId, int receiverId, BlockPos dropPos, long worldTime, long ttlTicks) {
        exchanges.markExchangeDropped(giverId, receiverId, dropPos, worldTime, ttlTicks);
    }

    public void completeExchange(int giverId, int receiverId) { exchanges.completeExchange(giverId, receiverId); }

    @Nullable
    public ItemExchangeOffer findExchangeForBot(int entityId, long worldTime) {
        return exchanges.findExchangeForBot(entityId, worldTime);
    }

    public void reportHazardZone(int hazardEntityId, double posX, double posZ, double dirX, double dirZ, double radius, long worldTime, long ttlTicks) {
        alerts.reportHazardZone(hazardEntityId, posX, Double.NaN, posZ, dirX, dirZ, radius, worldTime, ttlTicks);
    }

    public void reportHazardZone(int hazardEntityId, double posX, double posY, double posZ, double dirX, double dirZ, double radius, long worldTime, long ttlTicks) {
        alerts.reportHazardZone(hazardEntityId, posX, posY, posZ, dirX, dirZ, radius, worldTime, ttlTicks);
    }

    public List<HazardZoneAlert> getActiveHazardZones(long worldTime) { return alerts.getActiveHazardZones(worldTime); }

    public boolean tryClaimTarget(int botId, int targetId, boolean isRanged, double distSq, int maxMeleeSlots, long worldTime, long ttlTicks) {
        return tryClaimTarget(botId, targetId, isRanged, CombatDomain.GROUND, distSq, maxMeleeSlots, worldTime, ttlTicks);
    }

    public boolean tryClaimTarget(int botId, int targetId, boolean isRanged, CombatDomain domain, double distSq, int maxMeleeSlots, long worldTime, long ttlTicks) {
        synchronized (combatCoordinator) {
            return combatCoordinator.tryClaimTarget(botId, targetId, isRanged, domain, distSq, maxMeleeSlots, worldTime, ttlTicks);
        }
    }

    public int getAssignedMeleeCount(int targetId, int excludeBotId, double candidateDistSq, long worldTime) {
        return getAssignedMeleeCount(targetId, excludeBotId, CombatDomain.GROUND, candidateDistSq, worldTime);
    }

    public int getAssignedMeleeCount(int targetId, int excludeBotId, CombatDomain domain, double candidateDistSq, long worldTime) {
        synchronized (combatCoordinator) { return combatCoordinator.getAssignedMeleeCount(targetId, excludeBotId, domain, candidateDistSq, worldTime); }
    }

    public boolean hasAerialCoverage(int targetId, int excludeBotId, long worldTime) {
        synchronized (combatCoordinator) { return combatCoordinator.hasAerialCoverage(targetId, excludeBotId, worldTime); }
    }

    public void releaseTarget(int botId, int targetId) {
        synchronized (combatCoordinator) { combatCoordinator.releaseTarget(botId, targetId); }
    }

    public boolean tryClaimVengeanceSlam(int botId, int targetId, boolean allowMultiSlam, long worldTime, long ttlTicks) {
        return alerts.tryClaimVengeanceSlam(botId, targetId, allowMultiSlam, worldTime, ttlTicks);
    }

    public boolean isVengeanceSlamClaimedByOther(int botId, int targetId, long worldTime) {
        return alerts.isVengeanceSlamClaimedByOther(botId, targetId, worldTime);
    }

    public void releaseVengeanceSlam(int botId, int targetId) { alerts.releaseVengeanceSlam(botId, targetId); }

    public void reportPriorityTarget(int reporterBotId, int targetId, double weightMultiplier, long worldTime, long ttlTicks) {
        alerts.reportPriorityTarget(reporterBotId, targetId, weightMultiplier, worldTime, ttlTicks);
    }

    public double getPriorityMultiplier(int targetId, long worldTime) { return alerts.getPriorityMultiplier(targetId, worldTime); }

    public double getAssignedFlankAngleRad(int botId, int targetId, long worldTime) {
        return getAssignedFlankAngleRad(botId, targetId, CombatDomain.GROUND, worldTime);
    }

    public double getAssignedFlankAngleRad(int botId, int targetId, CombatDomain domain, long worldTime) {
        synchronized (combatCoordinator) { return combatCoordinator.getAssignedFlankAngleRad(botId, targetId, domain, worldTime); }
    }

    public double getAssignedRangedAngleRad(int botId, int targetId, long worldTime) {
        synchronized (combatCoordinator) { return combatCoordinator.getAssignedRangedAngleRad(botId, targetId, worldTime); }
    }

    public boolean getAssignedMeleeRankAndTotal(int botId, int targetId, long worldTime, int[] outRankAndTotal) {
        return getAssignedMeleeRankAndTotal(botId, targetId, CombatDomain.GROUND, worldTime, outRankAndTotal);
    }

    public boolean getAssignedMeleeRankAndTotal(int botId, int targetId, CombatDomain domain, long worldTime, int[] outRankAndTotal) {
        synchronized (combatCoordinator) { return combatCoordinator.getAssignedMeleeRankAndTotal(botId, targetId, domain, worldTime, outRankAndTotal); }
    }

    public <T> T getOrComputeThreatProfile(int targetId, long worldTime, long ttlTicks, Supplier<T> computer) {
        return alerts.getOrComputeThreatProfile(targetId, worldTime, ttlTicks, computer);
    }

    public static int[] computeSquadWorkerIndex(int selfEntityId, List<Integer> activePeerIds) {
        if (activePeerIds == null || activePeerIds.isEmpty()) {
            return new int[] {0, 1};
        }
        List<Integer> sorted = new ArrayList<>(activePeerIds.size() + 1);
        sorted.add(selfEntityId);
        for (Integer peerId : activePeerIds) {
            if (peerId != null && peerId != selfEntityId && !sorted.contains(peerId)) {
                sorted.add(peerId);
            }
        }
        Collections.sort(sorted);
        return new int[] {Math.max(0, sorted.indexOf(selfEntityId)), sorted.size()};
    }

    public void claimBuildSpace(int builderId, BlockPos pos, long worldTime, long ttlTicks) {
        buildClaims.claim(builderId, pos, worldTime, ttlTicks);
    }

    public boolean tryClaimBuildSpace(int builderId, BlockPos pos, double radiusSq, long worldTime, long ttlTicks) {
        return buildClaims.tryClaim(builderId, pos, radiusSq, worldTime, ttlTicks);
    }

    public void releaseBuildSpace(int builderId) { buildClaims.release(builderId); }

    public boolean isPositionClaimedByOther(int botId, BlockPos pos, double radiusSq, long worldTime) {
        return buildClaims.isPositionClaimedByOther(botId, pos, radiusSq, worldTime);
    }

    public boolean isBuilderClaiming(int builderId, long worldTime) { return buildClaims.isBuilderClaiming(builderId, worldTime); }

    public boolean computeYieldVector(int botId, double botX, double botY, double botZ, double radiusSq, long worldTime, double[] outVec) {
        return buildClaims.computeYieldVector(botId, botX, botY, botZ, radiusSq, worldTime, outVec);
    }

    public RouteProtectionRegistry getRouteProtection() { return routeProtection; }

    public BuilderElection getBuilderElection() { return builderElection; }

    public boolean isRouteCriticalForOther(int actingBotId, BlockPos pos, int padding, long worldTime) {
        return routeProtection.isProtectedForOther(actingBotId, pos, padding, worldTime);
    }

    public record BlockReservation(int ownerEntityId, long expiresAtTick, double claimerDistSq, boolean activelyBreaking) {}

    public record BuildSpaceClaim(int builderEntityId, BlockPos pos, long claimedAtTick, long expiresAtTick) {}

    public record HazardZoneAlert(int hazardEntityId, double posX, double posY, double posZ, double dirX, double dirZ, double radius, long expiresAtTick) {
        public HazardZoneAlert(int hazardEntityId, double posX, double posZ, double dirX, double dirZ, double radius, long expiresAtTick) {
            this(hazardEntityId, posX, Double.NaN, posZ, dirX, dirZ, radius, expiresAtTick);
        }
    }

    public enum ExchangeStage { APPROACHING, DROPPED }

    public record ItemExchangeOffer(int giverEntityId, int receiverEntityId, ExchangeStage stage, BlockPos dropPos, long droppedAtTick, long expiresAtTick) {}

    public record ReviveAlert(int reviverEntityId, int downedEntityId, BlockPos pos, double distSq, long expiresAtTick) {
        public ReviveAlert(int reviverEntityId, int downedEntityId, BlockPos pos, long expiresAtTick) {
            this(reviverEntityId, downedEntityId, pos, 0.0D, expiresAtTick);
        }
    }
}
