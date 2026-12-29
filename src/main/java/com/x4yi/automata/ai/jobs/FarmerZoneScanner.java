package com.x4yi.automata.ai.jobs;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import net.minecraft.block.Block;
import net.minecraft.block.BlockCrops;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.entity.EntityAutomaton;

final class FarmerZoneScanner {

    private static final double UNHYDRATED_PENALTY_DIST_SQ = 64.0D;
    private static final int HYDRATION_RADIUS = 4;

    static final class FarmScanResult {
        @Nullable BlockPos matureCrop;
        double matureDistSq = Double.MAX_VALUE;
        @Nullable BlockPos emptyFarmland;
        double emptyFarmlandDistSq = Double.MAX_VALUE;
        @Nullable BlockPos tillableSoil;
        double tillableDistSq = Double.MAX_VALUE;
        @Nullable BlockPos growableCrop;
        double growableDistSq = Double.MAX_VALUE;

        boolean hasAnyWork() {
            return matureCrop != null || emptyFarmland != null || growableCrop != null || tillableSoil != null;
        }
    }

    private FarmerZoneScanner() {}

    static FarmScanResult scanFarmZone(
            AutomatonAIContext ctx,
            JobBlockSupport.AreaBounds bounds,
            AreaBlacklistTracker blacklistTracker,
            long now,
            boolean checkEmptyFarmland,
            boolean checkGrowableCrop) {
        EntityAutomaton bot = ctx.getAutomaton();
        WorldServer world = ctx.getWorld();
        FarmScanResult result = new FarmScanResult();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        LongOpenHashSet waterCache = null;

        for (int y = bounds.minY(); y <= bounds.maxY(); y++) {
            for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                    cursor.setPos(x, y, z);
                    if (!world.isBlockLoaded(cursor) || blacklistTracker.isBlacklisted(cursor, now)) {
                        continue;
                    }
                    if (JobReservationHelper.isBlockedByOther(ctx, cursor, now, false)) {
                        continue;
                    }
                    IBlockState state = world.getBlockState(cursor);
                    Block block = state.getBlock();
                    double distSq = bot.getDistanceSqToCenter(cursor);

                    if (FarmerFieldPlanner.isMatureCrop(world, cursor, state)) {
                        if (distSq < result.matureDistSq) {
                            if (!ClaimProtectionCompat.canModifyBlock(world, bot, cursor)) {
                                blacklistTracker.blacklist(cursor, now);
                                continue;
                            }
                            result.matureDistSq = distSq;
                            result.matureCrop = cursor.toImmutable();
                        }
                        continue;
                    }

                    if (checkEmptyFarmland
                            && FarmerFieldPlanner.isPlantableSoil(world, cursor)
                            && world.isAirBlock(cursor.up())) {
                        if (block == Blocks.SOUL_SAND) {
                            if (distSq < result.emptyFarmlandDistSq) {
                                if (!ClaimProtectionCompat.canModifyBlock(world, bot, cursor)) {
                                    blacklistTracker.blacklist(cursor, now);
                                    continue;
                                }
                                result.emptyFarmlandDistSq = distSq;
                                result.emptyFarmland = cursor.toImmutable();
                            }
                        } else {
                            if (waterCache == null) {
                                waterCache = collectNearbyWaterPositions(world, bounds);
                            }
                            double effectiveDistSq = hasHydrationInSet(waterCache, x, y, z)
                                    ? distSq
                                    : distSq + UNHYDRATED_PENALTY_DIST_SQ;
                            if (effectiveDistSq < result.emptyFarmlandDistSq) {
                                if (!ClaimProtectionCompat.canModifyBlock(world, bot, cursor)) {
                                    blacklistTracker.blacklist(cursor, now);
                                    continue;
                                }
                                result.emptyFarmlandDistSq = effectiveDistSq;
                                result.emptyFarmland = cursor.toImmutable();
                            }
                        }
                        continue;
                    }

                    if ((block == Blocks.DIRT || block == Blocks.GRASS)
                            && (world.isAirBlock(cursor.up()) || FarmerFieldPlanner.isClearableFoliage(world, cursor.up()))) {
                        if (waterCache == null) {
                            waterCache = collectNearbyWaterPositions(world, bounds);
                        }
                        double effectiveDistSq = hasHydrationInSet(waterCache, x, y, z)
                                ? distSq
                                : distSq + UNHYDRATED_PENALTY_DIST_SQ;
                        if (effectiveDistSq < result.tillableDistSq) {
                            if (!ClaimProtectionCompat.canModifyBlock(world, bot, cursor)) {
                                blacklistTracker.blacklist(cursor, now);
                                continue;
                            }
                            result.tillableDistSq = effectiveDistSq;
                            result.tillableSoil = cursor.toImmutable();
                        }
                        continue;
                    }

                    if (checkGrowableCrop
                            && block instanceof BlockCrops crops
                            && !crops.isMaxAge(state)
                            && distSq < result.growableDistSq) {
                        if (!ClaimProtectionCompat.canModifyBlock(world, bot, cursor)) {
                            blacklistTracker.blacklist(cursor, now);
                            continue;
                        }
                        result.growableDistSq = distSq;
                        result.growableCrop = cursor.toImmutable();
                    }
                }
            }
        }
        return result;
    }

    private static LongOpenHashSet collectNearbyWaterPositions(WorldServer world, JobBlockSupport.AreaBounds bounds) {
        LongOpenHashSet waterPositions = new LongOpenHashSet();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int minX = bounds.minX() - HYDRATION_RADIUS;
        int maxX = bounds.maxX() + HYDRATION_RADIUS;
        int minY = bounds.minY();
        int maxY = bounds.maxY() + 1;
        int minZ = bounds.minZ() - HYDRATION_RADIUS;
        int maxZ = bounds.maxZ() + HYDRATION_RADIUS;
        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    cursor.setPos(x, y, z);
                    if (world.isBlockLoaded(cursor) && world.getBlockState(cursor).getMaterial() == Material.WATER) {
                        waterPositions.add(cursor.toLong());
                    }
                }
            }
        }
        return waterPositions;
    }

    private static boolean hasHydrationInSet(LongOpenHashSet waterPositions, int x, int y, int z) {
        if (waterPositions.isEmpty()) {
            return false;
        }
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int dy = 0; dy <= 1; dy++) {
            for (int dx = -HYDRATION_RADIUS; dx <= HYDRATION_RADIUS; dx++) {
                for (int dz = -HYDRATION_RADIUS; dz <= HYDRATION_RADIUS; dz++) {
                    if (waterPositions.contains(probe.setPos(x + dx, y + dy, z + dz).toLong())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
