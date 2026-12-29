package com.x4yi.automata.movement;

import javax.annotation.Nullable;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.coordination.ParkourSlotCoordinator;
import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.construction.ConstructionIntent;
import com.x4yi.automata.movement.construction.ConstructionSession;
import com.x4yi.automata.movement.construction.PlacementTelemetry;
import com.x4yi.automata.navigation.PathResult;

public class HumanMovementController {

    private static final double STEP_JUMP_AXIS_REACH = 1.05D;
    private static final float MIN_SPRINT_HUNGER = 6.0F;
    private static final double TERRAIN_MINING_REACH_SQ = 20.25D;
    private static final double DIRECT_STOP_DIST_SQ = 0.04D;

    private final EntityAutomaton automaton;
    private final ConstructionSession constructionSession = new ConstructionSession();
    private final PathController pathController = new PathController();
    private final ParkourController parkourController = new ParkourController();
    private final MotorController motorController = new MotorController();
    private final LocomotionContext locomotionContext = new LocomotionContext();
    private final PathStepExecutor stepExecutor = new PathStepExecutor();

    private MovementPace pace = MovementPace.NORMAL;
    private boolean directSteerThisTick;
    private boolean directControlActive;
    private int directControlGraceTicks;
    private int actionLookLockTicks;

    public HumanMovementController(EntityAutomaton automaton) { this.automaton = automaton; }
    public LocomotionContext getLocomotionContext() { return locomotionContext; }
    public int getParkourFailedAttempts() { return parkourController.getAttemptTracker().getTotalRecentFailures(); }
    public void pausePathForDirectControl() { pathController.pauseForDirectControl(); }
    public void pausePathForCombatStrafe() { pathController.pauseForDirectControl(); }
    public boolean isParkourActive() { return parkourController.isActive(); }
    public boolean isDirectControlActive() { return directControlActive; }
    public long getLastStuckGoal() { return pathController.getLastStuckGoal(); }
    public void clearLastStuckGoal() { pathController.clearLastStuckGoal(); }
    public void setPace(MovementPace pace) { this.pace = pace == null ? MovementPace.NORMAL : pace; }
    public MovementPace getPace() { return pace; }
    public boolean hasActivePath() { return pathController.hasActivePath(); }
    @Nullable public PathResult getActivePath() { return pathController.getActivePath(); }
    public long consumeLastStuckWaypoint() { return pathController.consumeLastStuckWaypoint(); }
    int incrementYieldWaitTicks() { return stepExecutor.incrementYieldWaitTicks(); }
    void resetYieldWaitTicks() { stepExecutor.resetYieldWaitTicks(); }
    public void clearPath() { clearPath(true, false); }
    public void clearPath(boolean stopWingFlight) { clearPath(stopWingFlight, false); }
    public void nudgeUnstick() { pathController.recordManualUnstick(); clearPath(); }

    public void setPath(@Nullable PathResult path) {
        pathController.setPath(path, automaton);
        parkourController.reset();
        constructionSession.reset(automaton);
        stepExecutor.resetYieldWaitTicks();
        if (automaton.world != null && !automaton.world.isRemote) {
            ParkourSlotCoordinator.release(automaton.world.provider.getDimension(), automaton.getEntityId());
            updateBlackboardRouteProtection(path, 0);
        }
    }

    void updateBlackboardRouteProtection(@Nullable PathResult path, int stepIndex) {
        if (automaton.world == null || automaton.world.isRemote
                || automaton.getBrain() == null
                || automaton.getBrain().getContext() == null) {
            return;
        }
        SquadBlackboard board = automaton.getBrain().getContext().getBlackboard();
        if (board == null) {
            return;
        }
        if (path == null || path.isEmpty()) {
            board.getRouteProtection().clearBot(automaton.getEntityId());
        } else {
            board.getRouteProtection().updateBotRoute(
                    automaton.getEntityId(), path, stepIndex, automaton.world.getTotalWorldTime());
        }
    }

    public void abortPathAtBlockedPos(BlockPos blockedPos) {
        boolean preserveSneakOnEdge = automaton.isSneaking() && stepExecutor.isBridgeSneakRequested();
        if (preserveSneakOnEdge) {
            automaton.motionX = 0.0D;
            automaton.motionZ = 0.0D;
        }
        pathController.markBlockedAndClear(blockedPos);
        parkourController.reset();
        constructionSession.reset(automaton, false);
        stepExecutor.resetTerrainState();
        if (automaton.world != null && !automaton.world.isRemote) {
            ParkourSlotCoordinator.release(automaton.world.provider.getDimension(), automaton.getEntityId());
            updateBlackboardRouteProtection(null, 0);
        }
        automaton.getFlightController().setFlying(false);
        motorController.reset(automaton);
        if (preserveSneakOnEdge) {
            motorController.applySneakState(automaton, true);
        }
    }

    void clearPath(boolean stopWingFlight, boolean preserveReclaimTrail) {
        pathController.clear();
        parkourController.reset();
        constructionSession.reset(automaton, preserveReclaimTrail);
        stepExecutor.resetYieldWaitTicks();
        if (automaton.world != null && !automaton.world.isRemote) {
            ParkourSlotCoordinator.release(automaton.world.provider.getDimension(), automaton.getEntityId());
            updateBlackboardRouteProtection(null, 0);
        }
        directSteerThisTick = false;
        directControlActive = false;
        directControlGraceTicks = 0;
        if (stopWingFlight) {
            automaton.getFlightController().setFlying(false);
        }
        motorController.reset(automaton);
    }

    public void applyDirectStrafe(float forward, float strafe, float speedMultiplier) {
        AutomatonAIContext ctx = automaton.getBrain() != null ? automaton.getBrain().getContext() : null;
        motorController.applyDirectStrafe(automaton, forward, strafe, speedMultiplier, ctx);
        this.directSteerThisTick = true;
        this.directControlActive = true;
        this.directControlGraceTicks = 2;
    }

    public void moveDirectlyToward(double targetX, double targetZ, float speedMultiplier, boolean sprint) {
        double mdx = targetX - automaton.posX;
        double mdz = targetZ - automaton.posZ;
        if (mdx * mdx + mdz * mdz < DIRECT_STOP_DIST_SQ) {
            this.directSteerThisTick = false;
            this.directControlActive = false;
            this.directControlGraceTicks = 0;
            motorController.reset(automaton);
            return;
        }
        CameraController.lookSmoothlyAt(
                automaton, targetX, automaton.posY + automaton.getEyeHeight(), targetZ,
                sprint ? MovementPace.FAST : pace);
        automaton.setSprinting(sprint && automaton.getHunger() > MIN_SPRINT_HUNGER);
        float targetYaw = (float) (MathHelper.atan2(mdz, mdx) * (180.0D / Math.PI)) - 90.0F;
        float relRad = MathHelper.wrapDegrees(targetYaw - automaton.rotationYaw) * (float) (Math.PI / 180.0D);
        applyDirectStrafe(MathHelper.cos(relRad), -MathHelper.sin(relRad), speedMultiplier);
    }

    public void tick(boolean urgent) {
        if (actionLookLockTicks > 0) {
            actionLookLockTicks--;
        }
        if (automaton.isDowned()) {
            directSteerThisTick = false;
            directControlActive = false;
            directControlGraceTicks = 0;
            actionLookLockTicks = 0;
            motorController.reset(automaton);
            return;
        }
        if (directSteerThisTick) {
            directSteerThisTick = false;
            if (directControlGraceTicks > 0) {
                directControlGraceTicks--;
            }
            return;
        }
        if (directControlGraceTicks > 0) {
            directControlGraceTicks--;
            return;
        }
        directControlActive = false;
        pathController.resumeIfStillNear(automaton);
        stepExecutor.executeTick(
                automaton, this, pathController, parkourController,
                motorController, constructionSession, locomotionContext, urgent);
    }

    static boolean canCompleteTerrainStep(byte action, boolean supportSolid, boolean onGround) {
        return WaypointAdvancer.canCompleteTerrainStep(action, supportSolid, onGround);
    }

    static boolean hasReachedWaterWaypoint(double horizDistSq, double dy) {
        return WaypointAdvancer.hasReachedWaterWaypoint(horizDistSq, dy);
    }

    static boolean hasReachedAscendWaypoint(double horizDistSq, double dy) {
        return WaypointAdvancer.hasReachedAscendWaypoint(horizDistSq, dy);
    }

    static boolean shouldTriggerStepJump(double dx, double dz, float yawError, boolean collidedHorizontally) {
        if (collidedHorizontally) {
            return yawError < 90.0F;
        }
        return Math.abs(dx) <= STEP_JUMP_AXIS_REACH && Math.abs(dz) <= STEP_JUMP_AXIS_REACH && yawError < 45.0F;
    }

    boolean isMiningActive() {
        return automaton.getBrain() != null
                && automaton.getBrain().getContext() != null
                && automaton.getBrain().getContext().getMiningController().isMining();
    }

    public ConstructionSession getConstructionSession() { return constructionSession; }
    public PlacementTelemetry getPlacementTelemetry() { return constructionSession.getTelemetry(); }
    public void setConstructionIntent(ConstructionIntent intent) { constructionSession.setIntent(intent); }
    public long consumeLastPlacedBlock() { return constructionSession.consumeLastPlacedBlock(); }

    public boolean sealLiquidAt(WorldServer world, BlockPos liquidPos) {
        return constructionSession.placeDirect(world, automaton, this, liquidPos, null, null, false, true);
    }

    public boolean placeSupportBlockAt(WorldServer world, BlockPos targetPos, boolean bridgeMode, boolean lavaRescue) {
        return constructionSession.placeDirect(world, automaton, this, targetPos, null, null, bridgeMode, lavaRescue);
    }

    static boolean isWithinTerrainReach(double botX, double botY, double botZ, int blockX, int blockY, int blockZ) {
        double dx = (blockX + 0.5D) - botX;
        double dy = (blockY + 0.5D) - botY;
        double dz = (blockZ + 0.5D) - botZ;
        return dx * dx + dy * dy + dz * dz <= TERRAIN_MINING_REACH_SQ;
    }

    public void setActionLookLock(int ticks) { this.actionLookLockTicks = Math.max(this.actionLookLockTicks, ticks); }
    public void clearActionLookLock() { this.actionLookLockTicks = 0; }
    public boolean isActionLookLocked() { return actionLookLockTicks > 0; }

    public boolean isAlignedWithBlock(BlockPos pos, float maxAngleDeg) {
        return CameraController.isAlignedWithPoint(
                automaton, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, maxAngleDeg, maxAngleDeg);
    }

    public void lookAtBlockFace(BlockPos pos) {
        setActionLookLock(2);
        CameraController.lookAtBlockPoint(automaton, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
    }

    public void lookAtBlockFace(BlockPos pos, EnumFacing face) {
        setActionLookLock(2);
        CameraController.lookAtBlockPoint(
                automaton,
                pos.getX() + 0.5D + face.getXOffset() * 0.5D,
                pos.getY() + 0.5D + face.getYOffset() * 0.5D,
                pos.getZ() + 0.5D + face.getZOffset() * 0.5D);
    }

    public void snapLook(float yaw, float pitch) {
        setActionLookLock(2);
        CameraController.snapLook(automaton, yaw, pitch);
    }

    public void lookSmoothlyAt(double targetX, double targetY, double targetZ) {
        setActionLookLock(2);
        CameraController.lookSmoothlyAt(automaton, targetX, targetY, targetZ, pace);
    }
}
