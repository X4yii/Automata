package com.x4yi.automata.ai;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.AxisAlignedBB;

import com.x4yi.automata.ai.jobs.EntityRelationClassifier;
import com.x4yi.automata.ai.jobs.ThreatFieldEvaluator;
import com.x4yi.automata.entity.EntityAutomaton;

final class ContextPerceptionCache {

    private long cachedLivingTick = Long.MIN_VALUE;
    private double cachedLivingRadius;
    private final List<EntityLivingBase> cachedLivingEntities = new ArrayList<>(32);
    private long cachedEntityTick = Long.MIN_VALUE;
    private double cachedEntityRadius;
    private List<Entity> cachedAllEntities = Collections.emptyList();
    private long cachedHazardScanTick = Long.MIN_VALUE;
    private double cachedHazardScanRadius;
    private final List<Entity> cachedHazardEntities = new ArrayList<>(8);
    private long cachedFriendliesTick = Long.MIN_VALUE;
    private double cachedFriendliesRadius;
    private final List<EntityLivingBase> cachedNearbyFriendlies = new ArrayList<>();
    private final Int2LongOpenHashMap visibilityCache = new Int2LongOpenHashMap(32);
    private long cachedPrimaryTargetTick = Long.MIN_VALUE;
    private double cachedPrimaryTargetRadius;
    @Nullable private EntityLivingBase cachedPrimaryTarget;
    private final List<EntityAutomaton> scratchVulnerableAllies = new ArrayList<>(8);
    private final List<EntityAutomaton> scratchHealthyAllies = new ArrayList<>(16);
    @Nullable private ThreatFieldEvaluator.ThreatAssessment cachedThreatAssessment;
    private long cachedThreatTick = Long.MIN_VALUE;
    private long cachedHazardTick = Long.MIN_VALUE;
    private double cachedHazardRadius = -1.0D;
    private boolean cachedExplosiveHazard;

    static boolean isSnapshotReusable(long cachedTick, long currentTick, double cachedRadius, double requestedRadius) {
        return cachedTick == currentTick && cachedRadius >= requestedRadius;
    }

    List<EntityLivingBase> getNearbyLivingEntities(EntityAutomaton bot, long now, double radius) {
        double scanRadius = Math.max(16.0D, Math.min(48.0D, radius));
        double verticalRadius = Math.max(12.0D, Math.min(32.0D, scanRadius));
        if (radius > 48.0D) {
            List<EntityLivingBase> out = new ArrayList<>(32);
            WorldEntitySpatialIndex.queryLiving(
                    bot.world, bot.posX, bot.posY, bot.posZ, radius, Math.min(48.0D, radius), out);
            return out;
        }
        if (!isSnapshotReusable(cachedLivingTick, now, cachedLivingRadius, scanRadius)) {
            WorldEntitySpatialIndex.queryLiving(
                    bot.world, bot.posX, bot.posY, bot.posZ, scanRadius, verticalRadius, cachedLivingEntities);
            cachedLivingTick = now;
            cachedLivingRadius = scanRadius;
        }
        return cachedLivingEntities;
    }

    List<Entity> getNearbyEntities(EntityAutomaton bot, long now, double radius) {
        double scanRadius = Math.max(12.0D, radius);
        double verticalRadius = Math.max(12.0D, Math.min(32.0D, scanRadius));
        if (!isSnapshotReusable(cachedEntityTick, now, cachedEntityRadius, scanRadius)) {
            AxisAlignedBB box = bot.getEntityBoundingBox().grow(scanRadius, verticalRadius, scanRadius);
            cachedAllEntities = bot.world.getEntitiesWithinAABBExcludingEntity(bot, box);
            cachedEntityTick = now;
            cachedEntityRadius = scanRadius;
        }
        return cachedAllEntities;
    }

    List<Entity> getNearbyHazardAndProjectileEntities(EntityAutomaton bot, long now, double radius) {
        double scanRadius = Math.max(12.0D, radius);
        double verticalRadius = Math.max(12.0D, Math.min(32.0D, scanRadius));
        if (!isSnapshotReusable(cachedHazardScanTick, now, cachedHazardScanRadius, scanRadius)) {
            WorldEntitySpatialIndex.queryHazards(
                    bot.world, bot, bot.posX, bot.posY, bot.posZ, scanRadius, verticalRadius, cachedHazardEntities);
            cachedHazardScanTick = now;
            cachedHazardScanRadius = scanRadius;
        }
        return cachedHazardEntities;
    }

    List<EntityLivingBase> getNearbyFriendlies(EntityAutomaton bot, long now, double radius) {
        double scanRadius = Math.max(16.0D, radius);
        if (cachedFriendliesTick == Long.MIN_VALUE
                || now < cachedFriendliesTick
                || now - cachedFriendliesTick >= 10L
                || scanRadius > cachedFriendliesRadius) {
            cachedNearbyFriendlies.clear();
            List<EntityLivingBase> dimFriendlies = WorldEntitySpatialIndex.getFriendlies(bot.world);
            double maxDistSq = scanRadius * scanRadius;
            for (int i = 0, n = dimFriendlies.size(); i < n; i++) {
                EntityLivingBase entity = dimFriendlies.get(i);
                if (entity == bot || !entity.isEntityAlive() || bot.getDistanceSq(entity) > maxDistSq) {
                    continue;
                }
                if (entity instanceof EntityAutomaton ally && ally.isDowned()) {
                    continue;
                }
                if (EntityRelationClassifier.isFriendlyToBot(bot, entity)) {
                    cachedNearbyFriendlies.add(entity);
                }
            }
            cachedFriendliesTick = now;
            cachedFriendliesRadius = scanRadius;
        }
        return cachedNearbyFriendlies;
    }

    int countNearbyAlliedAutomata(EntityAutomaton bot, long now, double radius) {
        List<EntityLivingBase> friendlies = getNearbyFriendlies(bot, now, radius);
        int count = 0;
        double maxDistSq = radius * radius;
        for (int i = 0, n = friendlies.size(); i < n; i++) {
            EntityLivingBase ent = friendlies.get(i);
            if (ent instanceof EntityAutomaton ally
                    && ally != bot
                    && ally.isEntityAlive()
                    && !ally.isDowned()
                    && bot.isAlliedWith(ally)
                    && bot.getDistanceSq(ally) <= maxDistSq) {
                count++;
            }
        }
        return count;
    }

    void computeAllySeparation(EntityAutomaton bot, long now, double minGapBlocks, double[] outXz) {
        outXz[0] = 0.0D;
        outXz[1] = 0.0D;
        if (minGapBlocks <= 0.0D) {
            return;
        }
        List<EntityLivingBase> nearby = getNearbyFriendlies(bot, now, 16.0D);
        if (nearby.isEmpty()) {
            return;
        }
        double selfX = bot.posX;
        double selfY = bot.posY;
        double selfZ = bot.posZ;
        double selfHalfW = bot.width * 0.5D;
        int selfId = bot.getEntityId();
        for (int i = 0, n = nearby.size(); i < n; i++) {
            EntityLivingBase other = nearby.get(i);
            if (!(other instanceof EntityAutomaton ally)
                    || ally == bot
                    || !ally.isEntityAlive()
                    || ally.isDowned()
                    || ally.isFlightActive()
                    || Math.abs(ally.posY - selfY) > 1.8D) {
                continue;
            }
            accumulateSeparationStep(
                    selfX, selfZ, selfHalfW, selfId,
                    ally.posX, ally.posZ, ally.width * 0.5D, ally.getEntityId(),
                    minGapBlocks, outXz);
        }
    }

    static void accumulateSeparationStep(
            double selfX, double selfZ, double selfHalfW, int selfId,
            double otherX, double otherZ, double otherHalfW, int otherId,
            double minGapBlocks, double[] outXz) {
        double minCenterDist = selfHalfW + otherHalfW + minGapBlocks;
        double dx = selfX - otherX;
        double dz = selfZ - otherZ;
        double distSq = dx * dx + dz * dz;
        if (distSq >= minCenterDist * minCenterDist) {
            return;
        }
        if (distSq < 1.0E-6D) {
            double baseAngle = ((selfId ^ otherId) & 7) * (Math.PI * 0.25D);
            double angle = selfId < otherId ? baseAngle : baseAngle + Math.PI;
            outXz[0] += Math.cos(angle);
            outXz[1] += Math.sin(angle);
            return;
        }
        double dist = Math.sqrt(distSq);
        double weight = (minCenterDist - dist) / minCenterDist;
        outXz[0] += (dx / dist) * weight;
        outXz[1] += (dz / dist) * weight;
    }

    boolean canSeeEntityCached(EntityAutomaton bot, long now, EntityLivingBase target) {
        if (target == null || !target.isEntityAlive()) {
            return false;
        }
        int targetId = target.getEntityId();
        long packed = visibilityCache.getOrDefault(targetId, Long.MIN_VALUE);
        if (packed != Long.MIN_VALUE) {
            long cachedTick = packed >> 1;
            if (now >= cachedTick && now - cachedTick < 4L) {
                return (packed & 1L) != 0L;
            }
        }
        if (visibilityCache.size() > 128) {
            visibilityCache.clear();
        }
        boolean visible = bot.canEntityBeSeen(target);
        visibilityCache.put(targetId, (now << 1) | (visible ? 1L : 0L));
        return visible;
    }

    @Nullable
    EntityLivingBase getCachedPrimaryTarget(long worldTime, double radius) {
        if (cachedPrimaryTargetTick == worldTime && cachedPrimaryTargetRadius >= radius) {
            return (cachedPrimaryTarget != null && !cachedPrimaryTarget.isEntityAlive()) ? null : cachedPrimaryTarget;
        }
        return null;
    }

    boolean hasCachedPrimaryTargetForTick(long worldTime, double radius) {
        return cachedPrimaryTargetTick == worldTime && cachedPrimaryTargetRadius >= radius;
    }

    void cachePrimaryTarget(long worldTime, double radius, @Nullable EntityLivingBase target) {
        this.cachedPrimaryTargetTick = worldTime;
        this.cachedPrimaryTargetRadius = radius;
        this.cachedPrimaryTarget = target;
    }

    List<EntityAutomaton> getScratchVulnerableAllies() {
        scratchVulnerableAllies.clear();
        return scratchVulnerableAllies;
    }

    List<EntityAutomaton> getScratchHealthyAllies() {
        scratchHealthyAllies.clear();
        return scratchHealthyAllies;
    }

    ThreatFieldEvaluator.ThreatAssessment getCachedThreatAssessment(AutomatonAIContext ctx, EntityAutomaton bot, long now) {
        if (cachedThreatAssessment != null && now - cachedThreatTick < 4L) {
            return cachedThreatAssessment;
        }
        cachedThreatAssessment = ThreatFieldEvaluator.assessLocalThreats(ctx, bot);
        cachedThreatTick = now;
        return cachedThreatAssessment;
    }

    boolean hasCachedExplosiveHazard(AutomatonAIContext ctx, long now, double radius) {
        if (cachedHazardTick != now || radius > cachedHazardRadius + 0.01D) {
            cachedHazardTick = now;
            cachedHazardRadius = radius;
            cachedExplosiveHazard = ExplosiveHazardDetector.findNearestExplosive(ctx, radius) != null;
        }
        return cachedExplosiveHazard;
    }
}
