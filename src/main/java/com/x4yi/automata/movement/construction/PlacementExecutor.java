package com.x4yi.automata.movement.construction;

import javax.annotation.Nullable;

import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.CameraController;
import com.x4yi.automata.movement.CellClassifier;
import com.x4yi.automata.movement.HumanMovementController;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.WorldCacheManager;
import com.x4yi.automata.world.FakePlayerService;

public final class PlacementExecutor {

    private final PlacementTelemetry telemetry = new PlacementTelemetry();
    private int cooldownTicks;
    private long lastPlacedBlockPacked = Long.MIN_VALUE;

    public void tickCooldown() {
        if (cooldownTicks > 0) {
            cooldownTicks--;
        }
    }

    public boolean isOnCooldown() {
        return cooldownTicks > 0;
    }

    public long consumeLastPlacedBlock() {
        long val = lastPlacedBlockPacked;
        lastPlacedBlockPacked = Long.MIN_VALUE;
        return val;
    }

    public PlacementTelemetry getTelemetry() {
        return telemetry;
    }

    public PlaceFailReason execute(
            WorldServer world,
            EntityAutomaton bot,
            HumanMovementController movement,
            BlockPos targetPos,
            @Nullable BlockPos preferredSupport,
            @Nullable EnumFacing preferredClickFace,
            boolean bridgeMode,
            boolean lavaRescue) {
        long packed = PackedPos.pack(targetPos.getX(), targetPos.getY(), targetPos.getZ());
        long now = world.getTotalWorldTime();

        if (!lavaRescue && cooldownTicks > 0) {
            return PlaceFailReason.COOLDOWN;
        }
        if (!EquipmentSelector.equipBuildingBlock(bot)) {
            telemetry.recordFailure(packed, PlaceFailReason.NO_BLOCKS, bot, now);
            return PlaceFailReason.NO_BLOCKS;
        }

        PlacementSolver.SolveResult solved = PlacementSolver.solve(
                world, bot, targetPos, preferredSupport, preferredClickFace, bridgeMode, lavaRescue);
        if (!solved.isOk()) {
            if (solved.failReason() == PlaceFailReason.NONE) {
                telemetry.recordSuccess(packed);
                return PlaceFailReason.NONE;
            }
            telemetry.recordFailure(packed, solved.failReason(), bot, now);
            return solved.failReason();
        }

        PlacementSolver.PlacementPlan plan = solved.plan();
        Vec3d eyes = new Vec3d(bot.posX, bot.posY + bot.getEyeHeight(), bot.posZ);
        float desiredYaw = PlacementSolver.computeDesiredYaw(eyes, plan.hitVec(), bot.rotationYaw);
        float desiredPitch = PlacementSolver.computeDesiredPitch(eyes, plan.hitVec());
        movement.setActionLookLock(4);
        CameraController.snapLook(bot, desiredYaw, desiredPitch);

        if (!lavaRescue && !PlacementSolver.isAimedAt(bot, eyes, plan.hitVec())) {
            telemetry.recordFailure(packed, PlaceFailReason.NOT_AIMED, bot, now);
            return PlaceFailReason.NOT_AIMED;
        }

        net.minecraft.block.state.IBlockState clearedReplaceable = null;
        if (!world.isAirBlock(targetPos)) {
            net.minecraft.block.state.IBlockState existing = world.getBlockState(targetPos);
            if (!existing.getMaterial().isLiquid() && existing.getBlock().isReplaceable(world, targetPos)) {
                clearedReplaceable = existing;
                world.setBlockToAir(targetPos);
            }
        }

        boolean prevSneak = bot.isSneaking();
        bot.setSneaking(true);
        bot.swingArm(EnumHand.MAIN_HAND);
        boolean ignoreSelfCollision = lavaRescue || bot.isInWater();
        EnumActionResult res = FakePlayerService.tryUseItemOnBlock(
                world,
                bot,
                EnumHand.MAIN_HAND,
                plan.supportNeighbor(),
                plan.clickFace(),
                plan.hitX(),
                plan.hitY(),
                plan.hitZ(),
                ignoreSelfCollision);
        if (!bridgeMode && !prevSneak) {
            bot.setSneaking(false);
        }

        if (res != EnumActionResult.SUCCESS) {
            if (clearedReplaceable != null && world.isAirBlock(targetPos)) {
                world.setBlockState(targetPos, clearedReplaceable, 3);
            }
            telemetry.recordFailure(packed, PlaceFailReason.USE_REJECTED, bot, now);
            return PlaceFailReason.USE_REJECTED;
        }
        if (!CellClassifier.isSolidSupport(world, targetPos)) {
            if (clearedReplaceable != null && world.isAirBlock(targetPos)) {
                world.setBlockState(targetPos, clearedReplaceable, 3);
            }
            telemetry.recordFailure(packed, PlaceFailReason.NOT_SOLID_AFTER, bot, now);
            return PlaceFailReason.NOT_SOLID_AFTER;
        }

        WorldCacheManager.invalidateBlock(world, targetPos, false);
        cooldownTicks = Math.max(1, AutomataConfig.constructionPlaceCooldownTicks);
        lastPlacedBlockPacked = targetPos.toLong();
        telemetry.recordSuccess(packed);
        return PlaceFailReason.NONE;
    }
}
