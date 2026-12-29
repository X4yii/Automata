package com.x4yi.automata.movement;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;

public final class ParkourController {

    public enum Phase {
        IDLE,
        ALIGN,
        RUNUP,
        JUMP,
        FLIGHT,
        LAND,
        RECOVER
    }

    public enum TakeoffDecision {
        RUNUP,
        ALIGN_RECENTER,
        READY_JUMP,
        ABORT_INVALID
    }

    public enum RecoveryAction {
        NONE,
        REPLAN_FROM_FALL,
        PENALIZE_AND_REPLAN
    }

    private static final double PARKOUR_LANDING_REACH_SQ = 0.35D;
    private static final double EDGE_PROGRESS_THRESHOLD = 0.22D;
    private static final int JUMP_LAUNCH_GRACE_TICKS = 12;

    private final ParkourAttemptTracker attemptTracker = new ParkourAttemptTracker();
    private Phase phase = Phase.IDLE;
    private int settleTicks;

    public boolean isActive() {
        return phase != Phase.IDLE || settleTicks > 0;
    }
    private int alignTicks;
    private int jumpLaunchTicks;
    private long activeTakeoffKey = Long.MIN_VALUE;
    private long activeLandingKey = Long.MIN_VALUE;

    public void reset() {
        settleTicks = 0;
        alignTicks = 0;
        jumpLaunchTicks = 0;
        phase = Phase.IDLE;
        activeTakeoffKey = Long.MIN_VALUE;
        activeLandingKey = Long.MIN_VALUE;
    }

    public Phase getPhase() {
        return phase;
    }

    public ParkourAttemptTracker getAttemptTracker() {
        return attemptTracker;
    }

    public boolean isSettling() {
        return settleTicks > 0;
    }

    public boolean tickSettle(EntityAutomaton bot) {
        if (settleTicks <= 0) {
            return false;
        }
        settleTicks--;
        bot.setSprinting(false);
        bot.setMoveForward(0.0F);
        bot.setMoveStrafing(0.0F);
        return true;
    }

    public boolean hasReachedLanding(EntityAutomaton bot, double horizDistSq, double dy) {
        return (bot.onGround || bot.isInWater())
                && horizDistSq <= PARKOUR_LANDING_REACH_SQ
                && Math.abs(dy) <= 0.45D;
    }

    public void onLanding(EntityAutomaton bot, PathResult path, int nextStepIndex) {
        if (activeTakeoffKey != Long.MIN_VALUE && activeLandingKey != Long.MIN_VALUE) {
            attemptTracker.recordSuccess(activeTakeoffKey, activeLandingKey);
        }
        phase = Phase.LAND;
        alignTicks = 0;
        activeTakeoffKey = Long.MIN_VALUE;
        activeLandingKey = Long.MIN_VALUE;
        settleTicks = computeLandingSettleTicks(bot.world, path, nextStepIndex);
        if (settleTicks > 0) {
            bot.motionX *= 0.45D;
            bot.motionZ *= 0.45D;
            bot.setSprinting(false);
        }
    }

    public void markJumpStarted(long takeoffKey, long landingKey) {
        this.activeTakeoffKey = takeoffKey;
        this.activeLandingKey = landingKey;
        this.phase = Phase.JUMP;
        this.alignTicks = 0;
        this.jumpLaunchTicks = 0;
    }

    public RecoveryAction tickFlightAndRecovery(
            EntityAutomaton bot,
            long takeoffKey,
            long landingKey,
            double horizDistSq,
            double dy,
            long nowTick) {
        if (phase == Phase.JUMP) {
            if (!bot.onGround) {
                phase = Phase.FLIGHT;
                jumpLaunchTicks = 0;
                return RecoveryAction.NONE;
            }
            if (++jumpLaunchTicks <= JUMP_LAUNCH_GRACE_TICKS) {
                return RecoveryAction.NONE;
            }
            phase = Phase.RECOVER;
            jumpLaunchTicks = 0;
            boolean exhausted = attemptTracker.recordFailure(takeoffKey, landingKey, nowTick);
            activeTakeoffKey = Long.MIN_VALUE;
            activeLandingKey = Long.MIN_VALUE;
            return exhausted ? RecoveryAction.PENALIZE_AND_REPLAN : RecoveryAction.REPLAN_FROM_FALL;
        }
        if (phase == Phase.FLIGHT) {
            int landY = PackedPos.unpackY(landingKey);
            boolean fellBelow = bot.posY < landY - 1.25D && bot.motionY <= 0.0D;
            boolean landedWrong = bot.onGround && !hasReachedLanding(bot, horizDistSq, dy);
            if (fellBelow || landedWrong) {
                phase = Phase.RECOVER;
                bot.setSprinting(false);
                bot.setMoveForward(0.0F);
                bot.setMoveStrafing(0.0F);
                boolean exhausted = attemptTracker.recordFailure(takeoffKey, landingKey, nowTick);
                activeTakeoffKey = Long.MIN_VALUE;
                activeLandingKey = Long.MIN_VALUE;
                return exhausted ? RecoveryAction.PENALIZE_AND_REPLAN : RecoveryAction.REPLAN_FROM_FALL;
            }
        }
        return RecoveryAction.NONE;
    }

    public TakeoffDecision evaluateTakeoff(
            EntityAutomaton bot,
            long takeoffKey,
            long landingKey,
            double dx,
            double dy,
            double dz,
            float yawError,
            long nowTick) {
        if (attemptTracker.isOnCooldown(nowTick)) {
            phase = Phase.RECOVER;
            return TakeoffDecision.ALIGN_RECENTER;
        }
        double horizDist = Math.hypot(dx, dz);
        int landX = PackedPos.unpackX(landingKey);
        int landY = PackedPos.unpackY(landingKey);
        int landZ = PackedPos.unpackZ(landingKey);
        if (!JumpFeasibility.isLandingValid(bot.world, landX, landY, landZ)) {
            return TakeoffDecision.ABORT_INVALID;
        }
        double fromX = PackedPos.unpackX(takeoffKey) + 0.5D;
        double fromZ = PackedPos.unpackZ(takeoffKey) + 0.5D;
        double toX = landX + 0.5D;
        double toZ = landZ + 0.5D;
        double lateralErr = JumpFeasibility.computeLateralError(bot.posX, bot.posZ, fromX, fromZ, toX, toZ);
        boolean atEdge = isReadyForTakeoff(bot, dx, dz);
        if (atEdge) {
            if (yawError >= 35.0F || lateralErr > AutomataConfig.parkourLateralTolerance * 1.25D) {
                phase = Phase.ALIGN;
                if (++alignTicks > 18) {
                    alignTicks = 0;
                    attemptTracker.recordFailure(takeoffKey, landingKey, nowTick);
                    return TakeoffDecision.ABORT_INVALID;
                }
                return TakeoffDecision.ALIGN_RECENTER;
            }
            if (!JumpFeasibility.isJumpFeasible(horizDist, (int) Math.round(dy), true)) {
                return TakeoffDecision.ABORT_INVALID;
            }
            alignTicks = 0;
            return TakeoffDecision.READY_JUMP;
        }
        phase = Phase.RUNUP;
        alignTicks = 0;
        return TakeoffDecision.RUNUP;
    }

    static int computeLandingSettleTicks(World world, PathResult path, int nextStepIndex) {
        if (path == null || nextStepIndex >= path.length()) {
            return 0;
        }
        byte nextAction = path.getAction(nextStepIndex);
        if (nextAction == PathNodeAction.SPRINT_JUMP && nextStepIndex > 0) {
            long prev = path.getStep(nextStepIndex - 1);
            long next = path.getStep(nextStepIndex);
            double dx = PackedPos.unpackX(next) - PackedPos.unpackX(prev);
            double dz = PackedPos.unpackZ(next) - PackedPos.unpackZ(prev);
            if (Math.hypot(dx, dz) > 0.1D && nextStepIndex >= 2) {
                long prevPrev = path.getStep(nextStepIndex - 2);
                double pdx = PackedPos.unpackX(prev) - PackedPos.unpackX(prevPrev);
                double pdz = PackedPos.unpackZ(prev) - PackedPos.unpackZ(prevPrev);
                double dot = pdx * dx + pdz * dz;
                double mag = Math.hypot(pdx, pdz) * Math.hypot(dx, dz);
                if (mag > 0.001D && (dot / mag) < 0.76D) {
                    return 2;
                }
            }
        }
        if (world != null && nextStepIndex > 0) {
            long land = path.getStep(nextStepIndex - 1);
            BlockPos below = new BlockPos(PackedPos.unpackX(land), PackedPos.unpackY(land) - 1, PackedPos.unpackZ(land));
            int solidNeighbors = 0;
            for (EnumFacing face : EnumFacing.HORIZONTALS) {
                if (CellClassifier.isSolidSupport(world, below.offset(face))) {
                    solidNeighbors++;
                }
            }
            if (solidNeighbors == 0) {
                return 2;
            }
        }
        return 0;
    }

    public boolean isReadyForTakeoff(EntityAutomaton bot, double dx, double dz) {
        return JumpFeasibility.isAtTakeoffEdge(bot, dx, dz, EDGE_PROGRESS_THRESHOLD);
    }

    public boolean isLandingStepValid(World world, int stepX, int stepY, int stepZ) {
        return JumpFeasibility.isLandingValid(world, stepX, stepY, stepZ);
    }

    public void applyAirControl(
            EntityAutomaton bot,
            double dx,
            double dy,
            double dz,
            double horizDist,
            boolean canSprint) {
        if (horizDist < 0.05D) {
            return;
        }
        double dirX = dx / horizDist;
        double dirZ = dz / horizDist;
        double forwardVel = bot.motionX * dirX + bot.motionZ * dirZ;
        double latX = -dirZ;
        double latZ = dirX;
        double lateralVel = bot.motionX * latX + bot.motionZ * latZ;
        if (Math.abs(lateralVel) > 0.01D) {
            double latDamp = Math.min(0.025D, Math.abs(lateralVel) * 0.45D) * Math.signum(lateralVel);
            bot.motionX -= latX * latDamp;
            bot.motionZ -= latZ * latDamp;
        }
        if (bot.motionY < 0.0D && dy <= 0.25D && horizDist < 0.95D) {
            bot.motionX += MathHelper.clamp(dx * 0.04D, -0.025D, 0.025D);
            bot.motionZ += MathHelper.clamp(dz * 0.04D, -0.025D, 0.025D);
            if (forwardVel > 0.14D || horizDist < 0.45D) {
                bot.motionX *= 0.68D;
                bot.motionZ *= 0.68D;
                bot.setSprinting(false);
                return;
            }
        }
        double targetSpeed = horizDist >= 3.6D ? 0.29D : (horizDist >= 2.6D ? 0.23D : 0.16D);
        bot.setSprinting(canSprint && horizDist >= 2.6D);
        if (forwardVel < targetSpeed && horizDist > 0.75D) {
            double boost = Math.min(0.015D, targetSpeed - forwardVel);
            bot.motionX += dirX * boost;
            bot.motionZ += dirZ * boost;
        }
    }
}
