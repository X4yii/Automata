package com.x4yi.automata.movement.construction;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.CellClassifier;
import com.x4yi.automata.movement.HumanMovementController;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;

public final class BridgeRoutine {

    private static final double BRIDGE_APPROACH_DIST_SQ = 2.56D;
    private static final double BRIDGE_PLACE_DIST_SQ = 2.25D;
    private static final double BRIDGE_EDGE_HOLD_MARGIN = 0.08D;

    private long activeTargetPacked = Long.MIN_VALUE;
    private int consecutiveFails;
    private int waitTicks;
    private boolean sneakRequested;

    public void reset() {
        activeTargetPacked = Long.MIN_VALUE;
        consecutiveFails = 0;
        waitTicks = 0;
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
            PathResult path,
            int stepIdx,
            int stepX,
            int stepY,
            int stepZ) {
        boolean nextAlsoBridge = stepIdx + 1 < path.length() && path.getAction(stepIdx + 1) == PathNodeAction.BRIDGE;
        BlockPos support = new BlockPos(stepX, stepY - 1, stepZ);
        long supportPacked = PackedPos.pack(support.getX(), support.getY(), support.getZ());
        if (supportPacked != activeTargetPacked) {
            activeTargetPacked = supportPacked;
            consecutiveFails = 0;
            waitTicks = 0;
        }

        if (CellClassifier.isSolidSupport(world, support)) {
            BuildYieldService.releaseBuildClaim(bot);
            sneakRequested = nextAlsoBridge;
            consecutiveFails = 0;
            return PillarRoutine.StepOutcome.CONTINUE_MOVING;
        }

        bot.setSprinting(false);
        long now = world.getTotalWorldTime();
        if (!BuildYieldService.tryAcquireBuildClaim(bot, support, now)) {
            sneakRequested = true;
            dampMotion(bot);
            if (++waitTicks > 50) {
                reset();
                return PillarRoutine.StepOutcome.ABORT_BLOCKED;
            }
            return PillarRoutine.StepOutcome.HOLD_POSITION;
        }
        waitTicks = 0;

        BlockPos standingPos = new BlockPos(MathHelper.floor(bot.posX), stepY - 1, MathHelper.floor(bot.posZ));
        int sdx = support.getX() - standingPos.getX();
        int sdz = support.getZ() - standingPos.getZ();
        BlockPos preferredSupport = null;
        EnumFacing preferredClickFace = null;
        double edgeDist = Double.MAX_VALUE;
        if (Math.abs(sdx) + Math.abs(sdz) == 1 && CellClassifier.isSolidSupport(world, standingPos)) {
            preferredSupport = standingPos;
            preferredClickFace = EnumFacing.getFacingFromVector(sdx, 0, sdz);
            edgeDist = computeDistanceToSupportEdge(bot.getEntityBoundingBox(), standingPos, preferredClickFace);
        }

        double dx = (stepX + 0.5D) - bot.posX;
        double dz = (stepZ + 0.5D) - bot.posZ;
        double horizDistSq = dx * dx + dz * dz;
        sneakRequested = edgeDist <= AutomataConfig.bridgeEdgeSneakMargin || horizDistSq <= BRIDGE_APPROACH_DIST_SQ;

        boolean withinPlaceRange = edgeDist <= AutomataConfig.bridgeEdgeSneakMargin || horizDistSq <= BRIDGE_PLACE_DIST_SQ;
        if (!withinPlaceRange) {
            return PillarRoutine.StepOutcome.CONTINUE_MOVING;
        }

        PlaceFailReason result = executor.execute(
                world, bot, movement, support, preferredSupport, preferredClickFace, true, false);
        if (result == PlaceFailReason.NONE && CellClassifier.isSolidSupport(world, support)) {
            session.recordPlacedScaffold(support, true);
            BuildYieldService.releaseBuildClaim(bot);
            sneakRequested = nextAlsoBridge;
            consecutiveFails = 0;
            return PillarRoutine.StepOutcome.CONTINUE_MOVING;
        }

        if (result == PlaceFailReason.NO_BLOCKS || result == PlaceFailReason.CLAIM_DENIED) {
            dampMotion(bot);
            BuildYieldService.releaseBuildClaim(bot);
            reset();
            return PillarRoutine.StepOutcome.ABORT_BLOCKED;
        }

        if (result != PlaceFailReason.COOLDOWN && result != PlaceFailReason.OUT_OF_REACH) {
            consecutiveFails++;
            if (consecutiveFails >= AutomataConfig.constructionMaxRetries) {
                dampMotion(bot);
                BuildYieldService.releaseBuildClaim(bot);
                reset();
                return PillarRoutine.StepOutcome.ABORT_BLOCKED;
            }
        }

        if (edgeDist <= BRIDGE_EDGE_HOLD_MARGIN || horizDistSq <= 1.15D) {
            dampMotion(bot);
            return PillarRoutine.StepOutcome.HOLD_POSITION;
        }
        return PillarRoutine.StepOutcome.CONTINUE_MOVING;
    }

    public static double computeDistanceToSupportEdge(AxisAlignedBB botBox, BlockPos standingPos, EnumFacing advanceDir) {
        return switch (advanceDir) {
            case EAST -> (standingPos.getX() + 1.0D) - botBox.maxX;
            case WEST -> botBox.minX - standingPos.getX();
            case SOUTH -> (standingPos.getZ() + 1.0D) - botBox.maxZ;
            case NORTH -> botBox.minZ - standingPos.getZ();
            default -> 0.5D;
        };
    }

    private static void dampMotion(EntityAutomaton bot) {
        bot.motionX *= 0.2D;
        bot.motionZ *= 0.2D;
        bot.setMoveForward(0.0F);
        bot.setMoveStrafing(0.0F);
    }
}
