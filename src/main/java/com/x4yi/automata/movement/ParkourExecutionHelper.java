package com.x4yi.automata.movement;

import javax.annotation.Nullable;

import net.minecraft.util.math.MathHelper;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.coordination.ParkourSlotCoordinator;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;

final class ParkourExecutionHelper {

    static final class Evaluation {
        boolean handledThisTick;
        ParkourController.TakeoffDecision takeoffDecision = ParkourController.TakeoffDecision.RUNUP;
        long takeoffKey;
        long landingKey;

        void reset() {
            handledThisTick = false;
            takeoffDecision = ParkourController.TakeoffDecision.RUNUP;
            takeoffKey = 0L;
            landingKey = 0L;
        }
    }

    private ParkourExecutionHelper() {}

    static void evaluateParkourStep(
            EntityAutomaton bot,
            @Nullable AutomatonAIContext aiCtx,
            ParkourController parkourController,
            MotorController motorController,
            PathController pathController,
            LocomotionContext locoCtx,
            HumanMovementController movement,
            PathResult activePath,
            int stepIdx,
            byte currentAction,
            boolean nextIsParkour,
            boolean bridgeSneakRequested,
            double dx,
            double dy,
            double dz,
            double horizDistSq,
            float yawError,
            long nowWorldTick,
            Evaluation out) {
        out.reset();
        if (parkourController.tickSettle(bot)) {
            motorController.applySneakState(bot, false);
            pathController.resetStuckTracker(bot);
            out.handledThisTick = true;
            return;
        }

        int parkourJumpIdx = -1;
        if (currentAction == PathNodeAction.SPRINT_JUMP) {
            parkourJumpIdx = stepIdx;
        } else if (nextIsParkour) {
            parkourJumpIdx = stepIdx + 1;
        } else if (stepIdx + 2 < activePath.length()
                && activePath.getAction(stepIdx + 2) == PathNodeAction.SPRINT_JUMP) {
            parkourJumpIdx = stepIdx + 2;
        }

        boolean nearParkourTakeoff = false;
        if (parkourJumpIdx >= 0) {
            out.takeoffKey = parkourJumpIdx > 0
                    ? activePath.getStep(parkourJumpIdx - 1)
                    : PackedPos.pack(
                            MathHelper.floor(bot.posX),
                            MathHelper.floor(bot.posY + 0.1D),
                            MathHelper.floor(bot.posZ));
            out.landingKey = activePath.getStep(parkourJumpIdx);
            double takeoffDx = (PackedPos.unpackX(out.takeoffKey) + 0.5D) - bot.posX;
            double takeoffDz = (PackedPos.unpackZ(out.takeoffKey) + 0.5D) - bot.posZ;
            nearParkourTakeoff = currentAction == PathNodeAction.SPRINT_JUMP
                    || (takeoffDx * takeoffDx + takeoffDz * takeoffDz <= 20.25D);
        }

        boolean skipParkourQueue = (aiCtx != null && aiCtx.isInActiveCombat()) || bot.hurtTime > 0;
        if (nearParkourTakeoff && !skipParkourQueue) {
            if (bot.onGround) {
                boolean landingOccupied = locoCtx.isLandingOccupiedByOtherBot(
                        bot.world, bot,
                        PackedPos.unpackX(out.landingKey),
                        PackedPos.unpackY(out.landingKey),
                        PackedPos.unpackZ(out.landingKey));
                ParkourSlotCoordinator.QueueDecision decision = ParkourSlotCoordinator.pollParkourTurn(
                        bot.world, bot.getEntityId(), out.takeoffKey, out.landingKey, landingOccupied, nowWorldTick);
                if (!decision.canProceed()) {
                    bot.setSprinting(false);
                    motorController.applySneakState(bot, false);
                    if (decision.hasStagingSpot()
                            && GroundEdgeGuard.isCorridorSafe(bot, decision.stageX(), decision.stageZ(), 0.75D)) {
                        double sdx = decision.stageX() - bot.posX;
                        double sdz = decision.stageZ() - bot.posZ;
                        if (sdx * sdx + sdz * sdz > 0.20D) {
                            motorController.applyDirectionalMovement(bot, decision.stageX(), decision.stageZ(), aiCtx, true);
                        } else {
                            bot.setMoveForward(0.0F);
                            bot.setMoveStrafing(0.0F);
                        }
                    } else {
                        bot.motionX *= 0.25D;
                        bot.motionZ *= 0.25D;
                        bot.setMoveForward(0.0F);
                        bot.setMoveStrafing(0.0F);
                    }
                    if (!decision.queueStalled()) {
                        pathController.resetStuckTracker(bot);
                    }
                    out.handledThisTick = true;
                    return;
                }
            }
        } else {
            ParkourSlotCoordinator.release(bot.world.provider.getDimension(), bot.getEntityId());
        }

        if (currentAction == PathNodeAction.SPRINT_JUMP) {
            ParkourController.RecoveryAction recovery = parkourController.tickFlightAndRecovery(
                    bot, out.takeoffKey, out.landingKey, horizDistSq, dy, nowWorldTick);
            if (recovery == ParkourController.RecoveryAction.PENALIZE_AND_REPLAN) {
                if (aiCtx != null) {
                    aiCtx.recordMovementFailure(out.landingKey, nowWorldTick, 120.0F);
                }
                movement.clearPath();
                out.handledThisTick = true;
                return;
            }
            if (recovery == ParkourController.RecoveryAction.REPLAN_FROM_FALL) {
                movement.clearPath();
                out.handledThisTick = true;
                return;
            }
        }

        if (currentAction == PathNodeAction.SPRINT_JUMP
                && bot.onGround
                && parkourController.getPhase() != ParkourController.Phase.JUMP) {
            out.takeoffDecision = parkourController.evaluateTakeoff(
                    bot, out.takeoffKey, out.landingKey, dx, dy, dz, yawError, nowWorldTick);
            if (out.takeoffDecision == ParkourController.TakeoffDecision.ABORT_INVALID) {
                if (aiCtx != null) {
                    aiCtx.recordMovementFailure(out.landingKey, nowWorldTick, 100.0F);
                }
                movement.clearPath();
                out.handledThisTick = true;
                return;
            }
            if (out.takeoffDecision == ParkourController.TakeoffDecision.ALIGN_RECENTER) {
                bot.setSprinting(false);
                double recenterX = PackedPos.unpackX(out.takeoffKey) + 0.5D;
                double recenterZ = PackedPos.unpackZ(out.takeoffKey) + 0.5D;
                boolean exposed = locoCtx.isBotOnExposedLedge(bot, nowWorldTick);
                motorController.applySneakState(bot, MotorController.resolveSneakState(bridgeSneakRequested, false, exposed));
                if (bot.getDistanceSq(recenterX, bot.posY, recenterZ) > 0.04D) {
                    boolean insideTakeoffBlock = Math.abs(recenterX - bot.posX) <= 0.65D
                            && Math.abs(recenterZ - bot.posZ) <= 0.65D;
                    motorController.applyDirectionalMovement(bot, recenterX, recenterZ, aiCtx, !insideTakeoffBlock);
                } else {
                    bot.setMoveForward(0.0F);
                    bot.setMoveStrafing(0.0F);
                }
                out.handledThisTick = true;
            }
        }
    }
}
