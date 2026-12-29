package com.x4yi.automata.movement.construction;

import javax.annotation.Nullable;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.HumanMovementController;
import com.x4yi.automata.movement.MotorController;
import com.x4yi.automata.movement.TerrainBreaker;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;

public final class ConstructionSession {

    private final PlacementExecutor executor = new PlacementExecutor();
    private final PillarRoutine pillarRoutine = new PillarRoutine();
    private final BridgeRoutine bridgeRoutine = new BridgeRoutine();
    private final DiagonalBridgeRoutine diagonalBridgeRoutine = new DiagonalBridgeRoutine();
    private final StairRoutine stairRoutine = new StairRoutine();
    private final ReclaimRoutine reclaimRoutine = new ReclaimRoutine();

    private ConstructionIntent intent = ConstructionIntent.TRAVEL_SOLO;
    private boolean bridgeSneakRequested;
    private boolean activelyConstructing;
    private int breakClaimWaitTicks;
    private long lastViabilityRecheckTick;

    public void setIntent(ConstructionIntent intent) {
        this.intent = intent == null ? ConstructionIntent.TRAVEL_SOLO : intent;
    }

    public ConstructionIntent getIntent() {
        return intent;
    }

    public void tickCooldown() {
        executor.tickCooldown();
    }

    public boolean isOnCooldown() {
        return executor.isOnCooldown();
    }

    public boolean isBridgeSneakRequested() {
        return bridgeSneakRequested;
    }

    public boolean isActivelyConstructing() {
        return activelyConstructing || reclaimRoutine.isReclaimingActive();
    }

    public boolean isReclaimingActive() {
        return reclaimRoutine.isReclaimingActive();
    }

    public long consumeLastPlacedBlock() {
        return executor.consumeLastPlacedBlock();
    }

    public PlacementTelemetry getTelemetry() {
        return executor.getTelemetry();
    }

    public void reset(EntityAutomaton bot) {
        reset(bot, false);
    }

    public void reset(EntityAutomaton bot, boolean preserveReclaimTrail) {
        pillarRoutine.reset();
        bridgeRoutine.reset();
        diagonalBridgeRoutine.reset();
        stairRoutine.reset();
        if (!preserveReclaimTrail) {
            reclaimRoutine.clear();
        }
        bridgeSneakRequested = false;
        activelyConstructing = false;
        breakClaimWaitTicks = 0;
        lastViabilityRecheckTick = 0L;
        BuildYieldService.releaseBuildClaim(bot);
    }

    public void recordPlacedScaffold(BlockPos pos, boolean isBridge) {
        reclaimRoutine.recordPlaced(pos, isBridge);
    }

    public boolean tickPostPathReclaim(
            WorldServer world,
            EntityAutomaton bot,
            HumanMovementController movement) {
        if (!reclaimRoutine.hasPendingTrail()) {
            return false;
        }
        return reclaimRoutine.tickAfterComplete(world, bot, movement, intent);
    }

    public boolean tickStep(
            WorldServer world,
            EntityAutomaton bot,
            HumanMovementController movement,
            MotorController motor,
            PathResult path,
            int stepIdx,
            byte action,
            int stepX,
            int stepY,
            int stepZ) {
        bridgeSneakRequested = false;
        activelyConstructing = false;

        if (action == PathNodeAction.WALK || action == PathNodeAction.JUMP) {
            breakClaimWaitTicks = 0;
            BlockPos feetPos = new BlockPos(stepX, stepY, stepZ);
            if (world.isBlockLoaded(feetPos)) {
                TerrainBreaker.tryOpenDoorOrGate(world, bot, movement, feetPos, world.getBlockState(feetPos));
            }
            BlockPos headPos = feetPos.up();
            if (world.isBlockLoaded(headPos)) {
                TerrainBreaker.tryOpenDoorOrGate(world, bot, movement, headPos, world.getBlockState(headPos));
            }
            BuildYieldService.releaseBuildClaim(bot);
            return true;
        }

        if (PathNodeAction.isTerrainEdit(action)) {
            BlockPos activeGoal = bot.getBrain() != null && bot.getBrain().getContext() != null
                    ? bot.getBrain().getContext().getActiveGoal()
                    : null;
            boolean isBreak = action == PathNodeAction.BREAK_THROUGH;
            boolean inCombat = bot.getAttackTarget() != null
                    || (bot.getBrain() != null
                            && bot.getBrain().getContext() != null
                            && bot.getBrain().getContext().getCombatTacticsState() != null
                            && bot.getBrain().getContext().getCombatTacticsState().activeTargetId >= 0);
            com.x4yi.automata.navigation.RiskAssessor.RiskContext riskCtx = new com.x4yi.automata.navigation.RiskAssessor.RiskContext(
                    com.x4yi.automata.ai.EquipmentSelector.countScaffoldBlocks(bot),
                    inCombat ? 1 : 0,
                    intent == ConstructionIntent.JOB_BUILD,
                    movement.getParkourFailedAttempts());
            if (!com.x4yi.automata.navigation.TerrainEditGate.isTerrainEditAllowed(bot, intent, isBreak, activeGoal, riskCtx)) {
                movement.clearPath();
                return false;
            }
            if (com.x4yi.automata.navigation.TerrainEditGate.shouldCancelForNewNaturalRoute(
                    bot, intent, activeGoal, lastViabilityRecheckTick, riskCtx)) {
                lastViabilityRecheckTick = world.getTotalWorldTime();
                BuildYieldService.releaseBuildClaim(bot);
                movement.clearPath();
                return false;
            }
            if (world.getTotalWorldTime() - lastViabilityRecheckTick >= Math.max(10, AutomataConfig.routeViabilityRecheckTicks)) {
                lastViabilityRecheckTick = world.getTotalWorldTime();
            }
        }

        if (action == PathNodeAction.BREAK_THROUGH) {
            BlockPos breakPos = new BlockPos(stepX, stepY, stepZ);
            if (!BuildYieldService.tryAcquireBuildClaim(bot, breakPos, world.getTotalWorldTime())) {
                bot.motionX *= 0.2D;
                bot.motionZ *= 0.2D;
                bot.setMoveForward(0.0F);
                bot.setMoveStrafing(0.0F);
                activelyConstructing = true;
                if (++breakClaimWaitTicks > 45) {
                    breakClaimWaitTicks = 0;
                    movement.abortPathAtBlockedPos(breakPos);
                }
                return false;
            }
            breakClaimWaitTicks = 0;
            activelyConstructing = true;
            boolean cleared = TerrainBreaker.clearBreakThroughStep(world, bot, movement, stepX, stepY, stepZ);
            if (cleared) {
                BuildYieldService.releaseBuildClaim(bot);
            }
            return cleared;
        }

        if (action == PathNodeAction.BRIDGE) {
            breakClaimWaitTicks = 0;
            if (reclaimRoutine.tickBehindBridge(world, bot, movement, intent)) {
                bridgeSneakRequested = true;
                activelyConstructing = true;
                return false;
            }
            PillarRoutine.StepOutcome outcome = bridgeRoutine.tick(
                    world, bot, movement, executor, this, path, stepIdx, stepX, stepY, stepZ);
            bridgeSneakRequested = bridgeRoutine.isSneakRequested();
            activelyConstructing = outcome == PillarRoutine.StepOutcome.HOLD_POSITION;
            if (outcome == PillarRoutine.StepOutcome.ABORT_BLOCKED) {
                movement.abortPathAtBlockedPos(new BlockPos(stepX, stepY - 1, stepZ));
                return false;
            }
            return outcome == PillarRoutine.StepOutcome.CONTINUE_MOVING;
        }

        if (action == PathNodeAction.BRIDGE_DIAGONAL) {
            breakClaimWaitTicks = 0;
            if (reclaimRoutine.tickBehindBridge(world, bot, movement, intent)) {
                bridgeSneakRequested = true;
                activelyConstructing = true;
                return false;
            }
            PillarRoutine.StepOutcome outcome = diagonalBridgeRoutine.tick(
                    world, bot, movement, executor, this, bridgeRoutine, path, stepIdx, stepX, stepY, stepZ);
            bridgeSneakRequested = diagonalBridgeRoutine.isSneakRequested();
            activelyConstructing = outcome == PillarRoutine.StepOutcome.HOLD_POSITION;
            if (outcome == PillarRoutine.StepOutcome.ABORT_BLOCKED) {
                movement.abortPathAtBlockedPos(new BlockPos(stepX, stepY - 1, stepZ));
                return false;
            }
            return outcome == PillarRoutine.StepOutcome.CONTINUE_MOVING;
        }

        if (action == PathNodeAction.STAIR_UP) {
            breakClaimWaitTicks = 0;
            PillarRoutine.StepOutcome outcome = stairRoutine.tick(
                    world, bot, movement, motor, executor, this, bridgeRoutine, path, stepIdx, stepX, stepY, stepZ);
            bridgeSneakRequested = stairRoutine.isSneakRequested();
            activelyConstructing = outcome == PillarRoutine.StepOutcome.HOLD_POSITION;
            if (outcome == PillarRoutine.StepOutcome.ABORT_BLOCKED) {
                movement.abortPathAtBlockedPos(new BlockPos(stepX, stepY - 1, stepZ));
                return false;
            }
            return outcome == PillarRoutine.StepOutcome.CONTINUE_MOVING;
        }

        if (action == PathNodeAction.PILLAR_UP) {
            breakClaimWaitTicks = 0;
            int followerCount = intent == ConstructionIntent.TRAVEL_SOLO
                    ? 0
                    : countActiveFollowers(bot, world.getTotalWorldTime());
            PillarRoutine.StepOutcome outcome = pillarRoutine.tick(
                    world, bot, movement, motor, executor, this, stepX, stepY, stepZ, followerCount);
            activelyConstructing = outcome == PillarRoutine.StepOutcome.HOLD_POSITION;
            if (outcome == PillarRoutine.StepOutcome.ABORT_BLOCKED) {
                movement.abortPathAtBlockedPos(new BlockPos(stepX, stepY - 1, stepZ));
                return false;
            }
            return outcome == PillarRoutine.StepOutcome.CONTINUE_MOVING;
        }

        breakClaimWaitTicks = 0;
        BuildYieldService.releaseBuildClaim(bot);
        return true;
    }

    public boolean placeDirect(
            WorldServer world,
            EntityAutomaton bot,
            HumanMovementController movement,
            BlockPos targetPos,
            @Nullable BlockPos preferredSupport,
            @Nullable EnumFacing preferredClickFace,
            boolean bridgeMode,
            boolean lavaRescue) {
        return executor.execute(world, bot, movement, targetPos, preferredSupport, preferredClickFace, bridgeMode, lavaRescue)
                == PlaceFailReason.NONE;
    }

    private static int countActiveFollowers(EntityAutomaton bot, long nowTick) {
        if (bot.getBrain() == null || bot.getBrain().getContext() == null) {
            return 0;
        }
        com.x4yi.automata.ai.AutomatonAIContext ctx = bot.getBrain().getContext();
        int nearbyAllies = ctx.getTaskConfig().isSquadCooperation() ? ctx.countNearbyAlliedAutomata(12.0D) : 0;
        com.x4yi.automata.coordination.SquadBlackboard board = ctx.getBlackboard();
        BlockPos goal = ctx.getActiveGoal();
        if (board == null || goal == null) {
            return nearbyAllies;
        }
        long key = com.x4yi.automata.coordination.BuilderElection.frontierKey(goal);
        return Math.max(nearbyAllies, board.getBuilderElection().countFollowers(key, bot.getEntityId(), nowTick));
    }
}
