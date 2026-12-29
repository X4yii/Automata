package com.x4yi.automata.ai.jobs;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fluids.BlockFluidBase;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.entity.EntityAutomaton;

final class ExcavationLiquidHelper {

    private static final long LIQUID_SCAN_COOLDOWN_TICKS = 10L;
    private static final int MAX_SEAL_ATTEMPTS = 3;

    private long nextLiquidScanTick;
    private long lastSealLiquidPacked = Long.MIN_VALUE;
    private int sealLiquidAttempts;

    void reset() {
        nextLiquidScanTick = 0L;
        lastSealLiquidPacked = Long.MIN_VALUE;
        sealLiquidAttempts = 0;
    }

    boolean trySealLiquidInBounds(
            AutomatonAIContext ctx,
            WorldServer world,
            EntityAutomaton bot,
            JobBlockSupport.AreaBounds bounds,
            AreaBlacklistTracker blacklist,
            LongOpenHashSet placedSupportBlocks,
            long now) {
        if (now < nextLiquidScanTick || !EquipmentSelector.hasBuildingBlocks(bot)) {
            return false;
        }
        BlockPos liquid = findSealableSourceLiquid(bot, world, bounds, blacklist, now);
        if (liquid == null) {
            nextLiquidScanTick = now + LIQUID_SCAN_COOLDOWN_TICKS;
            return false;
        }
        if (bot.getDistanceSqToCenter(liquid) <= JobBlockSupport.INTERACT_REACH_SQ) {
            ctx.stopNavigation();
            long liquidPacked = liquid.toLong();
            if (ctx.getMovement().sealLiquidAt(world, liquid)) {
                placedSupportBlocks.add(liquidPacked);
                sealLiquidAttempts = 0;
                lastSealLiquidPacked = Long.MIN_VALUE;
            } else {
                sealLiquidAttempts = liquidPacked == lastSealLiquidPacked ? sealLiquidAttempts + 1 : 1;
                lastSealLiquidPacked = liquidPacked;
                if (sealLiquidAttempts >= MAX_SEAL_ATTEMPTS || !ctx.getMovement().isActionLookLocked()) {
                    blacklist.blacklist(liquid, now);
                    sealLiquidAttempts = 0;
                    lastSealLiquidPacked = Long.MIN_VALUE;
                }
            }
            return true;
        }
        BlockPos stand = JobBlockSupport.findNearestStandingSpot(world, liquid);
        if (stand != null && !ctx.isGoalOnCooldown(stand, now)) {
            if (!ctx.hasPendingPath() && !ctx.getMovement().hasActivePath()) {
                ctx.requestPathTo(stand, false);
            }
            return true;
        }
        blacklist.blacklist(liquid, now);
        return false;
    }

    static boolean isSourceLiquid(IBlockState state) {
        if (!state.getMaterial().isLiquid()) {
            return false;
        }
        if (state.getPropertyKeys().contains(BlockLiquid.LEVEL) && state.getValue(BlockLiquid.LEVEL) == 0) {
            return true;
        }
        return state.getPropertyKeys().contains(BlockFluidBase.LEVEL)
                && state.getValue(BlockFluidBase.LEVEL) == 0;
    }

    static boolean trySealAdjacentSourceLiquid(
            AutomatonAIContext ctx,
            WorldServer world,
            EntityAutomaton bot,
            BlockPos target,
            AreaBlacklistTracker blacklist,
            LongOpenHashSet placedSupportBlocks,
            long now) {
        if (!EquipmentSelector.hasBuildingBlocks(bot)) {
            return false;
        }
        BlockPos adjLiquid = findAdjacentSourceLiquid(world, target, blacklist, now);
        if (adjLiquid != null
                && bot.getDistanceSqToCenter(adjLiquid) <= JobBlockSupport.INTERACT_REACH_SQ
                && ctx.getMovement().sealLiquidAt(world, adjLiquid)) {
            placedSupportBlocks.add(adjLiquid.toLong());
            return true;
        }
        return false;
    }

    @Nullable
    static BlockPos findAdjacentSourceLiquid(
            WorldServer world, BlockPos center, AreaBlacklistTracker blacklist, long now) {
        for (EnumFacing facing : EnumFacing.VALUES) {
            BlockPos adj = center.offset(facing);
            if (!blacklist.isBlacklisted(adj, now)
                    && world.isBlockLoaded(adj)
                    && isSourceLiquid(world.getBlockState(adj))) {
                return adj;
            }
        }
        return null;
    }

    @Nullable
    static BlockPos findSealableSourceLiquid(
            EntityAutomaton bot,
            WorldServer world,
            JobBlockSupport.AreaBounds bounds,
            AreaBlacklistTracker blacklist,
            long now) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int y = bounds.maxY(); y >= bounds.minY(); y--) {
            for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                    cursor.setPos(x, y, z);
                    if (blacklist.isBlacklisted(cursor, now)
                            || !world.isBlockLoaded(cursor)
                            || !isSourceLiquid(world.getBlockState(cursor))) {
                        continue;
                    }
                    double d = bot.getDistanceSqToCenter(cursor);
                    if (d < bestDistSq) {
                        bestDistSq = d;
                        best = cursor.toImmutable();
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return null;
    }
}
