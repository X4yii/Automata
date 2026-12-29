package com.x4yi.automata.ai.jobs;

import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.block.material.Material;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.ai.IAutomatonJob;
import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.IAutomatonContext;
import com.x4yi.automata.coordination.SquadSectorAllocator;
import com.x4yi.automata.entity.EntityAutomaton;

public class FarmerJob implements IAutomatonJob {

    private static final long UNREACHABLE_TTL_TICKS = 80L;
    private static final long AREA_PROMPT_INTERVAL_TICKS = 200L;
    private static final long SCAN_INTERVAL_TICKS = 8L;
    private static final long PATROL_BASE_TICKS = 55L;
    private static final int PATROL_JITTER_TICKS = 36;
    private static final int PATROL_ATTEMPTS = 8;
    private static final int DEFAULT_VERTICAL_RADIUS = 2;

    private final AreaBlacklistTracker blacklistTracker = new AreaBlacklistTracker(UNREACHABLE_TTL_TICKS);

    @Nullable private BlockPos cachedTarget;
    private long nextAreaPromptTick;
    private long nextPatrolTick;
    private long nextScanTick;
    @Nullable private FarmerZoneScanner.FarmScanResult cachedScan;

    @Override
    public ResourceLocation getJobId() { return AutomatonBuiltInJobs.FARMER; }

    @Override
    public boolean hasCommittedWork(IAutomatonContext ctx) { return cachedTarget != null; }

    @Override
    public void onStop(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        if (cachedTarget != null) {
            JobBlockSupport.release(ctx, cachedTarget);
            cachedTarget = null;
        }
        blacklistTracker.clear();
        ctx.getAutomaton().clearNeededTool();
    }

    @Override
    public void tick(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        EntityAutomaton bot = ctx.getAutomaton();
        WorldServer world = ctx.getWorld();
        long now = ctx.getWorldTime();

        if (ctx.getTaskConfig().getPos1() == null || ctx.getTaskConfig().getPos2() == null) {
            bot.getChunkLoader().setExtraWorkChunk(null);
            bot.clearNeededTool();
            ctx.stopNavigation();
            promptOwnerForArea(bot, world, now);
            return;
        }

        if (cachedTarget != null && ctx.getMovement().getLastStuckGoal() != Long.MIN_VALUE) {
            ctx.getMovement().clearLastStuckGoal();
            blacklistTracker.blacklist(cachedTarget, now);
            JobBlockSupport.release(ctx, cachedTarget);
            cachedTarget = null;
        }
        JobBlockSupport.AreaBounds bounds = expandFlatFarmBounds(
                JobBlockSupport.resolveBounds(ctx.getTaskConfig(), bot.getPosition(), DEFAULT_VERTICAL_RADIUS));
        boolean hasSeeds = FarmerSeedHelper.hasPlantableSeed(bot.getInventory().getCombinedInventory());
        boolean hasBonemeal = FarmerSeedHelper.hasBoneMeal(bot.getInventory().getCombinedInventory());
        BlockPos matureCrop = cachedTarget != null && isMatureCropValid(ctx, bounds, cachedTarget, now) ? cachedTarget : null;
        if (cachedTarget != null && matureCrop == null) {
            JobBlockSupport.release(ctx, cachedTarget);
            cachedTarget = null;
        }
        FarmerZoneScanner.FarmScanResult scan = null;
        if (matureCrop == null) {
            if (now >= nextScanTick || cachedScan == null) {
                cachedScan = resolveSectorOrFullScan(ctx, bounds, now, hasSeeds, hasBonemeal);
                nextScanTick = now + SCAN_INTERVAL_TICKS;
            }
            scan = cachedScan;
        }
        if (matureCrop == null && scan != null && scan.matureCrop != null && JobBlockSupport.tryReserve(ctx, scan.matureCrop)) {
            matureCrop = scan.matureCrop;
            cachedTarget = matureCrop;
            nextScanTick = 0L;
        }
        if (matureCrop != null) { handleMatureCrop(ctx, world, bot, bounds, matureCrop, now); return; }
        if (hasSeeds && scan != null && scan.emptyFarmland != null && JobBlockSupport.tryReserve(ctx, scan.emptyFarmland)) {
            handleEmptyFarmland(ctx, world, bot, bounds, scan.emptyFarmland, now); return;
        }
        if (scan != null && scan.tillableSoil != null) {
            if (!FarmerSeedHelper.hasHoe(bot)) {
                bot.setNeededTool(EntityAutomaton.NEEDED_TOOL_HOE);
            } else if (JobBlockSupport.tryReserve(ctx, scan.tillableSoil)) {
                handleTillableSoil(ctx, world, bot, scan.tillableSoil, now); return;
            }
        } else {
            bot.clearNeededTool();
        }
        if (hasBonemeal && scan != null && scan.growableCrop != null && JobBlockSupport.tryReserve(ctx, scan.growableCrop)) {
            handleGrowableCrop(ctx, bot, scan.growableCrop, now); return;
        }

        bot.getChunkLoader().setExtraWorkChunk(null);
        patrolFarmArea(ctx, bot, world, bounds, now);
    }

    private FarmerZoneScanner.FarmScanResult resolveSectorOrFullScan(
            AutomatonAIContext ctx,
            JobBlockSupport.AreaBounds bounds,
            long now,
            boolean hasSeeds,
            boolean hasBonemeal) {
        SquadSectorAllocator.SectorBounds sector = SquadSectorAllocator.allocateForContext(
                ctx, ctx.getTaskConfig().getJobId(), bounds.minX(), bounds.maxX(), bounds.minZ(), bounds.maxZ());
        if (!sector.isFullZone(bounds.minX(), bounds.maxX(), bounds.minZ(), bounds.maxZ())) {
            JobBlockSupport.AreaBounds sectorBounds = new JobBlockSupport.AreaBounds(
                    sector.minX(), bounds.minY(), sector.minZ(), sector.maxX(), bounds.maxY(), sector.maxZ());
            FarmerZoneScanner.FarmScanResult sectorScan = FarmerZoneScanner.scanFarmZone(
                    ctx, sectorBounds, blacklistTracker, now, hasSeeds, hasBonemeal);
            if (sectorScan.hasAnyWork()) {
                return sectorScan;
            }
        }
        return FarmerZoneScanner.scanFarmZone(ctx, bounds, blacklistTracker, now, hasSeeds, hasBonemeal);
    }

    private void handleMatureCrop(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot,
            JobBlockSupport.AreaBounds bounds, BlockPos matureCrop, long now) {
        bot.clearNeededTool();
        bot.getChunkLoader().setExtraWorkChunk(matureCrop);
        if (!JobBlockSupport.isWithinReach(bot, matureCrop)) {
            requestReachablePath(ctx, matureCrop, now);
            return;
        }
        ctx.stopNavigation();
        if (FarmerFieldPlanner.tryRightClickHarvestModdedCrop(ctx, world, bot, matureCrop)) {
            cachedTarget = null;
            return;
        }
        if (JobBlockSupport.breakBlockWithBestTool(ctx, matureCrop)) {
            cachedTarget = null;
            BlockPos soil = matureCrop.down();
            if (world.isAirBlock(matureCrop) && FarmerFieldPlanner.isPlantableSoil(world, soil)) {
                FarmerSeedHelper.plantInterleavedSeed(ctx, world, soil, bounds);
            }
        }
    }

    private void handleEmptyFarmland(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot,
            JobBlockSupport.AreaBounds bounds, BlockPos emptyFarmland, long now) {
        bot.clearNeededTool();
        bot.getChunkLoader().setExtraWorkChunk(emptyFarmland);
        if (!JobBlockSupport.isWithinReach(bot, emptyFarmland)) {
            JobBlockSupport.release(ctx, emptyFarmland);
            requestReachablePath(ctx, emptyFarmland.up(), now);
            return;
        }
        ctx.stopNavigation();
        FarmerSeedHelper.plantInterleavedSeed(ctx, world, emptyFarmland, bounds);
        JobBlockSupport.release(ctx, emptyFarmland);
    }

    private void handleTillableSoil(
            AutomatonAIContext ctx, WorldServer world, EntityAutomaton bot, BlockPos tillable, long now) {
        bot.clearNeededTool();
        bot.getChunkLoader().setExtraWorkChunk(tillable);
        if (!JobBlockSupport.isWithinReach(bot, tillable)) {
            JobBlockSupport.release(ctx, tillable);
            requestReachablePath(ctx, tillable.up(), now);
            return;
        }
        ctx.stopNavigation();
        BlockPos above = tillable.up();
        if (!world.isAirBlock(above) && FarmerFieldPlanner.isClearableFoliage(world, above)) {
            JobBlockSupport.breakBlockWithBestTool(ctx, above);
            JobBlockSupport.release(ctx, tillable);
            return;
        }
        JobBlockSupport.useMatchingInventoryItemOnFace(ctx, tillable, EnumFacing.UP, EquipmentSelector::isHoe);
        JobBlockSupport.release(ctx, tillable);
    }

    private void handleGrowableCrop(
            AutomatonAIContext ctx, EntityAutomaton bot, BlockPos growingCrop, long now) {
        bot.getChunkLoader().setExtraWorkChunk(growingCrop);
        if (!JobBlockSupport.isWithinReach(bot, growingCrop)) {
            requestReachablePath(ctx, growingCrop, now);
            return;
        }
        ctx.stopNavigation();
        if (JobBlockSupport.useMatchingInventoryItemOnFace(ctx, growingCrop, EnumFacing.UP, FarmerSeedHelper::isBoneMeal)) {
            JobBlockSupport.release(ctx, growingCrop);
        }
    }

    private void promptOwnerForArea(EntityAutomaton bot, WorldServer world, long now) {
        if (now < nextAreaPromptTick || bot.getOwnerUuid() == null) return;
        nextAreaPromptTick = now + AREA_PROMPT_INTERVAL_TICKS;
        EntityPlayer owner = world.getPlayerEntityByUUID(bot.getOwnerUuid());
        if (owner != null) {
            owner.sendStatusMessage(new TextComponentTranslation("message.automata.farmer_need_area", bot.getEntityId()), true);
        }
    }

    private void patrolFarmArea(
            AutomatonAIContext ctx, EntityAutomaton bot, WorldServer world,
            JobBlockSupport.AreaBounds bounds, long now) {
        if (ctx.getMovement().hasActivePath() || now < nextPatrolTick) {
            return;
        }
        nextPatrolTick = now + PATROL_BASE_TICKS + bot.getRNG().nextInt(PATROL_JITTER_TICKS);
        for (int attempt = 0; attempt < PATROL_ATTEMPTS; attempt++) {
            int tx = bounds.minX() + bot.getRNG().nextInt(Math.max(1, bounds.maxX() - bounds.minX() + 1));
            int tz = bounds.minZ() + bot.getRNG().nextInt(Math.max(1, bounds.maxZ() - bounds.minZ() + 1));
            for (int y = bounds.maxY(); y >= bounds.minY(); y--) {
                BlockPos feet = new BlockPos(tx, y, tz);
                if (world.isBlockLoaded(feet)
                        && !blacklistTracker.isBlacklisted(feet, now)
                        && !ctx.isGoalOnCooldown(feet, now)
                        && world.getBlockState(feet.down()).getMaterial().isSolid()
                        && world.getBlockState(feet.down()).getMaterial() != Material.WATER
                        && world.isAirBlock(feet.up())) {
                    ctx.requestPathTo(feet, false);
                    return;
                }
            }
        }
    }

    private void requestReachablePath(AutomatonAIContext ctx, BlockPos target, long now) {
        if (ctx.isGoalOnCooldown(target, now)) {
            blacklistTracker.blacklist(target, now);
            JobBlockSupport.release(ctx, target);
            if (target.equals(cachedTarget)) {
                cachedTarget = null;
            }
            return;
        }
        ctx.requestPathTo(target, false);
    }

    private boolean isMatureCropValid(AutomatonAIContext ctx, JobBlockSupport.AreaBounds bounds, BlockPos pos, long now) {
        if (pos.getX() < bounds.minX() || pos.getX() > bounds.maxX()
                || pos.getY() < bounds.minY() || pos.getY() > bounds.maxY()
                || pos.getZ() < bounds.minZ() || pos.getZ() > bounds.maxZ()
                || blacklistTracker.isBlacklisted(pos, now)) {
            return false;
        }
        WorldServer world = ctx.getWorld();
        if (!world.isBlockLoaded(pos) || !FarmerFieldPlanner.isMatureCrop(world, pos, world.getBlockState(pos))) {
            return false;
        }
        return !JobReservationHelper.isBlockedByOther(ctx, pos, now, true)
                && JobReservationHelper.tryReserveApproaching(ctx, pos);
    }

    public static int computeRowIndex(int x, int z, int minX, int maxX, int minZ, int maxZ) {
        return FarmerSeedHelper.computeRowIndex(x, z, minX, maxX, minZ, maxZ);
    }
    public static int selectInterleavedSeedIndex(int rowIndex, List<String> distinctKeys, Set<String> neighborCropKeys) {
        return FarmerSeedHelper.selectInterleavedSeedIndex(rowIndex, distinctKeys, neighborCropKeys);
    }
    public static JobBlockSupport.AreaBounds expandFlatFarmBounds(JobBlockSupport.AreaBounds bounds) {
        return (bounds.minY() == bounds.maxY() && bounds.maxY() < 255)
                ? new JobBlockSupport.AreaBounds(bounds.minX(), bounds.minY(), bounds.minZ(), bounds.maxX(), bounds.maxY() + 1, bounds.maxZ())
                : bounds;
    }
    static boolean isFarmSeed(ItemStack stack) { return FarmerSeedHelper.isFarmSeed(stack); }
}
