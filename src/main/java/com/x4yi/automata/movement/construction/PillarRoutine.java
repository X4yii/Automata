package com.x4yi.automata.movement.construction;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.ai.WorldEntitySpatialIndex;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.CameraController;
import com.x4yi.automata.movement.CellClassifier;
import com.x4yi.automata.movement.HumanMovementController;
import com.x4yi.automata.movement.MotorController;
import com.x4yi.automata.movement.TerrainBreaker;
import com.x4yi.automata.navigation.PackedPos;

public final class PillarRoutine {

    public enum StepOutcome {
        CONTINUE_MOVING,
        HOLD_POSITION,
        ABORT_BLOCKED
    }

    private final List<EntityLivingBase> entityQueryScratch = new ArrayList<>(8);
    private long activeTargetPacked = Long.MIN_VALUE;
    private boolean wasAirborne;
    private int failedJumps;
    private int waitTicks;
    private int claimWaitTicks;
    private int pillarLevel;
    private BlockPos pendingPlatformPos;
    private BlockPos pendingPlatformAnchor;
    private EnumFacing pendingPlatformFace;
    private int platformAttempts;

    public void reset() {
        entityQueryScratch.clear();
        activeTargetPacked = Long.MIN_VALUE;
        wasAirborne = false;
        failedJumps = 0;
        waitTicks = 0;
        claimWaitTicks = 0;
        pillarLevel = 0;
        pendingPlatformPos = null;
        pendingPlatformAnchor = null;
        pendingPlatformFace = null;
        platformAttempts = 0;
    }

    public StepOutcome tick(
            WorldServer world,
            EntityAutomaton bot,
            HumanMovementController movement,
            MotorController motor,
            PlacementExecutor executor,
            ConstructionSession session,
            int stepX,
            int stepY,
            int stepZ,
            int followerCount) {
        if (pendingPlatformPos != null) {
            if (!world.isBlockLoaded(pendingPlatformPos)
                    || CellClassifier.isSolidSupport(world, pendingPlatformPos)
                    || !world.getBlockState(pendingPlatformPos).getMaterial().isReplaceable()
                    || platformAttempts >= 3) {
                pendingPlatformPos = null;
                pendingPlatformAnchor = null;
                pendingPlatformFace = null;
                platformAttempts = 0;
            } else {
                haltHorizontal(bot);
                PlaceFailReason sideRes = executor.execute(
                        world, bot, movement, pendingPlatformPos, pendingPlatformAnchor, pendingPlatformFace, true, false);
                if (sideRes == PlaceFailReason.NONE && CellClassifier.isSolidSupport(world, pendingPlatformPos)) {
                    session.recordPlacedScaffold(pendingPlatformPos, false);
                    pendingPlatformPos = null;
                    pendingPlatformAnchor = null;
                    pendingPlatformFace = null;
                    platformAttempts = 0;
                } else if (sideRes != PlaceFailReason.COOLDOWN) {
                    platformAttempts++;
                }
                if (pendingPlatformPos != null) {
                    return StepOutcome.HOLD_POSITION;
                }
            }
        }

        BlockPos support = new BlockPos(stepX, stepY - 1, stepZ);
        long supportPacked = PackedPos.pack(support.getX(), support.getY(), support.getZ());
        if (supportPacked != activeTargetPacked) {
            activeTargetPacked = supportPacked;
            wasAirborne = false;
            failedJumps = 0;
            waitTicks = 0;
            claimWaitTicks = 0;
        }

        if (CellClassifier.isSolidSupport(world, support)) {
            BuildYieldService.releaseBuildClaim(bot);
            activeTargetPacked = Long.MIN_VALUE;
            wasAirborne = false;
            failedJumps = 0;
            waitTicks = 0;
            return StepOutcome.CONTINUE_MOVING;
        }

        long now = world.getTotalWorldTime();
        if (!BuildYieldService.tryAcquireBuildClaim(bot, support, now)) {
            haltHorizontal(bot);
            if (++claimWaitTicks > 40) {
                reset();
                return StepOutcome.ABORT_BLOCKED;
            }
            return StepOutcome.HOLD_POSITION;
        }
        claimWaitTicks = 0;

        BlockPos ceiling = new BlockPos(stepX, stepY + 1, stepZ);
        if (!CellClassifier.isPassable(world, ceiling)) {
            if (!TerrainBreaker.tryClearSingleBlock(world, bot, movement, ceiling)) {
                return StepOutcome.HOLD_POSITION;
            }
        }

        double centerX = stepX + 0.5D;
        double centerZ = stepZ + 0.5D;
        double dx = centerX - bot.posX;
        double dz = centerZ - bot.posZ;
        if (bot.onGround && needsCentering(dx, dz)) {
            bot.setSprinting(false);
            bot.motionX *= 0.5D;
            bot.motionZ *= 0.5D;
            motor.applyDirectionalMovement(bot, centerX, centerZ, null, false);
            return StepOutcome.HOLD_POSITION;
        }

        haltHorizontal(bot);
        movement.setActionLookLock(4);
        CameraController.snapLook(bot, bot.rotationYaw, 89.0F);

        if (bot.onGround) {
            if (wasAirborne) {
                wasAirborne = false;
                failedJumps++;
                if (failedJumps >= AutomataConfig.constructionMaxRetries) {
                    BuildYieldService.releaseBuildClaim(bot);
                    reset();
                    return StepOutcome.ABORT_BLOCKED;
                }
            }
            if (!EquipmentSelector.hasBuildingBlocks(bot)) {
                executor.getTelemetry().recordFailure(supportPacked, PlaceFailReason.NO_BLOCKS, bot, now);
                BuildYieldService.releaseBuildClaim(bot);
                reset();
                return StepOutcome.ABORT_BLOCKED;
            }
            boolean entityInside = isEntityBlockingCell(world, bot, support);
            if (entityInside) {
                executor.getTelemetry().recordFailure(supportPacked, PlaceFailReason.ENTITY_BLOCKING, bot, now);
                if (++waitTicks > AutomataConfig.stairEntityWaitTicks) {
                    BuildYieldService.releaseBuildClaim(bot);
                    reset();
                    return StepOutcome.ABORT_BLOCKED;
                }
                return StepOutcome.HOLD_POSITION;
            }
            waitTicks = 0;
            if (!executor.isOnCooldown()) {
                bot.getJumpHelper().setJumping();
            }
            return StepOutcome.HOLD_POSITION;
        }

        wasAirborne = true;
        double clearance = PlacementSolver.computeFootprintClearanceBelow(world, bot.getEntityBoundingBox(), 2.0D);
        if (isClearForPillarPlacement(clearance, bot.getEntityBoundingBox().minY, support.getY())) {
            PlaceFailReason result = executor.execute(
                    world, bot, movement, support, support.down(), EnumFacing.UP, false, false);
            if (result == PlaceFailReason.NONE && CellClassifier.isSolidSupport(world, support)) {
                session.recordPlacedScaffold(support, false);
                pillarLevel++;
                if (ScaffoldShapePlanner.shouldPlacePlatformAtLevel(pillarLevel, followerCount)) {
                    EnumFacing side = ScaffoldShapePlanner.computeSpiralPlatformFacing(pillarLevel);
                    pendingPlatformAnchor = support;
                    pendingPlatformFace = side;
                    pendingPlatformPos = support.offset(side);
                    platformAttempts = 0;
                }
                wasAirborne = false;
                failedJumps = 0;
                return StepOutcome.HOLD_POSITION;
            }
            if (result == PlaceFailReason.NO_BLOCKS || result == PlaceFailReason.CLAIM_DENIED) {
                BuildYieldService.releaseBuildClaim(bot);
                reset();
                return StepOutcome.ABORT_BLOCKED;
            }
            if (result == PlaceFailReason.ENTITY_BLOCKING && ++waitTicks > AutomataConfig.stairEntityWaitTicks) {
                BuildYieldService.releaseBuildClaim(bot);
                reset();
                return StepOutcome.ABORT_BLOCKED;
            }
        }
        return StepOutcome.HOLD_POSITION;
    }

    private boolean isEntityBlockingCell(WorldServer world, EntityAutomaton self, BlockPos cell) {
        int bx = cell.getX();
        int by = cell.getY();
        int bz = cell.getZ();
        try {
            WorldEntitySpatialIndex.queryLiving(world, bx + 0.5D, by + 0.5D, bz + 0.5D, 1.5D, 1.5D, entityQueryScratch);
            for (int i = 0, n = entityQueryScratch.size(); i < n; i++) {
                EntityLivingBase ent = entityQueryScratch.get(i);
                if (ent == null || ent == self || !ent.isEntityAlive()) {
                    continue;
                }
                AxisAlignedBB box = ent.getEntityBoundingBox();
                if (box != null
                        && box.maxX > bx && box.minX < (bx + 1.0D)
                        && box.maxY > by && box.minY < (by + 1.0D)
                        && box.maxZ > bz && box.minZ < (bz + 1.0D)) {
                    return true;
                }
            }
            return false;
        } finally {
            entityQueryScratch.clear();
        }
    }

    public static boolean isClearForPillarPlacement(double clearanceBelow, double botMinY, int targetBlockY) {
        double requiredClearance = 1.0D + AutomataConfig.pillarClearanceEpsilon;
        return clearanceBelow >= requiredClearance || botMinY >= targetBlockY + 1.0D;
    }

    public static boolean needsCentering(double dx, double dz) {
        double tol = AutomataConfig.pillarCenterTolerance;
        return Math.abs(dx) > tol || Math.abs(dz) > tol;
    }

    private static void haltHorizontal(EntityAutomaton bot) {
        bot.motionX = 0.0D;
        bot.motionZ = 0.0D;
        bot.setMoveForward(0.0F);
        bot.setMoveStrafing(0.0F);
        bot.setSprinting(false);
    }
}
