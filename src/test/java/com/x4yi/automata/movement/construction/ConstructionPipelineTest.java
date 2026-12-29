package com.x4yi.automata.movement.construction;

import java.util.Arrays;
import java.util.Collections;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;

import org.junit.jupiter.api.Test;

import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ConstructionPipelineTest {

    @Test
    void clearanceHandlesPartialSlabsAndFenceOverhangs() {
        double slabClearance = PlacementSolver.computeClearanceFromBoxes(
                65.25D,
                Collections.singletonList(new AxisAlignedBB(0.0D, 64.0D, 0.0D, 1.0D, 64.5D, 1.0D)),
                2.0D);
        assertEquals(0.75D, slabClearance, 1e-4D);
        assertFalse(PillarRoutine.isClearForPillarPlacement(slabClearance, 65.25D, 65));

        double fullBlockClearance = PlacementSolver.computeClearanceFromBoxes(
                65.05D,
                Arrays.asList(
                        new AxisAlignedBB(0.0D, 63.0D, 0.0D, 1.0D, 64.0D, 1.0D),
                        new AxisAlignedBB(1.0D, 63.0D, 0.0D, 2.0D, 64.0D, 1.0D)),
                2.0D);
        assertEquals(1.05D, fullBlockClearance, 1e-4D);
        assertTrue(PillarRoutine.isClearForPillarPlacement(fullBlockClearance, 65.05D, 64));

        double fenceEdgeClearance = PlacementSolver.computeClearanceFromBoxes(
                65.05D,
                Arrays.asList(
                        new AxisAlignedBB(0.0D, 63.0D, 0.0D, 1.0D, 64.0D, 1.0D),
                        new AxisAlignedBB(1.0D, 63.0D, 0.0D, 2.0D, 64.5D, 1.0D)),
                2.0D);
        assertEquals(0.55D, fenceEdgeClearance, 1e-4D);
        assertFalse(PillarRoutine.isClearForPillarPlacement(fenceEdgeClearance, 65.05D, 65));
    }

    @Test
    void exclusiveBuildClaimResolvesFourBotContentionAndExpiresCleanly() {
        SquadBlackboard board = new SquadBlackboard();
        BlockPos column = new BlockPos(10, 64, 10);
        double radiusSq = 2.6D * 2.6D;

        assertTrue(board.tryClaimBuildSpace(100, column, radiusSq, 1000L, 20L));
        assertFalse(board.tryClaimBuildSpace(101, column, radiusSq, 1000L, 20L));
        assertFalse(board.tryClaimBuildSpace(102, new BlockPos(11, 64, 10), radiusSq, 1000L, 20L));
        assertFalse(board.tryClaimBuildSpace(103, new BlockPos(10, 65, 11), radiusSq, 1000L, 20L));

        assertTrue(board.isBuilderClaiming(100, 1005L));
        assertFalse(board.isBuilderClaiming(101, 1005L));

        double[] yieldVec = new double[2];
        assertTrue(board.computeYieldVector(101, 10.5D, 64.0D, 10.5D, radiusSq, 1005L, yieldVec));
        assertTrue(Math.abs(yieldVec[0]) + Math.abs(yieldVec[1]) > 0.5D);
        assertFalse(board.computeYieldVector(100, 10.5D, 64.0D, 10.5D, radiusSq, 1005L, yieldVec));

        assertTrue(board.tryClaimBuildSpace(101, column, radiusSq, 1021L, 20L));
        assertTrue(board.isBuilderClaiming(101, 1021L));
        assertFalse(board.isBuilderClaiming(100, 1021L));
    }

    @Test
    void bridgeEdgeDistanceMatchesAllCardinalDirections() {
        BlockPos stand = new BlockPos(5, 63, 5);
        AxisAlignedBB eastEdge = new AxisAlignedBB(5.35D, 64.0D, 5.2D, 5.95D, 65.8D, 5.8D);
        assertEquals(0.05D, BridgeRoutine.computeDistanceToSupportEdge(eastEdge, stand, EnumFacing.EAST), 1e-4D);
        assertEquals(0.35D, BridgeRoutine.computeDistanceToSupportEdge(eastEdge, stand, EnumFacing.WEST), 1e-4D);
        assertEquals(0.20D, BridgeRoutine.computeDistanceToSupportEdge(eastEdge, stand, EnumFacing.SOUTH), 1e-4D);
        assertEquals(0.20D, BridgeRoutine.computeDistanceToSupportEdge(eastEdge, stand, EnumFacing.NORTH), 1e-4D);
    }

    @Test
    void scaffoldPolicyNeverReclaimsSharedSquadRouteOrFallenItems() {
        assertEquals(ScaffoldDisposition.RECLAIM_BEHIND, ScaffoldPolicy.resolve(ConstructionIntent.TRAVEL_SOLO, false, 12));
        assertEquals(ScaffoldDisposition.KEEP, ScaffoldPolicy.resolve(ConstructionIntent.TRAVEL_SOLO, true, 12));
        assertEquals(ScaffoldDisposition.RECLAIM_AFTER, ScaffoldPolicy.resolve(ConstructionIntent.REACH_TARGET, false, 12));
        assertEquals(ScaffoldDisposition.KEEP, ScaffoldPolicy.resolve(ConstructionIntent.ESCAPE, false, 12));
        assertEquals(ScaffoldDisposition.KEEP, ScaffoldPolicy.resolve(ConstructionIntent.JOB_BUILD, false, 12));

        assertTrue(ScaffoldPolicy.isItemElevationSafe(64.0D, 64.0D, 1.25D));
        assertTrue(ScaffoldPolicy.isItemElevationSafe(63.1D, 64.0D, 1.25D));
        assertFalse(ScaffoldPolicy.isItemElevationSafe(61.5D, 64.0D, 1.25D));
        assertFalse(ScaffoldPolicy.isItemElevationSafe(20.0D, 64.0D, 1.25D));
    }

    @Test
    void pathResultCountsRequiredScaffoldBlocks() {
        PathResult path = new PathResult(
                new long[] {1L, 2L, 3L, 4L, 5L},
                new byte[] {
                        PathNodeAction.WALK,
                        PathNodeAction.PILLAR_UP,
                        PathNodeAction.PILLAR_UP,
                        PathNodeAction.BRIDGE,
                        PathNodeAction.WALK
                },
                true,
                10,
                100L);
        assertEquals(3, path.getRequiredScaffoldBlocks());
    }

    @Test
    void footprintGuardPreventsBreakingOverhangingBridgeSupport() {
        BlockPos support = new BlockPos(10, 63, 10);
        AxisAlignedBB overhangingBot = new AxisAlignedBB(10.85D, 64.0D, 10.2D, 11.45D, 65.8D, 10.8D);
        assertTrue(ReclaimRoutine.isSupportingBotFootprint(overhangingBot.grow(0.06D, 0.0D, 0.06D), support));

        BlockPos twoBehind = new BlockPos(8, 63, 10);
        assertFalse(ReclaimRoutine.isSupportingBotFootprint(overhangingBot.grow(0.06D, 0.0D, 0.06D), twoBehind));
    }
}
