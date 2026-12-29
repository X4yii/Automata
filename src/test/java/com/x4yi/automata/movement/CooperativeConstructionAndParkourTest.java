package com.x4yi.automata.movement;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.coordination.BuilderElection;
import com.x4yi.automata.coordination.RouteProtectionRegistry;
import com.x4yi.automata.movement.construction.ScaffoldShape;
import com.x4yi.automata.movement.construction.ScaffoldShapePlanner;
import com.x4yi.automata.navigation.AutomatonPathfinder;
import com.x4yi.automata.navigation.BlockCellType;
import com.x4yi.automata.navigation.INavigationWorldView;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;
import com.x4yi.automata.navigation.PathfindingSettings;
import com.x4yi.automata.navigation.RiskAssessor;
import com.x4yi.automata.navigation.RouteViabilityService;

import static org.junit.jupiter.api.Assertions.*;

class CooperativeConstructionAndParkourTest {

    private static final class MapWorld implements INavigationWorldView {
        private final Map<Long, Byte> cells = new HashMap<>();

        void set(int x, int y, int z, byte type) {
            cells.put(PackedPos.pack(x, y, z), type);
        }

        void fillFloor(int x0, int x1, int y, int z0, int z1, byte type) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    set(x, y, z, type);
                }
            }
        }

        @Override
        public byte getCellType(int x, int y, int z) {
            return cells.getOrDefault(PackedPos.pack(x, y, z), BlockCellType.AIR);
        }
    }

    @Test
    void phaseAPrefersNaturalParkourOverBridgingWhenSafe() {
        MapWorld world = new MapWorld();
        world.fillFloor(-2, 1, 63, -1, 1, BlockCellType.SOLID);
        world.fillFloor(3, 6, 63, -1, 1, BlockCellType.SOLID);
        world.fillFloor(2, 2, 61, -1, 1, BlockCellType.SOLID);

        PathfindingSettings settings = new PathfindingSettings(true, true, true, 4096, 4, 32);
        RiskAssessor.RiskContext lowRisk = new RiskAssessor.RiskContext(32, 0, false, 0);
        PathResult res = AutomatonPathfinder.findPath(world, 0, 64, 0, 5, 64, 0, settings, null, null, lowRisk, 0);

        assertTrue(res.isComplete());
        assertFalse(res.containsTerrainEdits());
        assertTrue(res.containsParkour());
    }

    @Test
    void riskAssessorSwitchesToConstructionOverLavaParkour() {
        MapWorld world = new MapWorld();
        world.fillFloor(-2, 1, 63, -1, 1, BlockCellType.SOLID);
        world.fillFloor(3, 6, 63, -1, 1, BlockCellType.SOLID);
        world.fillFloor(2, 2, 55, -1, 1, BlockCellType.HAZARD);

        PathfindingSettings settings = new PathfindingSettings(true, true, true, 4096, 4, 32);
        RiskAssessor.RiskContext highRisk = new RiskAssessor.RiskContext(32, 2, true, 1);
        PathResult res = AutomatonPathfinder.findPath(world, 0, 64, 0, 5, 64, 0, settings, null, null, highRisk, 0);

        assertTrue(res.isComplete());
        assertTrue(res.containsTerrainEdits());
    }

    @Test
    void phaseABudgetHitDoesNotTriggerConstruction() {
        MapWorld world = new MapWorld();
        world.fillFloor(-2, 120, 63, -2, 2, BlockCellType.SOLID);

        PathfindingSettings tinyBudget = new PathfindingSettings(true, true, true, 64, 4, 32);
        PathResult res = AutomatonPathfinder.findPath(world, 0, 64, 0, 110, 64, 0, tinyBudget, null, null);

        assertEquals(PathResult.Status.BUDGET_HIT, res.getStatus());
        assertFalse(res.containsTerrainEdits());
    }

    @Test
    void builderElectionRespectsScoreHysteresisAndUnavailable() {
        BuilderElection election = new BuilderElection();
        long key = BuilderElection.frontierKey(new BlockPos(20, 64, 20));

        BuilderElection.Candidate botA = new BuilderElection.Candidate(1, 32, true, 4.0D, false);
        BuilderElection.Candidate botB = new BuilderElection.Candidate(2, 12, true, 3.0D, false);

        BuilderElection.ElectionResult rA = election.poll(key, botA, true, 100L);
        BuilderElection.ElectionResult rB = election.poll(key, botB, true, 100L);
        assertEquals(BuilderElection.Role.BUILDER, rA.role());
        assertEquals(BuilderElection.Role.FOLLOWER, rB.role());
        assertEquals(1, rB.builderEntityId());
        assertEquals(1, election.countFollowers(key, 1, 100L));

        BuilderElection.Candidate botBSlightlyMore = new BuilderElection.Candidate(2, 34, true, 4.0D, false);
        BuilderElection.ElectionResult rBHysteresis = election.poll(key, botBSlightlyMore, true, 105L);
        assertEquals(BuilderElection.Role.FOLLOWER, rBHysteresis.role());

        election.purgeBot(1);
        BuilderElection.Candidate botBNoBlocks = new BuilderElection.Candidate(2, 0, true, 4.0D, false);
        BuilderElection.ElectionResult rNone = election.poll(key, botBNoBlocks, true, 110L);
        assertEquals(BuilderElection.Role.UNAVAILABLE, rNone.role());
    }

    @Test
    void routeProtectionAndIntentEventsWorkAndExpire() {
        RouteProtectionRegistry reg = new RouteProtectionRegistry();
        long[] steps = {PackedPos.pack(10, 64, 10), PackedPos.pack(11, 64, 10)};
        byte[] actions = {PathNodeAction.WALK, PathNodeAction.BRIDGE};
        PathResult path = new PathResult(steps, actions, true, 4, 100L);

        reg.updateBotRoute(1, path, 0, 100L);
        assertTrue(reg.isProtectedForOther(2, new BlockPos(11, 63, 10), 1, 110L));
        assertFalse(reg.isProtectedForOther(1, new BlockPos(11, 63, 10), 1, 110L));
        assertFalse(reg.isProtectedForOther(2, new BlockPos(11, 63, 10), 1, 200L));
    }

    @Test
    void scaffoldShapesPreferStairsWithFollowersAndSupportDiagonalBridge() {
        float soloPillar = ScaffoldShapePlanner.scoreShape(ScaffoldShape.PILLAR, 0, 0);
        float soloStair = ScaffoldShapePlanner.scoreShape(ScaffoldShape.STAIR_UP, 0, 0);
        assertTrue(soloPillar < soloStair);

        float squadPillar = ScaffoldShapePlanner.scoreShape(ScaffoldShape.PILLAR, 0, 2);
        float squadStair = ScaffoldShapePlanner.scoreShape(ScaffoldShape.STAIR_UP, 0, 2);
        assertTrue(squadStair < squadPillar);

        assertEquals(ScaffoldShape.PLATFORM_PILLAR, ScaffoldShapePlanner.selectVerticalShape(AutomataConfig.stairMinFollowers));
        assertEquals(EnumFacing.EAST, ScaffoldShapePlanner.computeSpiralPlatformFacing(AutomataConfig.platformPillarInterval));

        MapWorld diagWorld = new MapWorld();
        diagWorld.set(0, 63, 0, BlockCellType.SOLID);
        diagWorld.set(3, 63, 3, BlockCellType.SOLID);
        PathfindingSettings settings = new PathfindingSettings(false, false, true, 4096, 4, 32);
        PathResult res = AutomatonPathfinder.findPath(diagWorld, 0, 64, 0, 3, 64, 3, settings, null, null, RiskAssessor.RiskContext.DEFAULT, 1);
        assertTrue(res.isComplete());
        assertTrue(res.getRequiredScaffoldBlocks() >= 2);
    }

    @Test
    void parkourFeasibilityAndAttemptTrackerEnforceLimits() {
        double lateral = JumpFeasibility.computeLateralError(0.5D, 0.9D, 0.5D, 0.5D, 4.5D, 0.5D);
        assertEquals(0.4D, lateral, 0.001D);
        assertTrue(JumpFeasibility.isJumpFeasible(3.0D, 0, true));
        assertFalse(JumpFeasibility.isJumpFeasible(5.5D, 0, true));

        ParkourAttemptTracker tracker = new ParkourAttemptTracker();
        long from = PackedPos.pack(0, 64, 0);
        long to = PackedPos.pack(3, 64, 0);
        assertFalse(tracker.recordFailure(from, to, 100L));
        assertTrue(tracker.isOnCooldown(105L));
        assertTrue(tracker.recordFailure(from, to, 130L));
        tracker.recordSuccess(from, to);
        assertEquals(0, tracker.getFailedAttempts(from, to));

        RouteViabilityService.clearAll();
        RouteViabilityService.recordVerdict(0, new BlockPos(0, 64, 0), new BlockPos(10, 64, 0), RouteViabilityService.Verdict.NATURAL_AVAILABLE, 100L);
        assertEquals(RouteViabilityService.Verdict.NATURAL_AVAILABLE,
                RouteViabilityService.getCachedVerdict(0, new BlockPos(0, 64, 0), new BlockPos(10, 64, 0), 110L));
        RouteViabilityService.invalidateBlock(0, new BlockPos(5, 64, 0));
        assertEquals(RouteViabilityService.Verdict.UNKNOWN,
                RouteViabilityService.getCachedVerdict(0, new BlockPos(0, 64, 0), new BlockPos(10, 64, 0), 110L));
    }

    @Test
    void squadSpacingPriorityRespectsBuilderAheadAndTieBreak() {
        assertTrue(SquadSpacingController.hasPriorityOverSelf(2, 5, true, 1.0D, 10.0D));
        assertTrue(SquadSpacingController.hasPriorityOverSelf(2, 5, false, 5.0D, 3.0D));
        assertFalse(SquadSpacingController.hasPriorityOverSelf(2, 5, false, 3.0D, 5.0D));
        assertTrue(SquadSpacingController.hasPriorityOverSelf(5, 2, false, 4.0D, 4.05D));
        assertFalse(SquadSpacingController.hasPriorityOverSelf(2, 5, false, 4.0D, 4.05D));

        BuilderElection election = new BuilderElection();
        long key = BuilderElection.frontierKey(new BlockPos(10, 64, 10), true);
        election.poll(key, new BuilderElection.Candidate(7, 24, true, 2.0D, false), true, 100L);
        assertTrue(election.isActiveBuilder(7, 110L));
        assertFalse(election.isActiveBuilder(8, 110L));
        assertFalse(election.isActiveBuilder(7, 500L));

        assertFalse(GroundEdgeGuard.isExposedLedge(null, new BlockPos(0, 64, 0)));
        assertTrue(GroundEdgeGuard.hasJumpHeadroom(null));
    }

    @Test
    void memoryHygienePrunesParkourQueuesAndClearsViabilityDimension() {
        com.x4yi.automata.coordination.ParkourSlotCoordinator.clearAll();
        long from = PackedPos.pack(1, 64, 1);
        long to = PackedPos.pack(4, 64, 1);
        com.x4yi.automata.coordination.ParkourSlotCoordinator.markJumpStarted(77, 1, from, to, 100L);
        com.x4yi.automata.coordination.ParkourSlotCoordinator.markJumpStarted(77, 2, PackedPos.pack(10, 64, 10), PackedPos.pack(13, 64, 10), 200L);
        assertEquals(0, com.x4yi.automata.coordination.ParkourSlotCoordinator.getActiveQueueCount(77));
        com.x4yi.automata.coordination.ParkourSlotCoordinator.clearDimension(77);

        RouteViabilityService.clearAll();
        RouteViabilityService.recordVerdict(77, new BlockPos(0, 64, 0), new BlockPos(8, 64, 0), RouteViabilityService.Verdict.NATURAL_AVAILABLE, 100L);
        RouteViabilityService.clearDimension(77);
        assertEquals(RouteViabilityService.Verdict.UNKNOWN,
                RouteViabilityService.getCachedVerdict(77, new BlockPos(0, 64, 0), new BlockPos(8, 64, 0), 105L));
    }
}
