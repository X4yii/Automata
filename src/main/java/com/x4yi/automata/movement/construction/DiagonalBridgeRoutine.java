package com.x4yi.automata.movement.construction;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.CellClassifier;
import com.x4yi.automata.movement.HumanMovementController;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathResult;

public final class DiagonalBridgeRoutine {

    private boolean sneakRequested;

    public void reset() {
        sneakRequested = false;
    }

    public boolean isSneakRequested() {
        return sneakRequested;
    }

    public PillarRoutine.StepOutcome tick(
            WorldServer world,
            EntityAutomaton bot,
            HumanMovementController movement,
            PlacementExecutor executor,
            ConstructionSession session,
            BridgeRoutine bridgeRoutine,
            PathResult path,
            int stepIdx,
            int stepX,
            int stepY,
            int stepZ) {
        sneakRequested = false;
        BlockPos diagSupport = new BlockPos(stepX, stepY - 1, stepZ);
        if (CellClassifier.isSolidSupport(world, diagSupport)) {
            BuildYieldService.releaseBuildClaim(bot);
            return PillarRoutine.StepOutcome.CONTINUE_MOVING;
        }

        BlockPos fromFeet = resolveAnchorFeet(bot, path, stepIdx);
        BlockPos helperSupport = ScaffoldShapePlanner.chooseCardinalHelperSupport(world, fromFeet, stepX, stepY, stepZ);
        if (helperSupport == null) {
            PillarRoutine.StepOutcome direct = bridgeRoutine.tick(
                    world, bot, movement, executor, session, path, stepIdx, stepX, stepY, stepZ);
            sneakRequested = bridgeRoutine.isSneakRequested();
            return direct;
        }

        if (!CellClassifier.isSolidSupport(world, helperSupport)) {
            PillarRoutine.StepOutcome helperOutcome = bridgeRoutine.tick(
                    world, bot, movement, executor, session, path, stepIdx,
                    helperSupport.getX(), helperSupport.getY() + 1, helperSupport.getZ());
            sneakRequested = bridgeRoutine.isSneakRequested();
            if (helperOutcome == PillarRoutine.StepOutcome.ABORT_BLOCKED) {
                return PillarRoutine.StepOutcome.ABORT_BLOCKED;
            }
            return PillarRoutine.StepOutcome.HOLD_POSITION;
        }

        EnumFacing faceFromHelper = resolveHorizontalFace(helperSupport, diagSupport);
        sneakRequested = true;
        if (!BuildYieldService.tryAcquireBuildClaim(bot, diagSupport, world.getTotalWorldTime())) {
            bot.motionX *= 0.2D;
            bot.motionZ *= 0.2D;
            bot.setMoveForward(0.0F);
            bot.setMoveStrafing(0.0F);
            return PillarRoutine.StepOutcome.HOLD_POSITION;
        }

        PlaceFailReason placed = executor.execute(
                world, bot, movement, diagSupport, helperSupport, faceFromHelper, true, false);
        if (placed == PlaceFailReason.NONE && CellClassifier.isSolidSupport(world, diagSupport)) {
            session.recordPlacedScaffold(diagSupport, true);
            BuildYieldService.releaseBuildClaim(bot);
            return PillarRoutine.StepOutcome.CONTINUE_MOVING;
        }
        if (placed == PlaceFailReason.NO_BLOCKS || placed == PlaceFailReason.CLAIM_DENIED) {
            BuildYieldService.releaseBuildClaim(bot);
            return PillarRoutine.StepOutcome.ABORT_BLOCKED;
        }

        PillarRoutine.StepOutcome fallback = bridgeRoutine.tick(
                world, bot, movement, executor, session, path, stepIdx, stepX, stepY, stepZ);
        sneakRequested = bridgeRoutine.isSneakRequested() || sneakRequested;
        return fallback;
    }

    private static BlockPos resolveAnchorFeet(EntityAutomaton bot, PathResult path, int stepIdx) {
        if (path != null && stepIdx > 0) {
            long prev = path.getStep(stepIdx - 1);
            return new BlockPos(PackedPos.unpackX(prev), PackedPos.unpackY(prev), PackedPos.unpackZ(prev));
        }
        return new BlockPos(
                MathHelper.floor(bot.posX),
                MathHelper.floor(bot.posY + 0.1D),
                MathHelper.floor(bot.posZ));
    }

    private static EnumFacing resolveHorizontalFace(BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX();
        int dz = to.getZ() - from.getZ();
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx >= 0 ? EnumFacing.EAST : EnumFacing.WEST;
        }
        return dz >= 0 ? EnumFacing.SOUTH : EnumFacing.NORTH;
    }
}
