package com.x4yi.automata.ai;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import javax.annotation.Nullable;

import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.ai.jobs.AerialCombatController;
import com.x4yi.automata.ai.jobs.CombatJobSupport;
import com.x4yi.automata.ai.jobs.CombatTuning;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.compat.AquaAcrobaticsCompat;
import com.x4yi.automata.compat.flight.FlightProviderRegistry;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.coordination.BuilderElection;
import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.CellClassifier;
import com.x4yi.automata.movement.PathController;
import com.x4yi.automata.navigation.NavigationSnapHelper;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;
import com.x4yi.automata.navigation.PathfindingSettings;

final class ContextNavigationHelper {

    private static final int PATH_CACHE_CHUNK_RADIUS = 2;

    private ContextNavigationHelper() {}

    static int computePathChunkRadius(double distanceBlocks) {
        int needed = ((int) Math.ceil(distanceBlocks / 16.0D)) + 1;
        return Math.max(PATH_CACHE_CHUNK_RADIUS, Math.min(8, needed));
    }

    static int computePathBudget(double distanceBlocks, int requestedMaxNodes) {
        int base = Math.max(PathfindingSettings.DEFAULT_MAX_NODES, requestedMaxNodes);
        if (distanceBlocks <= 32.0D) {
            return base;
        }
        int scaled = (int) Math.ceil(distanceBlocks * 320.0D);
        return Math.min(32768, Math.max(base, scaled));
    }

    static PathResult resolvePendingPathResult(CompletableFuture<PathResult> future) {
        try {
            PathResult result = future.getNow(PathResult.EMPTY);
            return result != null ? result : PathResult.EMPTY;
        } catch (CompletionException | CancellationException e) {
            AutomataMod.LOGGER.warn("Async pathfinding task failed or was cancelled", e);
            return PathResult.EMPTY;
        }
    }

    static boolean isPathPrefixValid(EntityAutomaton bot, PathResult result, int maxSteps) {
        int limit = Math.min(maxSteps, result.length());
        for (int i = 0; i < limit; i++) {
            byte action = result.getAction(i);
            boolean checkWalk = action == PathNodeAction.WALK;
            boolean checkFly = action == PathNodeAction.FLY;
            boolean checkGlide = action == PathNodeAction.GLIDE_DOWN;
            if (!checkWalk && !checkFly && !checkGlide) {
                continue;
            }
            long packed = result.getStep(i);
            BlockPos pos = new BlockPos(
                    PackedPos.unpackX(packed), PackedPos.unpackY(packed), PackedPos.unpackZ(packed));
            if (bot.world.isBlockLoaded(pos)) {
                if (checkFly || checkGlide) {
                    if (!CellClassifier.isAir(bot.world, pos)
                            || !CellClassifier.isAir(bot.world, pos.up())
                            || (checkFly && !CellClassifier.isAir(bot.world, pos.up(2)))) {
                        return false;
                    }
                } else {
                    boolean feetWaterSwim = AquaAcrobaticsCompat.isLoaded()
                            && AquaAcrobaticsCompat.isSwimmableWater(bot.world.getBlockState(pos));
                    if (!PathController.isPassableOrOpenable(bot.world, pos)
                            || (!feetWaterSwim && !PathController.isPassableOrOpenable(bot.world, pos.up()))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    static PathfindingSettings buildSettings(
            EntityAutomaton bot,
            AutomatonTaskConfig taskConfig,
            @Nullable CombatJobSupport.CombatTacticsState combatTacticsState,
            BlockPos startPos,
            BlockPos goal,
            int scaffoldCount,
            int effectiveMaxNodes,
            long maxDurationNanos,
            @Nullable PathfindingSettings explicitSettings) {
        boolean canFly = FlightProviderRegistry.canFly(bot);
        boolean canSafeLand = FlightProviderRegistry.canSafeLand(bot);
        int effectiveMaxFall = canSafeLand
                ? Math.max(PathfindingSettings.DEFAULT_MAX_FALL, 24)
                : PathfindingSettings.DEFAULT_MAX_FALL;
        if (explicitSettings != null) {
            int maxFall = (explicitSettings.allowWingFlight() && canSafeLand)
                    ? Math.max(explicitSettings.maxFallDistance(), effectiveMaxFall)
                    : explicitSettings.maxFallDistance();
            return new PathfindingSettings(
                    explicitSettings.allowBreakThrough(),
                    explicitSettings.allowSprintJump(),
                    explicitSettings.allowScaffolding() && scaffoldCount > 0,
                    Math.max(effectiveMaxNodes, explicitSettings.maxExpandedNodes()),
                    maxFall,
                    Math.min(scaffoldCount, explicitSettings.availableScaffoldBlocks()),
                    explicitSettings.maxDurationNanos(),
                    explicitSettings.allowWingFlight() && canFly);
        }
        boolean allowFlight = false;
        if (canFly && !bot.isInWater() && !bot.isInLava()) {
            boolean airborne = bot.getFlightController().isEffectivelyAirborne(bot);
            boolean activeGroundCombat = combatTacticsState != null
                    && combatTacticsState.activeTargetId >= 0
                    && !combatTacticsState.isOverwatchFlightActive();
            double minFlightDistSq = activeGroundCombat
                    ? CombatTuning.GROUND_COMBAT_FLIGHT_PATH_DIST_SQ
                    : CombatTuning.DEFAULT_FLIGHT_PATH_DIST_SQ;
            boolean farOrHigh = goal.distanceSq(startPos) > minFlightDistSq
                    || Math.abs(goal.getY() - startPos.getY()) >= CombatTuning.FLIGHT_PATH_MIN_DY;
            if (airborne || (farOrHigh && bot.world instanceof WorldServer ws
                    && AerialCombatController.hasOpenSkyHeadroom(ws, startPos))) {
                allowFlight = true;
            }
        }
        boolean allowBreak = AutomataConfig.allowTerrainModificationInPathing && taskConfig.isAllowBreakThrough();
        boolean allowScaffold = AutomataConfig.allowTerrainModificationInPathing
                && taskConfig.isAllowScaffolding() && scaffoldCount > 0;
        return new PathfindingSettings(
                allowBreak, taskConfig.isAllowParkour(), allowScaffold,
                effectiveMaxNodes, effectiveMaxFall, scaffoldCount, maxDurationNanos, allowFlight);
    }

    record ElectionOutcome(PathfindingSettings settings, int followerCount) {}

    static ElectionOutcome applyBuilderElection(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            @Nullable CombatJobSupport.CombatTacticsState combatTacticsState,
            PathfindingSettings settings,
            BlockPos goal,
            double dist,
            int scaffoldCount,
            boolean urgentMovement,
            long now) {
        int followerCount = 0;
        SquadBlackboard squadBoard = ctx.getBlackboard();
        if ((settings.allowScaffolding() || settings.allowBreakThrough()) && squadBoard != null) {
            long frontierKey = BuilderElection.frontierKey(goal, settings.allowScaffolding());
            boolean inCombatOrWeak = (combatTacticsState != null && combatTacticsState.activeTargetId >= 0)
                    || bot.getHealth() < bot.getMaxHealth() * 0.5F
                    || bot.getHunger() < 8.0F;
            boolean available = !inCombatOrWeak && !urgentMovement;
            BuilderElection.Candidate candidate = new BuilderElection.Candidate(
                    bot.getEntityId(), scaffoldCount, available, dist, inCombatOrWeak);
            BuilderElection.ElectionResult election =
                    squadBoard.getBuilderElection().poll(frontierKey, candidate, settings.allowScaffolding(), now);
            if (election.role() == BuilderElection.Role.FOLLOWER) {
                settings = settings.withTerrainModification(false, false);
            } else if (election.role() == BuilderElection.Role.UNAVAILABLE) {
                settings = settings.withTerrainModification(false, false);
                ctx.recordMovementFailure(PackedPos.pack(goal.getX(), goal.getY(), goal.getZ()), now, 18.0F);
            } else {
                followerCount = ctx.getTaskConfig().isSquadCooperation()
                        ? Math.max(election.followerCount(), ctx.countNearbyAlliedAutomata(12.0D))
                        : election.followerCount();
            }
        }
        ResourceLocation activeJobId = ctx.getTaskConfig().getJobId();
        boolean jobCritical = activeJobId != null
                && (activeJobId.equals(AutomatonBuiltInJobs.EXCAVATION)
                        || activeJobId.equals(AutomatonBuiltInJobs.MINE));
        if (!settings.allowWingFlight()
                && settings.allowScaffolding()
                && !jobCritical
                && !AutomatonBuiltInJobs.LUMBERJACK.equals(activeJobId)
                && !NavigationSnapHelper.isGoalSupported(bot.world, goal)) {
            settings = settings.withTerrainModification(settings.allowBreakThrough(), false);
        }
        return new ElectionOutcome(settings, followerCount);
    }
}
