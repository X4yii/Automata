package com.x4yi.automata.movement.construction;

import java.util.List;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.CellClassifier;
import com.x4yi.automata.movement.HumanMovementController;
import com.x4yi.automata.movement.TerrainBreaker;
import com.x4yi.automata.navigation.PackedPos;

public final class ReclaimRoutine {

    private static final int MAX_TRAIL_SIZE = 32;
    private static final double RECLAIM_REACH_SQ = 16.0D;
    private static final double SAFE_DROP_PICKUP_REACH_SQ = 12.25D;

    private final long[] trail = new long[MAX_TRAIL_SIZE];
    private int trailCount;
    private boolean bridgeTrail;
    private boolean reclaimingActive;
    private int reclaimTicks;

    public void recordPlaced(BlockPos pos, boolean isBridge) {
        if (bridgeTrail != isBridge) {
            trailCount = 0;
            bridgeTrail = isBridge;
        }
        long packed = PackedPos.pack(pos.getX(), pos.getY(), pos.getZ());
        for (int i = 0; i < trailCount; i++) {
            if (trail[i] == packed) {
                return;
            }
        }
        if (trailCount >= MAX_TRAIL_SIZE) {
            System.arraycopy(trail, 1, trail, 0, MAX_TRAIL_SIZE - 1);
            trailCount = MAX_TRAIL_SIZE - 1;
        }
        trail[trailCount++] = packed;
    }

    public void clear() {
        trailCount = 0;
        reclaimingActive = false;
        reclaimTicks = 0;
    }

    public boolean isReclaimingActive() {
        return reclaimingActive;
    }

    public boolean hasPendingTrail() {
        return trailCount > 0;
    }

    public boolean tickBehindBridge(
            WorldServer world,
            EntityAutomaton bot,
            HumanMovementController movement,
            ConstructionIntent intent) {
        if (!bridgeTrail || trailCount <= 1) {
            reclaimingActive = false;
            return false;
        }
        if (!isSafeToReclaim(bot)) {
            clear();
            return false;
        }
        boolean shared = BuildYieldService.isTrailSharedWithSquad(world, bot, trail, trailCount);
        int remaining = EquipmentSelector.countScaffoldBlocks(bot);
        ScaffoldDisposition disposition = ScaffoldPolicy.resolve(intent, shared, remaining);
        if (disposition != ScaffoldDisposition.RECLAIM_BEHIND) {
            reclaimingActive = false;
            if (shared) {
                clear();
            }
            return false;
        }

        int batchSize = Math.max(2, AutomataConfig.scaffoldReclaimBatchSize);
        if (!reclaimingActive && trailCount < batchSize + 1) {
            return false;
        }
        reclaimingActive = true;
        if (++reclaimTicks > 120) {
            reclaimingActive = false;
            reclaimTicks = 0;
            return false;
        }

        AxisAlignedBB supportGuardBox = bot.getEntityBoundingBox().grow(0.06D, 0.0D, 0.06D);
        while (trailCount > 1) {
            long oldest = trail[0];
            BlockPos target = new BlockPos(PackedPos.unpackX(oldest), PackedPos.unpackY(oldest), PackedPos.unpackZ(oldest));
            if (isSupportingBotFootprint(supportGuardBox, target)) {
                reclaimingActive = false;
                reclaimTicks = 0;
                return false;
            }
            if (!world.isBlockLoaded(target) || !CellClassifier.isSolidSupport(world, target)) {
                removeFirst();
                continue;
            }
            if (TerrainBreaker.hasUnsafeBreakNeighbor(world, target)
                    || TerrainBreaker.isRouteCriticalProtected(bot, target, world.getTotalWorldTime())) {
                clear();
                return false;
            }
            double distSq = bot.getDistanceSq(target.getX() + 0.5D, target.getY() + 0.5D, target.getZ() + 0.5D);
            if (distSq > RECLAIM_REACH_SQ) {
                removeFirst();
                continue;
            }
            bot.setSprinting(false);
            bot.motionX *= 0.2D;
            bot.motionZ *= 0.2D;
            bot.setMoveForward(0.0F);
            bot.setMoveStrafing(0.0F);
            if (TerrainBreaker.tryClearSingleBlock(world, bot, movement, target)) {
                removeFirst();
                collectSafeBridgeDrops(world, bot, bot.posY);
            }
            return true;
        }

        reclaimingActive = false;
        reclaimTicks = 0;
        return false;
    }

    public boolean tickAfterComplete(
            WorldServer world,
            EntityAutomaton bot,
            HumanMovementController movement,
            ConstructionIntent intent) {
        if (bridgeTrail || trailCount <= 0) {
            reclaimingActive = false;
            return false;
        }
        if (!isSafeToReclaim(bot)) {
            clear();
            return false;
        }
        boolean shared = BuildYieldService.isTrailSharedWithSquad(world, bot, trail, trailCount);
        int remaining = EquipmentSelector.countScaffoldBlocks(bot);
        ScaffoldDisposition disposition = ScaffoldPolicy.resolve(intent, shared, remaining);
        if (disposition != ScaffoldDisposition.RECLAIM_AFTER) {
            clear();
            return false;
        }
        if (++reclaimTicks > 160) {
            clear();
            return false;
        }

        AxisAlignedBB supportGuardBox = bot.getEntityBoundingBox().grow(0.06D, 0.0D, 0.06D);
        while (trailCount > 0) {
            long topPacked = trail[trailCount - 1];
            BlockPos target = new BlockPos(PackedPos.unpackX(topPacked), PackedPos.unpackY(topPacked), PackedPos.unpackZ(topPacked));
            if (!world.isBlockLoaded(target) || !CellClassifier.isSolidSupport(world, target)) {
                trailCount--;
                continue;
            }
            if (TerrainBreaker.hasUnsafeBreakNeighbor(world, target)
                    || TerrainBreaker.isRouteCriticalProtected(bot, target, world.getTotalWorldTime())) {
                clear();
                return false;
            }
            double distSq = bot.getDistanceSq(target.getX() + 0.5D, target.getY() + 0.5D, target.getZ() + 0.5D);
            if (distSq > RECLAIM_REACH_SQ) {
                trailCount--;
                continue;
            }
            if (isSupportingBotFootprint(supportGuardBox, target) && !isSafeDropBelow(world, target)) {
                clear();
                return false;
            }
            reclaimingActive = true;
            bot.setSprinting(false);
            bot.motionX *= 0.2D;
            bot.motionZ *= 0.2D;
            bot.setMoveForward(0.0F);
            bot.setMoveStrafing(0.0F);
            if (TerrainBreaker.tryClearSingleBlock(world, bot, movement, target)) {
                trailCount--;
                collectSafeBridgeDrops(world, bot, bot.posY);
            }
            return true;
        }

        clear();
        return false;
    }

    public static boolean isSupportingBotFootprint(AxisAlignedBB botBox, BlockPos blockPos) {
        AxisAlignedBB supportTop = new AxisAlignedBB(
                blockPos.getX(),
                blockPos.getY(),
                blockPos.getZ(),
                blockPos.getX() + 1.0D,
                blockPos.getY() + 1.25D,
                blockPos.getZ() + 1.0D);
        return botBox.intersects(supportTop);
    }

    private static boolean isSafeDropBelow(WorldServer world, BlockPos pos) {
        for (int dy = 1; dy <= 3; dy++) {
            BlockPos below = pos.down(dy);
            if (!world.isBlockLoaded(below)) {
                return false;
            }
            if (CellClassifier.isSolidSupport(world, below)) {
                return true;
            }
        }
        return false;
    }

    private static void collectSafeBridgeDrops(WorldServer world, EntityAutomaton bot, double surfaceY) {
        AxisAlignedBB scan = bot.getEntityBoundingBox().grow(3.5D, 1.5D, 3.5D);
        List<EntityItem> items = world.getEntitiesWithinAABB(EntityItem.class, scan);
        for (int i = 0; i < items.size(); i++) {
            EntityItem item = items.get(i);
            if (item == null || item.isDead || item.getItem().isEmpty()) {
                continue;
            }
            if (!ScaffoldPolicy.isValidScaffoldBlock(item.getItem())) {
                continue;
            }
            if (!ScaffoldPolicy.isItemElevationSafe(item.posY, surfaceY, AutomataConfig.scaffoldReclaimMaxItemDrop)) {
                continue;
            }
            if (bot.getDistanceSq(item) <= SAFE_DROP_PICKUP_REACH_SQ) {
                bot.tryPickupItem(item);
            }
        }
    }

    private void removeFirst() {
        if (trailCount <= 1) {
            trailCount = 0;
            return;
        }
        System.arraycopy(trail, 1, trail, 0, trailCount - 1);
        trailCount--;
    }

    private static boolean isSafeToReclaim(EntityAutomaton bot) {
        if (bot.isBurning() || bot.isInWater() || bot.isInLava() || bot.isDowned()) {
            return false;
        }
        if (bot.getHealth() < bot.getMaxHealth() * 0.5F || bot.getHunger() < 8.0F) {
            return false;
        }
        if (bot.getAttackTarget() != null) {
            return false;
        }
        return bot.getBrain() == null
                || bot.getBrain().getContext() == null
                || !bot.getBrain().getContext().isInActiveCombat();
    }
}
