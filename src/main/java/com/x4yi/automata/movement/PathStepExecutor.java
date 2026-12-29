package com.x4yi.automata.movement;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.compat.flight.FlightProviderRegistry;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.construction.BuildYieldService;
import com.x4yi.automata.movement.construction.ConstructionSession;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;
import com.x4yi.automata.navigation.PathStitcher;

final class PathStepExecutor {

    private static final int MAX_MINING_GRACE_TICKS = 600;
    private static final int HORIZON_CHECK_INTERVAL = 5;
    private static final int HORIZON_CHECK_STEPS = 3;
    private static final long STITCH_COOLDOWN_TICKS = 20L;
    private static final float MIN_SPRINT_HUNGER = 6.0F;
    private static final double YIELD_VELOCITY_DAMPING = 0.25D;
    private static final double STEP_JUMP_DY_THRESHOLD = 0.1D;
    private static final long ROUTE_PROTECT_MASK = 7L;

    private final WaypointAdvancer.StepTarget step = new WaypointAdvancer.StepTarget();
    private final ParkourExecutionHelper.Evaluation parkourEval = new ParkourExecutionHelper.Evaluation();
    private final SquadSpacingController.SpacingResult spacingResult = new SquadSpacingController.SpacingResult();

    private int miningGraceTicks;
    private int yieldWaitTicks;
    private boolean bridgeSneakRequested;
    private long lastLocalStitchTick = Long.MIN_VALUE;

    void resetYieldWaitTicks() {
        yieldWaitTicks = 0;
    }

    int incrementYieldWaitTicks() {
        return ++yieldWaitTicks;
    }

    void resetTerrainState() {
        miningGraceTicks = 0;
        yieldWaitTicks = 0;
        bridgeSneakRequested = false;
    }

    boolean isBridgeSneakRequested() {
        return bridgeSneakRequested;
    }

    void executeTick(
            EntityAutomaton bot,
            HumanMovementController movement,
            PathController pathController,
            ParkourController parkourController,
            MotorController motorController,
            ConstructionSession constructionSession,
            LocomotionContext locoCtx,
            boolean urgent) {
        PathResult activePath = pathController.getActivePath();
        if (activePath == null || !pathController.hasActivePath()) {
            if (bot.world instanceof WorldServer worldServer
                    && constructionSession.tickPostPathReclaim(worldServer, bot, movement)) {
                return;
            }
            motorController.reset(bot);
            return;
        }

        step.load(bot, locoCtx, activePath, pathController.getCurrentStepIndex());
        if (WaypointAdvancer.checkAndAdvance(
                bot, locoCtx, pathController, parkourController, movement, activePath, step)) {
            if (!pathController.hasActivePath()) {
                return;
            }
            step.load(bot, locoCtx, activePath, pathController.getCurrentStepIndex());
        }

        constructionSession.tickCooldown();
        boolean miningActive = movement.isMiningActive();
        boolean activeTerrainWork = (miningActive || constructionSession.isActivelyConstructing())
                && PathNodeAction.isTerrainEdit(step.currentAction);
        if (activeTerrainWork) {
            if (++miningGraceTicks <= MAX_MINING_GRACE_TICKS) {
                pathController.resetStuckTracker(bot);
            }
        } else {
            miningGraceTicks = 0;
        }

        if (pathController.updateStuckTracker(bot, step.currentAction, step.packed)) {
            boolean keepWings = AerialWaypointExecutor.isWingAction(step.currentAction) && !bot.onGround;
            movement.clearPath(!keepWings);
            if (keepWings) {
                bot.getFlightController().armGlideDescent();
            }
            return;
        }

        if ((bot.ticksExisted % HORIZON_CHECK_INTERVAL) == 0
                && pathController.checkHorizonAndInvalidateIfBlocked(bot, HORIZON_CHECK_STEPS, step.packed)) {
            long worldTime = bot.world.getTotalWorldTime();
            PathResult stitched = (lastLocalStitchTick == Long.MIN_VALUE || worldTime - lastLocalStitchTick >= STITCH_COOLDOWN_TICKS)
                    ? PathStitcher.tryLocalStitch(bot.world, bot, activePath, step.stepIdx)
                    : null;
            if (stitched != null) {
                lastLocalStitchTick = worldTime;
                movement.setPath(stitched);
            } else {
                movement.clearPath(true);
            }
            return;
        }

        if (AerialWaypointExecutor.isWingAction(step.currentAction)) {
            if (bot.isInWater() || bot.isInLava() || bot.isRiding()) {
                movement.clearPath(true);
                return;
            }
            if (step.currentAction == PathNodeAction.FLY && !FlightProviderRegistry.canFly(bot)) {
                bot.getFlightController().armGlideDescent();
                movement.clearPath(false);
                return;
            }
            AerialWaypointExecutor.execute(bot, activePath, step.stepIdx, step.currentAction, motorController);
            return;
        }
        bot.getFlightController().setFlying(false);

        bridgeSneakRequested = false;
        long nowWorldTick = bot.world.getTotalWorldTime();
        if (bot.world instanceof WorldServer worldServer) {
            if (step.currentAction == PathNodeAction.WALK || step.currentAction == PathNodeAction.JUMP) {
                BuildYieldService.releaseBuildClaim(bot);
                if (BuildYieldService.isPositionClaimedByOther(
                        bot, locoCtx.scratchBlockPos(step.x, step.y, step.z), nowWorldTick)) {
                    if (++yieldWaitTicks <= AutomataConfig.maxSpacingYieldTicks) {
                        bot.setSprinting(false);
                        motorController.applySneakState(bot, false);
                        bot.motionX *= YIELD_VELOCITY_DAMPING;
                        bot.motionZ *= YIELD_VELOCITY_DAMPING;
                        bot.setMoveForward(0.0F);
                        bot.setMoveStrafing(0.0F);
                        pathController.resetStuckTracker(bot);
                        return;
                    }
                    yieldWaitTicks = 0;
                    movement.abortPathAtBlockedPos(new BlockPos(step.x, step.y, step.z));
                    return;
                }
            }
            boolean shouldContinue = constructionSession.tickStep(
                    worldServer, bot, movement, motorController, activePath, step.stepIdx,
                    step.currentAction, step.x, step.y, step.z);
            bridgeSneakRequested = constructionSession.isBridgeSneakRequested();
            if (constructionSession.isActivelyConstructing()) {
                locoCtx.invalidateCache();
            }
            if (!shouldContinue) {
                motorController.applySneakState(bot, MotorController.resolveSneakState(bridgeSneakRequested, false, false));
                return;
            }
        }

        AutomatonAIContext aiCtx = bot.getBrain() != null ? bot.getBrain().getContext() : null;
        boolean canSprint = bot.getHunger() > MIN_SPRINT_HUNGER;
        if (bot.isInWater()) {
            motorController.applySneakState(bot, false);
            SwimController.tickWaterNavigation(
                    bot, movement, motorController, constructionSession,
                    step.x, step.y, step.z, step.targetX, step.targetZ, step.targetY,
                    miningActive, canSprint, pathController.getStuckTicks(), aiCtx);
            return;
        }

        boolean exposedLedge = locoCtx.isBotOnExposedLedge(bot, nowWorldTick)
                || locoCtx.isCellExposedLedge(bot.world, step.x, step.y, step.z);
        double[] steer = locoCtx.getLookaheadScratch();
        GroundLocomotion.computePurePursuitTarget(
                bot, activePath, step.stepIdx, step.x, step.y, step.z,
                step.currentAction, exposedLedge, locoCtx, steer);
        double steerX = steer[0];
        double steerZ = steer[1];

        boolean nextIsParkour = step.nextAction == PathNodeAction.SPRINT_JUMP;
        boolean needsStepJump = step.currentAction == PathNodeAction.JUMP
                || step.currentAction == PathNodeAction.SPRINT_JUMP
                || nextIsParkour
                || step.dy > STEP_JUMP_DY_THRESHOLD;
        int lookIdx = exposedLedge
                ? step.stepIdx
                : (needsStepJump
                        ? (nextIsParkour && step.currentAction == PathNodeAction.WALK ? step.stepIdx + 1 : step.stepIdx)
                        : Math.min(step.stepIdx + 2, activePath.length() - 1));
        long lookPacked = activePath.getStep(lookIdx);
        boolean fastPace = urgent || movement.getPace() == MovementPace.FAST || needsStepJump;

        if (!movement.isActionLookLocked()) {
            CameraController.lookSmoothlyAt(
                    bot,
                    PackedPos.unpackX(lookPacked) + 0.5D,
                    PackedPos.unpackY(lookPacked) + bot.getEyeHeight(),
                    PackedPos.unpackZ(lookPacked) + 0.5D,
                    fastPace ? MovementPace.FAST : MovementPace.NORMAL);
        }

        float desiredYaw = (float) (MathHelper.atan2(steerZ - bot.posZ, steerX - bot.posX) * (180.0D / Math.PI)) - 90.0F;
        float yawError = Math.abs(MathHelper.wrapDegrees(desiredYaw - bot.rotationYaw));

        if ((nowWorldTick & ROUTE_PROTECT_MASK) == 0L) {
            movement.updateBlackboardRouteProtection(activePath, step.stepIdx);
        }

        ParkourExecutionHelper.evaluateParkourStep(
                bot, aiCtx, parkourController, motorController, pathController, locoCtx, movement,
                activePath, step.stepIdx, step.currentAction, nextIsParkour, bridgeSneakRequested,
                step.dx, step.dy, step.dz, step.horizDistSq, yawError, nowWorldTick, parkourEval);
        if (parkourEval.handledThisTick) {
            return;
        }

        if (GroundLocomotion.handleSpacingAndLedgeBrake(
                bot, aiCtx, motorController, pathController, movement, spacingResult, step.currentAction,
                step.x, step.y, step.z, steerX, steerZ, exposedLedge, bridgeSneakRequested, yawError, nowWorldTick)) {
            return;
        }

        GroundLocomotion.executeGroundDriveAndJumps(
                bot, aiCtx, motorController, pathController, parkourController, locoCtx,
                activePath, step.stepIdx, step.currentAction, step.nextAction, steerX, steerZ, step.targetY,
                step.dx, step.dy, step.dz, Math.sqrt(step.horizDistSq), step.horizDistSq, yawError,
                exposedLedge, bridgeSneakRequested, miningActive, canSprint, fastPace, yieldWaitTicks,
                parkourEval.takeoffDecision, parkourEval.takeoffKey, parkourEval.landingKey, nowWorldTick);
    }
}
