package com.x4yi.automata.movement.construction;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.CellClassifier;
import com.x4yi.automata.movement.GroundEdgeGuard;
import com.x4yi.automata.movement.HumanMovementController;
import com.x4yi.automata.movement.MotorController;
import com.x4yi.automata.movement.TerrainBreaker;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathResult;

public final class StairRoutine {

    private static final double SELF_CLEAR_STEP_DIST = 0.65D;

    private final double[] escapeScratch = new double[2];
    private long activeStepPacked = Long.MIN_VALUE;
    private int attempts;
    private int entityBlockWaitTicks;
    private int claimWaitTicks;
    private boolean sneakRequested;

    public void reset() {
        activeStepPacked = Long.MIN_VALUE;
        attempts = 0;
        entityBlockWaitTicks = 0;
        claimWaitTicks = 0;
        sneakRequested = false;
    }

    public boolean isSneakRequested() {
        return sneakRequested;
    }

    public PillarRoutine.StepOutcome tick(
            WorldServer world,
            EntityAutomaton bot,
            HumanMovementController movement,
            MotorController motor,
            PlacementExecutor executor,
            ConstructionSession session,
            BridgeRoutine bridgeRoutine,
            PathResult path,
            int stepIdx,
            int stepX,
            int stepY,
            int stepZ) {
        sneakRequested = false;
        BlockPos stepSupport = new BlockPos(stepX, stepY - 1, stepZ);
        long packed = PackedPos.pack(stepX, stepY, stepZ);
        if (packed != activeStepPacked) {
            activeStepPacked = packed;
            attempts = 0;
            entityBlockWaitTicks = 0;
            claimWaitTicks = 0;
        }

        if (CellClassifier.isSolidSupport(world, stepSupport)) {
            BuildYieldService.releaseBuildClaim(bot);
            reset();
            return PillarRoutine.StepOutcome.CONTINUE_MOVING;
        }

        BlockPos headroom = new BlockPos(stepX, stepY + 1, stepZ);
        if (!CellClassifier.isPassable(world, headroom)) {
            if (!bot.getTaskConfig().isAllowBreakThrough()) {
                BuildYieldService.releaseBuildClaim(bot);
                reset();
                return PillarRoutine.StepOutcome.ABORT_BLOCKED;
            }
            if (!TerrainBreaker.tryClearSingleBlock(world, bot, movement, headroom)) {
                if (++attempts >= AutomataConfig.constructionMaxRetries * 10) {
                    BuildYieldService.releaseBuildClaim(bot);
                    reset();
                    return PillarRoutine.StepOutcome.ABORT_BLOCKED;
                }
                return PillarRoutine.StepOutcome.HOLD_POSITION;
            }
            attempts = 0;
        }

        BlockPos baseSupport = stepSupport.down();
        if (!CellClassifier.isSolidSupport(world, baseSupport)) {
            PillarRoutine.StepOutcome baseOutcome = bridgeRoutine.tick(
                    world, bot, movement, executor, session, path, stepIdx,
                    stepX, stepY - 1, stepZ);
            sneakRequested = bridgeRoutine.isSneakRequested();
            if (baseOutcome == PillarRoutine.StepOutcome.ABORT_BLOCKED) {
                reset();
                return PillarRoutine.StepOutcome.ABORT_BLOCKED;
            }
            return PillarRoutine.StepOutcome.HOLD_POSITION;
        }

        sneakRequested = true;
        if (!BuildYieldService.tryAcquireBuildClaim(bot, stepSupport, world.getTotalWorldTime())) {
            halt(bot);
            if (++claimWaitTicks > AutomataConfig.stairEntityWaitTicks) {
                reset();
                return PillarRoutine.StepOutcome.ABORT_BLOCKED;
            }
            return PillarRoutine.StepOutcome.HOLD_POSITION;
        }
        claimWaitTicks = 0;

        AxisAlignedBB botBox = bot.getEntityBoundingBox();
        if (intersectsBlock(botBox, stepX, stepY - 1, stepZ)) {
            double awayX = bot.posX - (stepX + 0.5D);
            double awayZ = bot.posZ - (stepZ + 0.5D);
            if (!GroundEdgeGuard.findSafeLevelDirection(
                    bot, awayX, awayZ, GroundEdgeGuard.SPACING_MAX_DROP_BLOCKS, escapeScratch)) {
                if (stepIdx > 0) {
                    long prev = path.getStep(stepIdx - 1);
                    escapeScratch[0] = (PackedPos.unpackX(prev) + 0.5D) - bot.posX;
                    escapeScratch[1] = (PackedPos.unpackZ(prev) + 0.5D) - bot.posZ;
                } else {
                    BuildYieldService.releaseBuildClaim(bot);
                    reset();
                    return PillarRoutine.StepOutcome.ABORT_BLOCKED;
                }
            }
            bot.setSprinting(false);
            motor.applyDirectionalMovement(
                    bot,
                    bot.posX + escapeScratch[0] * SELF_CLEAR_STEP_DIST,
                    bot.posZ + escapeScratch[1] * SELF_CLEAR_STEP_DIST,
                    null,
                    true);
            if (++entityBlockWaitTicks > AutomataConfig.stairEntityWaitTicks) {
                BuildYieldService.releaseBuildClaim(bot);
                reset();
                return PillarRoutine.StepOutcome.ABORT_BLOCKED;
            }
            return PillarRoutine.StepOutcome.HOLD_POSITION;
        }

        halt(bot);
        PlaceFailReason result = executor.execute(
                world, bot, movement, stepSupport, baseSupport, EnumFacing.UP, true, false);
        if (result == PlaceFailReason.NONE && CellClassifier.isSolidSupport(world, stepSupport)) {
            session.recordPlacedScaffold(stepSupport, true);
            BuildYieldService.releaseBuildClaim(bot);
            reset();
            return PillarRoutine.StepOutcome.CONTINUE_MOVING;
        }
        if (result == PlaceFailReason.NO_BLOCKS || result == PlaceFailReason.CLAIM_DENIED) {
            BuildYieldService.releaseBuildClaim(bot);
            reset();
            return PillarRoutine.StepOutcome.ABORT_BLOCKED;
        }
        if (result == PlaceFailReason.ENTITY_BLOCKING) {
            if (++entityBlockWaitTicks > AutomataConfig.stairEntityWaitTicks) {
                BuildYieldService.releaseBuildClaim(bot);
                reset();
                return PillarRoutine.StepOutcome.ABORT_BLOCKED;
            }
            return PillarRoutine.StepOutcome.HOLD_POSITION;
        }
        entityBlockWaitTicks = 0;
        if (result != PlaceFailReason.COOLDOWN) {
            attempts++;
            if (attempts >= AutomataConfig.constructionMaxRetries) {
                BuildYieldService.releaseBuildClaim(bot);
                reset();
                return PillarRoutine.StepOutcome.ABORT_BLOCKED;
            }
        }
        return PillarRoutine.StepOutcome.HOLD_POSITION;
    }

    private static boolean intersectsBlock(AxisAlignedBB box, int bx, int by, int bz) {
        return box != null
                && box.maxX > bx && box.minX < (bx + 1.0D)
                && box.maxY > by && box.minY < (by + 1.0D)
                && box.maxZ > bz && box.minZ < (bz + 1.0D);
    }

    private static void halt(EntityAutomaton bot) {
        bot.motionX *= 0.2D;
        bot.motionZ *= 0.2D;
        bot.setMoveForward(0.0F);
        bot.setMoveStrafing(0.0F);
        bot.setSprinting(false);
    }
}
