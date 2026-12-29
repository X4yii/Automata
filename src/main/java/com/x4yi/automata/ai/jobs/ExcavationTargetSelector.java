package com.x4yi.automata.ai.jobs;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.coordination.SquadSectorAllocator;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;

final class ExcavationTargetSelector {

    private static final int LOCAL_CLUSTER_RADIUS = 6;
    private static final int PREVIEW_QUEUE_LIMIT = 48;
    private static final double LAYER_PENALTY_WEIGHT = 40.0D;
    private static final double REACH_BONUS = 24.0D;
    private static final double UNDER_FEET_PENALTY = 500.0D;
    private static final double BOT_DIST_WEIGHT = 0.65D;
    private static final double ANCHOR_DIST_WEIGHT = 0.35D;
    private static final double FOOT_SAMPLE_EPSILON = 0.05D;
    private static final double ALLY_SUPPORT_SCAN_RADIUS = 16.0D;
    private static final int MAX_ALLY_SUPPORT_BLOCKS = 64;

    private final BlockPos.MutableBlockPos scratch = new BlockPos.MutableBlockPos();
    private final long[] allySupportScratch = new long[MAX_ALLY_SUPPORT_BLOCKS];

    @Nullable
    BlockPos selectBestTarget(
            AutomatonAIContext ctx,
            JobBlockSupport.AreaBounds bounds,
            AreaBlacklistTracker blacklist,
            LongOpenHashSet placedSupports,
            BlockWorkQueue previewQueue,
            @Nullable BlockPos lastBrokenPos,
            long now) {
        WorldServer world = ctx.getWorld();
        EntityAutomaton bot = ctx.getAutomaton();
        boolean allowScaffold = ctx.getTaskConfig().isAllowScaffolding();
        BlockPos anchor = lastBrokenPos != null ? lastBrokenPos : bot.getPosition();
        SquadSectorAllocator.SectorBounds sector = SquadSectorAllocator.allocateForContext(
                ctx, ctx.getTaskConfig().getJobId(), bounds.minX(), bounds.maxX(), bounds.minZ(), bounds.maxZ());
        boolean hasSubSector = !sector.isFullZone(bounds.minX(), bounds.maxX(), bounds.minZ(), bounds.maxZ());
        int allySupportCount = collectNearbyAllySupports(ctx, bot);

        for (int layerY = bounds.maxY(); layerY >= bounds.minY(); layerY--) {
            boolean protectSupports = !placedSupports.isEmpty()
                    && hasNonSupportInLayer(world, bounds, layerY, placedSupports);
            BlockPos chosen = hasSubSector
                    ? findBestInBoxWithCluster(ctx, world, bot, blacklist, placedSupports, protectSupports, false,
                            sector.minX(), sector.maxX(), layerY, sector.minZ(), sector.maxZ(), anchor, allySupportCount, now)
                    : null;
            if (chosen == null) {
                chosen = findBestInBoxWithCluster(ctx, world, bot, blacklist, placedSupports, protectSupports, false,
                        bounds.minX(), bounds.maxX(), layerY, bounds.minZ(), bounds.maxZ(), anchor, allySupportCount, now);
            }
            if (chosen == null && allowScaffold) {
                if (hasSubSector) {
                    chosen = findBestInBoxWithCluster(ctx, world, bot, blacklist, placedSupports, protectSupports, true,
                            sector.minX(), sector.maxX(), layerY, sector.minZ(), sector.maxZ(), anchor, allySupportCount, now);
                }
                if (chosen == null) {
                    chosen = findBestInBoxWithCluster(ctx, world, bot, blacklist, placedSupports, protectSupports, true,
                            bounds.minX(), bounds.maxX(), layerY, bounds.minZ(), bounds.maxZ(), anchor, allySupportCount, now);
                }
            }
            if (chosen != null && JobReservationHelper.tryReserveApproaching(ctx, chosen)) {
                populatePreviewQueue(ctx, world, bounds, blacklist, previewQueue, chosen, layerY, now);
                return chosen;
            }
        }
        previewQueue.clear();
        return null;
    }

    @Nullable
    private BlockPos findBestInBoxWithCluster(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot, AreaBlacklistTracker blacklist,
            LongOpenHashSet placedSupports, boolean protectSupports, boolean allowScaffold,
            int boxMinX, int boxMaxX, int layerY, int boxMinZ, int boxMaxZ, BlockPos anchor, int allySupportCount, long now) {
        BlockPos local = findBestInSubBox(ctx, world, bot, blacklist, placedSupports, protectSupports, allowScaffold,
                Math.max(boxMinX, anchor.getX() - LOCAL_CLUSTER_RADIUS), Math.min(boxMaxX, anchor.getX() + LOCAL_CLUSTER_RADIUS),
                layerY, Math.max(boxMinZ, anchor.getZ() - LOCAL_CLUSTER_RADIUS), Math.min(boxMaxZ, anchor.getZ() + LOCAL_CLUSTER_RADIUS),
                anchor, allySupportCount, now);
        return local != null ? local : findBestInSubBox(ctx, world, bot, blacklist, placedSupports, protectSupports, allowScaffold,
                boxMinX, boxMaxX, layerY, boxMinZ, boxMaxZ, anchor, allySupportCount, now);
    }

    @Nullable
    private BlockPos findBestInSubBox(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot, AreaBlacklistTracker blacklist,
            LongOpenHashSet placedSupports, boolean protectSupports, boolean allowScaffold,
            int minX, int maxX, int layerY, int minZ, int maxZ, BlockPos anchor, int allySupportCount, long now) {
        BlockPos underFeet = bot.getPosition().down();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                scratch.setPos(x, layerY, z);
                boolean canInteractNow = JobBlockSupport.isWithinReachDistance(bot, scratch)
                        && JobBlockSupport.isWithinReach(bot, scratch);
                if (!isCandidateEligible(
                        ctx, world, bot, blacklist, placedSupports, protectSupports, allowScaffold, scratch, canInteractNow, now)) {
                    continue;
                }
                double score = scoreCandidate(bot.posX, bot.posY, bot.posZ, anchor, x, layerY, z, layerY, canInteractNow);
                if (x == underFeet.getX() && layerY == underFeet.getY() && z == underFeet.getZ()) {
                    score += UNDER_FEET_PENALTY;
                }
                if (allySupportCount > 0 && containsPacked(allySupportScratch, allySupportCount, PackedPos.pack(x, layerY, z))) {
                    score += AutomataConfig.allyUnderFeetPenalty;
                }
                if (score < bestScore) {
                    bestScore = score;
                    best = scratch.toImmutable();
                }
            }
        }
        return best;
    }

    static double scoreCandidate(
            double botX, double botY, double botZ, BlockPos anchor,
            int candX, int candY, int candZ, int topLayerY, boolean canInteractNow) {
        double dxBot = (candX + 0.5D) - botX;
        double dyBot = (candY + 0.5D) - botY;
        double dzBot = (candZ + 0.5D) - botZ;
        double horizSq = dxBot * dxBot + dzBot * dzBot;
        double vertCost = dyBot >= 0.0D
                ? dyBot * dyBot * AutomataConfig.excavationUpwardCostWeight
                : dyBot * dyBot * AutomataConfig.excavationDownwardCostWeight;
        double distBotCost = horizSq + vertCost;
        double dxAnc = candX - anchor.getX();
        double dzAnc = candZ - anchor.getZ();
        double distAncSq = dxAnc * dxAnc + dzAnc * dzAnc;
        double layerPenalty = Math.max(0, topLayerY - candY) * LAYER_PENALTY_WEIGHT;
        double reachBonus = canInteractNow ? -REACH_BONUS : 0.0D;
        return distBotCost * BOT_DIST_WEIGHT + distAncSq * ANCHOR_DIST_WEIGHT + layerPenalty + reachBonus;
    }

    private int collectNearbyAllySupports(AutomatonAIContext ctx, EntityAutomaton bot) {
        if (!ctx.getTaskConfig().isSquadCooperation()) {
            return 0;
        }
        List<EntityLivingBase> nearby = ctx.getNearbyFriendlies(ALLY_SUPPORT_SCAN_RADIUS);
        int count = 0;
        for (int i = 0, n = nearby.size(); i < n && count < allySupportScratch.length; i++) {
            EntityLivingBase ent = nearby.get(i);
            if (!(ent instanceof EntityAutomaton ally)
                    || ally == bot
                    || !ally.isEntityAlive()
                    || !bot.isAlliedWith(ally)) {
                continue;
            }
            count = collectAllyFootprint(ally.getEntityBoundingBox(), allySupportScratch, count);
        }
        return count;
    }

    static int collectAllyFootprint(@Nullable AxisAlignedBB aabb, long[] outPacked, int offset) {
        if (aabb == null || outPacked == null || offset >= outPacked.length) {
            return offset;
        }
        int minX = MathHelper.floor(aabb.minX);
        int maxX = MathHelper.floor(aabb.maxX);
        int minZ = MathHelper.floor(aabb.minZ);
        int maxZ = MathHelper.floor(aabb.maxZ);
        int footY = MathHelper.floor(aabb.minY - FOOT_SAMPLE_EPSILON);
        int count = offset;
        for (int bx = minX; bx <= maxX && count < outPacked.length; bx++) {
            for (int bz = minZ; bz <= maxZ && count < outPacked.length; bz++) {
                long packed = PackedPos.pack(bx, footY, bz);
                if (!containsPacked(outPacked, count, packed)) {
                    outPacked[count++] = packed;
                }
            }
        }
        return count;
    }

    private static boolean containsPacked(long[] arr, int count, long packed) {
        for (int i = 0; i < count; i++) {
            if (arr[i] == packed) {
                return true;
            }
        }
        return false;
    }

    private void populatePreviewQueue(
            AutomatonAIContext ctx, WorldServer world, JobBlockSupport.AreaBounds bounds,
            AreaBlacklistTracker blacklist, BlockWorkQueue previewQueue, BlockPos chosen, int layerY, long now) {
        previewQueue.clear();
        List<BlockPos> nearby = new ArrayList<>();
        int minX = Math.max(bounds.minX(), chosen.getX() - LOCAL_CLUSTER_RADIUS);
        int maxX = Math.min(bounds.maxX(), chosen.getX() + LOCAL_CLUSTER_RADIUS);
        int minZ = Math.max(bounds.minZ(), chosen.getZ() - LOCAL_CLUSTER_RADIUS);
        int maxZ = Math.min(bounds.maxZ(), chosen.getZ() + LOCAL_CLUSTER_RADIUS);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                scratch.setPos(x, layerY, z);
                if (!scratch.equals(chosen)
                        && !blacklist.isBlacklisted(scratch, now)
                        && isBreakableBlock(world, scratch)
                        && !JobReservationHelper.isBlockedByOther(ctx, scratch, now, false)) {
                    nearby.add(scratch.toImmutable());
                }
            }
        }
        nearby.sort(Comparator.comparingDouble(p -> p.distanceSq(chosen)));
        int limit = Math.min(PREVIEW_QUEUE_LIMIT, nearby.size());
        for (int i = 0; i < limit; i++) {
            BlockPos p = nearby.get(i);
            previewQueue.append(PackedPos.pack(p.getX(), p.getY(), p.getZ()));
        }
    }

    private static boolean isCandidateEligible(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot, AreaBlacklistTracker blacklist,
            LongOpenHashSet placedSupports, boolean protectSupports, boolean allowScaffold, BlockPos pos, boolean canInteractNow, long now) {
        boolean blocked = ctx.getTaskConfig().isSquadCooperation()
                && ctx.getBlackboard().isReservedByOther(bot.getEntityId(), pos, bot.getDistanceSqToCenter(pos), canInteractNow, now);
        if (!world.isBlockLoaded(pos) || blacklist.isBlacklisted(pos, now) || !isBreakableBlock(world, pos)
                || blocked || !ClaimProtectionCompat.canModifyBlock(world, bot, pos)) {
            return false;
        }
        if (protectSupports && isSupportBlockProtected(bot.getPosition(), pos, placedSupports)) {
            return false;
        }
        return canInteractNow
                || JobBlockSupport.findNearestStandingSpot(world, pos) != null
                || (allowScaffold && JobBlockSupport.findScaffoldApproachSpot(world, bot, pos) != null);
    }

    static boolean isBreakableBlock(WorldServer world, BlockPos pos) {
        if (!world.isBlockLoaded(pos) || world.isAirBlock(pos)) {
            return false;
        }
        IBlockState state = world.getBlockState(pos);
        if (state.getMaterial().isLiquid()
                || JobBlockSupport.isBlockBlacklisted(state)
                || JobBlockSupport.isTorchBlock(world, pos, state)
                || JobBlockSupport.isBaseDependentBlock(world, pos, state)) {
            return false;
        }
        return state.getBlockHardness(world, pos) >= 0.0F;
    }

    static boolean hasAnyBreakableInBounds(WorldServer world, JobBlockSupport.AreaBounds bounds) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int y = bounds.maxY(); y >= bounds.minY(); y--) {
            for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                    cursor.setPos(x, y, z);
                    if (isBreakableBlock(world, cursor)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static boolean isInsideBounds(JobBlockSupport.AreaBounds bounds, BlockPos pos) {
        return pos.getX() >= bounds.minX() && pos.getX() <= bounds.maxX()
                && pos.getY() >= bounds.minY() && pos.getY() <= bounds.maxY()
                && pos.getZ() >= bounds.minZ() && pos.getZ() <= bounds.maxZ();
    }

    static boolean isSupportBlockProtected(BlockPos botPos, BlockPos candidate, LongOpenHashSet placedSupports) {
        return placedSupports.contains(candidate.toLong())
                || (candidate.getX() == botPos.getX() && candidate.getZ() == botPos.getZ() && candidate.getY() == botPos.getY() - 1);
    }

    private static boolean hasNonSupportInLayer(
            WorldServer world, JobBlockSupport.AreaBounds bounds, int layerY, LongOpenHashSet placedSupports) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                cursor.setPos(x, layerY, z);
                if (!placedSupports.contains(cursor.toLong()) && isBreakableBlock(world, cursor)) {
                    return true;
                }
            }
        }
        return false;
    }
}
