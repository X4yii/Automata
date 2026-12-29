package com.x4yi.automata.ai.jobs;

import java.util.ArrayDeque;
import java.util.Deque;

import javax.annotation.Nullable;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.AutomatonTaskConfig;
import com.x4yi.automata.ai.IAutomatonJob;
import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.IAutomatonContext;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.CellClassifier;
import com.x4yi.automata.movement.HazardBlockClassifier;

public class RoamJob implements IAutomatonJob {

    private static final double ZONE_SCAN_RADIUS = 28.0D;
    private static final double ZONE_ENGAGE_MARGIN = 12.0D;
    private static final double ZONE_RETURN_MARGIN = 2.0D;
    private static final double WAYPOINT_ARRIVE_SQ = 6.25D;
    private static final double RECENT_WAYPOINT_MIN_DIST_SQ = 25.0D;
    private static final int RECENT_WAYPOINT_CAPACITY = 6;
    private static final int PATROL_SECTORS = 4;
    private static final int WAYPOINT_ATTEMPTS = 14;
    private static final int RECENT_RELAX_ATTEMPT = 8;
    private static final int WORLD_MAX_Y = 254;
    private static final int VERTICAL_DROP_SLACK = 4;
    private static final long COMBAT_COMMIT_WINDOW_TICKS = 40L;
    private static final long PATROL_PAUSE_BASE_TICKS = 40L;
    private static final int PATROL_PAUSE_JITTER_TICKS = 41;
    private static final long PATROL_RETRY_TICKS = 30L;
    private static final long OBSERVE_LOOK_INTERVAL_TICKS = 25L;
    private static final float OBSERVE_YAW_RANGE_DEG = 140.0F;

    private final AreaBlacklistTracker failedWaypoints = new AreaBlacklistTracker();
    private final Deque<BlockPos> recentWaypoints = new ArrayDeque<>();

    @Nullable
    private BlockPos currentWaypoint;
    private long nextPatrolTick = -1L;
    private long nextObserveLookTick = -1L;
    private int patrolSectorIndex;

    @Override
    public ResourceLocation getJobId() {
        return AutomatonBuiltInJobs.ROAM;
    }

    @Override
    public boolean hasCommittedWork(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        return ctx.getCombatTacticsState().activeTargetId >= 0
                || (ctx.getWorldTime() - ctx.getCombatTacticsState().lastEngagedTick <= COMBAT_COMMIT_WINDOW_TICKS)
                || ctx.getAutomaton().getRevengeTarget() != null;
    }

    @Override
    public void tick(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        EntityAutomaton bot = ctx.getAutomaton();
        AutomatonTaskConfig cfg = ctx.getTaskConfig();

        if (!canRoam(cfg)) {
            currentWaypoint = null;
            CombatJobSupport.clearCombatLeash(ctx);
            CombatJobSupport.clearActiveTarget(ctx, bot);
            bot.getChunkLoader().setExtraWorkChunk(null);
            if (ctx.getMovement().hasActivePath()) {
                ctx.stopNavigation();
            }
            return;
        }

        BlockPos p1 = cfg.getPos1();
        BlockPos p2 = cfg.getPos2();
        int minX = Math.min(p1.getX(), p2.getX());
        int maxX = Math.max(p1.getX(), p2.getX());
        int minY = Math.min(p1.getY(), p2.getY());
        int maxY = Math.max(p1.getY(), p2.getY());
        int minZ = Math.min(p1.getZ(), p2.getZ());
        int maxZ = Math.max(p1.getZ(), p2.getZ());

        BlockPos zoneCenter = new BlockPos((minX + maxX) >> 1, (minY + maxY) >> 1, (minZ + maxZ) >> 1);
        double zoneRadius = Math.hypot((maxX - minX) * 0.5D, (maxZ - minZ) * 0.5D) + ZONE_ENGAGE_MARGIN;
        CombatJobSupport.setCombatLeash(ctx, zoneCenter, zoneRadius);

        EntityLivingBase target = CombatJobSupport.findNearestTarget(
                ctx,
                bot.getPosition(),
                ZONE_SCAN_RADIUS,
                candidate -> EntityRelationClassifier.isHostileCandidate(candidate, bot)
                        && isWithinZoneMargin(candidate.posX, candidate.posZ, minX, maxX, minZ, maxZ, ZONE_ENGAGE_MARGIN));
        if (target != null) {
            currentWaypoint = null;
            bot.getChunkLoader().setExtraWorkChunk(target.getPosition());
            CombatJobSupport.engageTarget(ctx, target, false);
            return;
        }

        CombatJobSupport.clearActiveTarget(ctx, bot);
        CombatJobSupport.cancelBowDraw(ctx);
        if (CombatJobSupport.tryRecoverOwnedThrownWeapons(ctx, bot)) {
            return;
        }

        long now = ctx.getWorldTime();
        if (currentWaypoint != null && ctx.getMovement().getLastStuckGoal() != Long.MIN_VALUE) {
            ctx.getMovement().clearLastStuckGoal();
            failedWaypoints.blacklist(currentWaypoint, now);
            currentWaypoint = null;
        }

        if (ctx.getMovement().hasActivePath() || ctx.hasPendingPath()) {
            if (currentWaypoint != null) {
                bot.getChunkLoader().setExtraWorkChunk(currentWaypoint);
            }
            return;
        }

        if (!isWithinZoneMargin(bot.posX, bot.posZ, minX, maxX, minZ, maxZ, ZONE_RETURN_MARGIN)) {
            bot.getChunkLoader().setExtraWorkChunk(zoneCenter);
            BlockPos entry = pickGroundWaypoint(ctx.getWorld(), bot, minX, maxX, minY, maxY, minZ, maxZ, now, false);
            BlockPos returnTarget = entry != null ? entry : zoneCenter;
            if (!ctx.isGoalOnCooldown(returnTarget, now)) {
                currentWaypoint = returnTarget;
                ctx.requestPathTo(returnTarget, false);
                return;
            }
        }

        if (currentWaypoint != null) {
            if (bot.getDistanceSqToCenter(currentWaypoint) <= WAYPOINT_ARRIVE_SQ) {
                rememberWaypoint(currentWaypoint);
                currentWaypoint = null;
                nextPatrolTick = now + PATROL_PAUSE_BASE_TICKS + bot.getRNG().nextInt(PATROL_PAUSE_JITTER_TICKS);
                return;
            }
            failedWaypoints.blacklist(currentWaypoint, now);
            currentWaypoint = null;
            nextPatrolTick = now + PATROL_RETRY_TICKS;
            return;
        }

        if (now < nextPatrolTick) {
            if (now >= nextObserveLookTick) {
                nextObserveLookTick = now + OBSERVE_LOOK_INTERVAL_TICKS;
                float yaw = (bot.getRNG().nextFloat() - 0.5F) * OBSERVE_YAW_RANGE_DEG;
                bot.rotationYawHead = bot.rotationYaw + yaw;
            }
            return;
        }

        if (maxX == minX && maxZ == minZ && bot.getDistanceSqToCenter(zoneCenter) <= WAYPOINT_ARRIVE_SQ) {
            nextPatrolTick = now + PATROL_PAUSE_BASE_TICKS;
            return;
        }

        com.x4yi.automata.coordination.SquadSectorAllocator.SectorBounds sector =
                com.x4yi.automata.coordination.SquadSectorAllocator.allocateForContext(ctx, cfg.getJobId(), minX, maxX, minZ, maxZ);
        BlockPos next = pickGroundWaypoint(
                ctx.getWorld(), bot, sector.minX(), sector.maxX(), minY, maxY, sector.minZ(), sector.maxZ(), now, true);
        if (next == null && !sector.isFullZone(minX, maxX, minZ, maxZ)) {
            next = pickGroundWaypoint(ctx.getWorld(), bot, minX, maxX, minY, maxY, minZ, maxZ, now, true);
        }
        if (next != null && !ctx.isGoalOnCooldown(next, now)) {
            currentWaypoint = next;
            patrolSectorIndex = (patrolSectorIndex + 1) % PATROL_SECTORS;
            bot.getChunkLoader().setExtraWorkChunk(next);
            ctx.requestPathTo(next, false);
        } else {
            nextPatrolTick = now + PATROL_RETRY_TICKS;
        }
    }

    @Override
    public void onStop(IAutomatonContext publicCtx) {
        currentWaypoint = null;
        nextPatrolTick = -1L;
        nextObserveLookTick = -1L;
        recentWaypoints.clear();
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        ctx.getAutomaton().getChunkLoader().setExtraWorkChunk(null);
    }

    static boolean canRoam(@Nullable AutomatonTaskConfig cfg) {
        return cfg != null && cfg.getPos1() != null && cfg.getPos2() != null;
    }

    static boolean isWithinZoneMargin(
            double x, double z, int minX, int maxX, int minZ, int maxZ, double margin) {
        return x >= (minX - margin)
                && x <= (maxX + 1 + margin)
                && z >= (minZ - margin)
                && z <= (maxZ + 1 + margin);
    }

    private void rememberWaypoint(BlockPos pos) {
        recentWaypoints.addLast(pos.toImmutable());
        while (recentWaypoints.size() > RECENT_WAYPOINT_CAPACITY) {
            recentWaypoints.pollFirst();
        }
    }

    private boolean isNearRecentWaypoint(BlockPos candidate) {
        for (BlockPos recent : recentWaypoints) {
            if (recent.distanceSq(candidate) < RECENT_WAYPOINT_MIN_DIST_SQ) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private BlockPos pickGroundWaypoint(
            WorldServer world,
            EntityAutomaton bot,
            int minX,
            int maxX,
            int minY,
            int maxY,
            int minZ,
            int maxZ,
            long now,
            boolean useSectorSweep) {
        int midX = (minX + maxX) >> 1;
        int midZ = (minZ + maxZ) >> 1;
        int sMinX = useSectorSweep && (patrolSectorIndex & 1) == 1 ? midX : minX;
        int sMaxX = useSectorSweep && (patrolSectorIndex & 1) == 0 ? midX : maxX;
        int sMinZ = useSectorSweep && (patrolSectorIndex & 2) == 2 ? midZ : minZ;
        int sMaxZ = useSectorSweep && (patrolSectorIndex & 2) == 0 ? midZ : maxZ;

        int spanX = Math.max(1, sMaxX - sMinX + 1);
        int spanZ = Math.max(1, sMaxZ - sMinZ + 1);
        int refY = Math.max(minY, Math.min(maxY, (int) Math.floor(bot.posY)));
        int verticalCap = Math.max(maxY, refY + Math.max(1, AutomataConfig.roamMaxHeightAboveGround));
        int maxHeight = Math.min(WORLD_MAX_Y, verticalCap);
        int minHeight = Math.max(1, minY - VERTICAL_DROP_SLACK);

        for (int attempt = 0; attempt < WAYPOINT_ATTEMPTS; attempt++) {
            int x = sMinX + bot.getRNG().nextInt(spanX);
            int z = sMinZ + bot.getRNG().nextInt(spanZ);
            BlockPos found = findGroundCellNearY(world, x, z, refY, minHeight, maxHeight);
            if (found != null
                    && !failedWaypoints.isBlacklisted(found, now)
                    && (!useSectorSweep || attempt >= RECENT_RELAX_ATTEMPT || !isNearRecentWaypoint(found))) {
                return found;
            }
        }
        return null;
    }

    @Nullable
    static BlockPos findGroundCellNearY(
            WorldServer world, int x, int z, int refY, int minY, int maxY) {
        int maxDelta = Math.max(maxY - refY, refY - minY);
        for (int delta = 0; delta <= maxDelta; delta++) {
            int[] ys = delta == 0 ? new int[] { refY } : new int[] { refY + delta, refY - delta };
            for (int y : ys) {
                if (y < minY || y > maxY) {
                    continue;
                }
                BlockPos pos = new BlockPos(x, y, z);
                if (!world.isBlockLoaded(pos)) {
                    continue;
                }
                BlockPos below = pos.down();
                IBlockState belowState = world.getBlockState(below);
                if (belowState.getMaterial() == Material.LEAVES
                        || HazardBlockClassifier.isDamagingContactBlock(world, below, belowState)) {
                    continue;
                }
                if (CellClassifier.isSolidSupport(world, below)
                        && CellClassifier.isPassable(world, pos)
                        && CellClassifier.isPassable(world, pos.up())) {
                    return pos;
                }
            }
        }
        return null;
    }
}
