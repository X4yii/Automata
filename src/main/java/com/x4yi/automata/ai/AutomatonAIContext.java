package com.x4yi.automata.ai;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nullable;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.WorldServer;
import net.minecraftforge.items.IItemHandlerModifiable;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.ai.jobs.CombatJobSupport;
import com.x4yi.automata.ai.jobs.JobBlockSupport;
import com.x4yi.automata.ai.jobs.RangedCombatController;
import com.x4yi.automata.ai.jobs.ThreatFieldEvaluator;
import com.x4yi.automata.ai.jobs.WeaponCombatProfile;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.IAutomatonContext;
import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.coordination.SquadRegistry;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.HumanMovementController;
import com.x4yi.automata.movement.MovementIntent;
import com.x4yi.automata.movement.MovementPace;
import com.x4yi.automata.movement.SquadSpacingController;
import com.x4yi.automata.navigation.NavigationSnapHelper;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathResult;
import com.x4yi.automata.navigation.PathfindingExecutor;
import com.x4yi.automata.navigation.PathfindingSettings;
import com.x4yi.automata.navigation.RiskAssessor;
import com.x4yi.automata.world.MiningProgressController;

public class AutomatonAIContext implements IAutomatonContext {

    static final long PENDING_PATH_TIMEOUT_TICKS = 200L;

    private final EntityAutomaton automaton;
    private final MiningProgressController miningController = new MiningProgressController();
    private final FailedGoalMemory failedGoals = new FailedGoalMemory();
    private final ContextPerceptionCache perception = new ContextPerceptionCache();
    private final DecisionTrace decisionTrace = new DecisionTrace();

    @Nullable private CombatJobSupport.CombatTacticsState combatTacticsState;
    @Nullable private CompletableFuture<PathResult> pendingPath;
    @Nullable private AtomicBoolean pendingCancel;
    private int pendingPathDimension = Integer.MIN_VALUE;
    private long pendingPathStartTick;
    @Nullable private BlockPos activeGoal;
    private long lastPathRequestTick;
    private boolean urgentMovement;
    private long reviveChannelStartTick = -1L;
    private int revivingTargetId = -1;
    private long logisticsBackoffUntilTick;
    private long sourceLogisticsBackoffUntilTick;
    private long lastPearlUseTick = -100L;
    @Nullable private BlockPos activeWaterDropPos;
    private long waterDropPlacedTick = -1L;
    private String statusMessage = "";
    private String activeWorkPhase = "IDLE";
    private String lastWorkStallReason = "NONE";
    @Nullable private BlockPos lastSafePos;
    private int lastSafeDimension = Integer.MIN_VALUE;
    @Nullable private SquadBlackboard cachedBoard;
    private int cachedBoardDimension = Integer.MIN_VALUE;
    @Nullable private UUID cachedBoardOwner;
    @Nullable private String cachedBoardChannel;
    @Nullable private BotLoadoutProfile cachedLoadoutProfile;
    @Nullable private Item cachedLoadoutMainItem;
    private long cachedLoadoutTick = Long.MIN_VALUE;
    @Nullable private Item cachedHeldProfileItem;
    private int cachedHeldProfileMeta = Integer.MIN_VALUE;
    @Nullable private WeaponCombatProfile cachedHeldProfile;

    public AutomatonAIContext(EntityAutomaton automaton) { this.automaton = automaton; }
    public EntityAutomaton getAutomaton() { return automaton; }
    public WorldServer getWorld() { return (WorldServer) automaton.world; }
    public AutomatonTaskConfig getTaskConfig() { return automaton.getTaskConfig(); }
    public DecisionTrace getDecisionTrace() { return decisionTrace; }
    public void recordDecision(String category, String detail) { decisionTrace.record(getWorldTime(), category, detail); }
    public HumanMovementController getMovement() { return automaton.getMovementController(); }
    public MiningProgressController getMiningController() { return miningController; }
    public long getWorldTime() { return automaton.world.getTotalWorldTime(); }
    @Nullable public SquadBlackboard getCachedBlackboard() { return cachedBoard; }
    @Nullable public BlockPos getActiveGoal() { return activeGoal; }
    public void setUrgentMovement(boolean urgentMovement) { this.urgentMovement = urgentMovement; }
    public boolean isUrgentMovement() { return urgentMovement; }
    public int getRevivingTargetId() { return revivingTargetId; }
    public boolean hasPendingPath() { return pendingPath != null; }
    public boolean isInActiveCombat() { return combatTacticsState != null && combatTacticsState.activeTargetId >= 0; }
    public String getActiveWorkPhase() { return activeWorkPhase; }
    public String getLastWorkStallReason() { return lastWorkStallReason; }
    public void updateWorkTelemetry(String phase, String stallReason) {
        this.activeWorkPhase = phase == null ? "IDLE" : phase;
        this.lastWorkStallReason = stallReason == null ? "NONE" : stallReason;
    }

    public void recordSafePos(BlockPos pos) {
        if (pos != null && pos.getY() >= 1) {
            this.lastSafePos = pos.toImmutable();
            this.lastSafeDimension = automaton.world.provider.getDimension();
        }
    }

    @Nullable public BlockPos getLastSafePos() {
        return (lastSafePos != null && lastSafeDimension == automaton.world.provider.getDimension()) ? lastSafePos : null;
    }

    public CombatJobSupport.CombatTacticsState getCombatTacticsState() {
        if (combatTacticsState == null) {
            combatTacticsState = CombatJobSupport.createTacticsState(automaton.getEntityId());
        }
        return combatTacticsState;
    }

    public BotLoadoutProfile getLoadoutProfile() {
        long now = getWorldTime();
        Item currentMain = automaton.getHeldItemMainhand().getItem();
        if (cachedLoadoutProfile != null && now - cachedLoadoutTick < 10L && currentMain == cachedLoadoutMainItem) {
            return cachedLoadoutProfile;
        }
        cachedLoadoutProfile = BotLoadoutProfile.scan(automaton);
        cachedLoadoutMainItem = currentMain;
        cachedLoadoutTick = now;
        return cachedLoadoutProfile;
    }

    public void invalidateLoadoutProfile() { cachedLoadoutTick = Long.MIN_VALUE; cachedHeldProfile = null; }

    public WeaponCombatProfile getHeldWeaponProfile() {
        ItemStack held = automaton.getHeldItemMainhand();
        Item item = held.getItem();
        int meta = held.getHasSubtypes() ? held.getMetadata() : 0;
        if (cachedHeldProfile != null && item == cachedHeldProfileItem && meta == cachedHeldProfileMeta) {
            return cachedHeldProfile;
        }
        cachedHeldProfile = WeaponCombatProfile.resolve(held);
        cachedHeldProfileItem = item;
        cachedHeldProfileMeta = meta;
        return cachedHeldProfile;
    }

    public SquadBlackboard getBlackboard() {
        int dim = automaton.world.provider.getDimension();
        UUID owner = automaton.getOwnerUuid();
        String channel = automaton.getTaskConfig().getSquadChannel();
        if (cachedBoard != null && dim == cachedBoardDimension
                && Objects.equals(owner, cachedBoardOwner) && Objects.equals(channel, cachedBoardChannel)) {
            return cachedBoard;
        }
        cachedBoard = SquadRegistry.getBoard(dim, owner, channel);
        cachedBoardDimension = dim;
        cachedBoardOwner = owner;
        cachedBoardChannel = channel;
        return cachedBoard;
    }

    public void computeAllySeparation(double minGapBlocks, double[] outXz) { perception.computeAllySeparation(automaton, getWorldTime(), minGapBlocks, outXz); }
    static void accumulateSeparationStep(double selfX, double selfZ, double selfHalfW, int selfId, double otherX, double otherZ, double otherHalfW, int otherId, double minGapBlocks, double[] outXz) {
        ContextPerceptionCache.accumulateSeparationStep(selfX, selfZ, selfHalfW, selfId, otherX, otherZ, otherHalfW, otherId, minGapBlocks, outXz);
    }
    public List<EntityLivingBase> getNearbyLivingEntities(double radius) { return perception.getNearbyLivingEntities(automaton, getWorldTime(), radius); }
    public List<Entity> getNearbyEntities(double radius) { return perception.getNearbyEntities(automaton, getWorldTime(), radius); }
    public List<Entity> getNearbyHazardAndProjectileEntities(double radius) { return perception.getNearbyHazardAndProjectileEntities(automaton, getWorldTime(), radius); }
    public int countNearbyAlliedAutomata(double radius) { return perception.countNearbyAlliedAutomata(automaton, getWorldTime(), radius); }
    public List<EntityLivingBase> getNearbyFriendlies(double radius) { return perception.getNearbyFriendlies(automaton, getWorldTime(), radius); }
    public boolean canSeeEntityCached(EntityLivingBase target) { return perception.canSeeEntityCached(automaton, getWorldTime(), target); }
    @Nullable public EntityLivingBase getCachedPrimaryTarget(long worldTime, double radius) { return perception.getCachedPrimaryTarget(worldTime, radius); }
    public boolean hasCachedPrimaryTargetForTick(long worldTime, double radius) { return perception.hasCachedPrimaryTargetForTick(worldTime, radius); }
    public void cachePrimaryTarget(long worldTime, double radius, @Nullable EntityLivingBase target) { perception.cachePrimaryTarget(worldTime, radius, target); }
    public List<EntityAutomaton> getScratchVulnerableAllies() { return perception.getScratchVulnerableAllies(); }
    public List<EntityAutomaton> getScratchHealthyAllies() { return perception.getScratchHealthyAllies(); }
    public ThreatFieldEvaluator.ThreatAssessment getCachedThreatAssessment() { return perception.getCachedThreatAssessment(this, automaton, getWorldTime()); }
    public boolean hasCachedExplosiveHazard(double radius) { return perception.hasCachedExplosiveHazard(this, getWorldTime(), radius); }
    static boolean isSnapshotReusable(long cachedTick, long currentTick, double cachedRadius, double requestedRadius) {
        return ContextPerceptionCache.isSnapshotReusable(cachedTick, currentTick, cachedRadius, requestedRadius);
    }

    public long advanceReviveChannel(int targetEntityId) {
        long now = getWorldTime();
        if (revivingTargetId != targetEntityId || reviveChannelStartTick < 0L) {
            revivingTargetId = targetEntityId;
            reviveChannelStartTick = now;
            return 0L;
        }
        return Math.max(0L, now - reviveChannelStartTick);
    }

    public void resetReviveChannel() { revivingTargetId = -1; reviveChannelStartTick = -1L; }
    public boolean isGoalOnCooldown(BlockPos goal, long now) { return failedGoals.isGoalOnCooldown(goal, now); }
    public void recordFailedGoal(BlockPos goal, long now) { failedGoals.recordFailedGoal(goal, now); }
    public void clearFailedGoal(BlockPos goal) { failedGoals.clearFailedGoal(goal); }
    public void clearAllFailedGoals() { failedGoals.clearAllFailedGoals(); }
    public void recordMovementFailure(long packedPos, long now) { failedGoals.recordMovementFailure(packedPos, now, 65.0F); }
    public void recordMovementFailure(long packedPos, long now, float delta) { failedGoals.recordMovementFailure(packedPos, now, delta); }
    public boolean isLogisticsOnBackoff(long now) { return now < logisticsBackoffUntilTick; }
    public void triggerLogisticsBackoff(long now, long durationTicks) { this.logisticsBackoffUntilTick = Math.max(this.logisticsBackoffUntilTick, now + durationTicks); }
    public boolean isSourceLogisticsOnBackoff(long now) { return now < sourceLogisticsBackoffUntilTick; }
    public void triggerSourceLogisticsBackoff(long now, long durationTicks) { this.sourceLogisticsBackoffUntilTick = Math.max(this.sourceLogisticsBackoffUntilTick, now + durationTicks); }
    public boolean canUseEnderPearl(long now) { return now - lastPearlUseTick >= 40L; }
    public void markEnderPearlUsed(long now) { this.lastPearlUseTick = now; }
    public void requestPathTo(BlockPos goal, boolean urgent) { requestPathTo(goal, urgent, PathfindingSettings.DEFAULT_MAX_NODES); }
    public void requestPathTo(BlockPos goal, boolean urgent, int maxNodes) { requestPathInternal(goal, urgent, maxNodes, null); }
    public void requestPathTo(BlockPos goal, boolean urgent, PathfindingSettings explicitSettings) { requestPathInternal(goal, urgent, explicitSettings.maxExpandedNodes(), explicitSettings); }
    static PathResult resolvePendingPathResult(CompletableFuture<PathResult> future) { return ContextNavigationHelper.resolvePendingPathResult(future); }
    static int computePathChunkRadius(double distanceBlocks) { return ContextNavigationHelper.computePathChunkRadius(distanceBlocks); }
    static int computePathBudget(double distanceBlocks, int requestedMaxNodes) { return ContextNavigationHelper.computePathBudget(distanceBlocks, requestedMaxNodes); }

    public void pollPendingPath() {
        if (pendingPath == null) return;
        if (automaton.world.provider.getDimension() != pendingPathDimension) {
            cancelPendingPath();
            activeGoal = null;
            return;
        }
        long now = getWorldTime();
        if (!pendingPath.isDone()) {
            if (now - pendingPathStartTick > PENDING_PATH_TIMEOUT_TICKS) {
                AutomataMod.LOGGER.warn("Pathfinding timed out after {} ticks for automaton {} (#{}) toward {}",
                        now - pendingPathStartTick, automaton.getName(), automaton.getEntityId(), activeGoal);
                if (activeGoal != null) recordFailedGoal(activeGoal, now);
                cancelPendingPath();
            }
            return;
        }
        CompletableFuture<PathResult> finished = pendingPath;
        boolean wasCancelled = pendingCancel != null && pendingCancel.get();
        pendingPath = null;
        pendingCancel = null;
        PathResult result = ContextNavigationHelper.resolvePendingPathResult(finished);
        if (!result.isEmpty() && result.getRequiredScaffoldBlocks() <= EquipmentSelector.countScaffoldBlocks(automaton)
                && ContextNavigationHelper.isPathPrefixValid(automaton, result, 4)) {
            if (activeGoal != null) {
                if (result.isComplete() || result.length() > 3) clearFailedGoal(activeGoal);
                else recordFailedGoal(activeGoal, now);
            }
            getMovement().setPath(result);
        } else if (activeGoal != null && !wasCancelled) {
            recordFailedGoal(activeGoal, now);
        }
    }

    private void requestPathInternal(BlockPos goal, boolean urgent, int maxNodes, @Nullable PathfindingSettings explicitSettings) {
        boolean wasUrgent = this.urgentMovement;
        this.urgentMovement = urgent;
        long now = getWorldTime();
        long stuckWaypoint = getMovement().consumeLastStuckWaypoint();
        if (stuckWaypoint != Long.MIN_VALUE) recordMovementFailure(stuckWaypoint, now);
        long stuckKey = getMovement().getLastStuckGoal();
        if (stuckKey != Long.MIN_VALUE) {
            getMovement().clearLastStuckGoal();
            BlockPos stuckGoal = new BlockPos(PackedPos.unpackX(stuckKey), PackedPos.unpackY(stuckKey), PackedPos.unpackZ(stuckKey));
            if (!isGoalOnCooldown(stuckGoal, now)) { recordFailedGoal(stuckGoal, now); lastPathRequestTick = 0L; }
        }
        BlockPos startPos = NavigationSnapHelper.snapStartPos(automaton.world, new BlockPos(
                MathHelper.floor(automaton.posX), MathHelper.floor(automaton.posY + 0.1D), MathHelper.floor(automaton.posZ)));
        BlockPos canonicalGoal = NavigationSnapHelper.snapGoalPos(automaton.world, goal, startPos);
        if (activeGoal != null && (activeGoal.equals(canonicalGoal) || activeGoal.distanceSq(canonicalGoal) <= 2.25D)
                && (getMovement().hasActivePath() || pendingPath != null)) return;
        if (isGoalOnCooldown(canonicalGoal, now)) return;
        boolean preemptiveUrgent = urgent && (!wasUrgent || activeGoal == null || activeGoal.distanceSq(canonicalGoal) > 16.0D);
        if (!preemptiveUrgent && pendingPath != null && (now - pendingPathStartTick) < 15L) return;
        if (!preemptiveUrgent && now - lastPathRequestTick < 10L && pendingPath != null) return;
        cancelPendingPath();
        activeGoal = canonicalGoal.toImmutable();
        lastPathRequestTick = now;
        goal = explicitSettings == null ? SquadSpacingController.spreadSharedGoal(
                automaton.world, canonicalGoal, automaton.getEntityId(), getNearbyFriendlies(12.0D)) : canonicalGoal;
        double dist = Math.sqrt(startPos.distanceSq(goal));
        int effectiveMaxNodes = ContextNavigationHelper.computePathBudget(dist, maxNodes);
        long maxDurationNanos = PathfindingSettings.DEFAULT_MAX_DURATION_NANOS;
        if (explicitSettings == null && dist <= 24.0D && combatTacticsState != null && combatTacticsState.activeTargetId >= 0) {
            effectiveMaxNodes = Math.min(effectiveMaxNodes, 2048);
            maxDurationNanos = PathfindingSettings.TACTICAL_MAX_DURATION_NANOS;
        }
        automaton.getChunkLoader().setExtraWorkChunk(goal);
        int scaffoldCount = EquipmentSelector.countScaffoldBlocks(automaton);
        PathfindingSettings settings = ContextNavigationHelper.buildSettings(
                automaton, getTaskConfig(), combatTacticsState, startPos, goal, scaffoldCount, effectiveMaxNodes, maxDurationNanos, explicitSettings);
        ContextNavigationHelper.ElectionOutcome election = ContextNavigationHelper.applyBuilderElection(
                this, automaton, combatTacticsState, settings, goal, dist, scaffoldCount, urgentMovement, now);
        boolean jobCritical = AutomatonBuiltInJobs.EXCAVATION.equals(getTaskConfig().getJobId())
                || AutomatonBuiltInJobs.MINE.equals(getTaskConfig().getJobId());
        RiskAssessor.RiskContext riskContext = new RiskAssessor.RiskContext(
                scaffoldCount, isInActiveCombat() ? 1 : 0, jobCritical, getMovement().getParkourFailedAttempts());
        AtomicBoolean cancelFlag = new AtomicBoolean(false);
        pendingCancel = cancelFlag;
        pendingPathDimension = automaton.world.provider.getDimension();
        pendingPathStartTick = now;
        pendingPath = PathfindingExecutor.submitServerPath(
                automaton.world, startPos, goal, ContextNavigationHelper.computePathChunkRadius(dist),
                election.settings(), cancelFlag,
                failedGoals.snapshotActivePenalties(automaton, getNearbyHazardAndProjectileEntities(12.0D), now),
                riskContext, election.followerCount());
    }

    public void stopNavigation() { cancelPendingPath(); activeGoal = null; urgentMovement = false; getMovement().clearPath(true); automaton.getNavigator().clearPath(); }
    public void stopGroundNavigation() { cancelPendingPath(); activeGoal = null; urgentMovement = false; getMovement().clearPath(false); automaton.getNavigator().clearPath(); }
    public void pauseNavigationForDirectControl() { getMovement().pausePathForDirectControl(); }
    @Override public void pauseMovement() { pauseNavigationForDirectControl(); }
    @Override public MovementPace getMovementPace() { return getMovement().getPace(); }
    @Override public void setMovementPace(MovementPace pace) { getMovement().setPace(pace); }
    public void nudgeUnstick() {
        cancelPendingPath(); activeGoal = null; clearAllFailedGoals();
        logisticsBackoffUntilTick = 0L; sourceLogisticsBackoffUntilTick = 0L; urgentMovement = false; getMovement().nudgeUnstick();
    }
    public void resetMining() { if (automaton.world instanceof WorldServer ws) miningController.reset(ws, automaton); }
    public void cancelPendingPath() { if (pendingCancel != null) { pendingCancel.set(true); pendingCancel = null; } pendingPath = null; }

    public MovementIntent resolveMovementIntent() {
        if (automaton.getBrain() != null && automaton.getBrain().getActiveBehavior() == UtilityBrainArbiter.BrainBehavior.SURVIVAL) return MovementIntent.SURVIVAL;
        if (isInActiveCombat()) {
            return (getHeldWeaponProfile().getRole() == WeaponCombatProfile.CombatRole.RANGED
                    || (EquipmentSelector.isBowItem(automaton.getHeldItemMainhand()) && RangedCombatController.hasReadyRangedWeapon(automaton)))
                    ? MovementIntent.COMBAT_KITE : MovementIntent.COMBAT_ENGAGE;
        }
        if (getMovement().getConstructionSession().isActivelyConstructing()) return MovementIntent.BUILD;
        return getMovement().isParkourActive() ? MovementIntent.PARKOUR : MovementIntent.TRAVEL;
    }

    @Override public void requestPath(BlockPos goal, PathfindingSettings settings, boolean allowCooldownBypass) {
        if (allowCooldownBypass) clearFailedGoal(goal);
        requestPathInternal(goal, false, settings != null ? settings.maxExpandedNodes() : PathfindingSettings.DEFAULT_MAX_NODES, settings);
    }
    @Override public void cancelMovement() { stopNavigation(); }
    @Override public void setStatusMessage(String status) { this.statusMessage = status == null ? "" : status; }
    @Override public String getStatusMessage() { return statusMessage; }
    @Override public IItemHandlerModifiable getCombinedInventory() { return automaton.getInventory().getCombinedInventory(); }
    @Override public boolean tryReserveBlock(BlockPos pos, boolean activelyBreaking, boolean canInteractNow, long ttlTicks) {
        return getBlackboard().tryReserveBlock(automaton.getEntityId(), pos, pos != null ? automaton.getDistanceSqToCenter(pos) : Double.POSITIVE_INFINITY, activelyBreaking, canInteractNow, getWorldTime(), ttlTicks);
    }
    @Override public void releaseBlock(BlockPos pos) { getBlackboard().releaseBlock(automaton.getEntityId(), pos); }
    @Override public boolean isBlockReservedByOther(BlockPos pos, boolean canInteractNow) {
        return getBlackboard().isReservedByOther(automaton.getEntityId(), pos, pos != null ? automaton.getDistanceSqToCenter(pos) : Double.POSITIVE_INFINITY, canInteractNow, getWorldTime());
    }
    @Override public boolean stepBreakBlock(BlockPos pos) { return miningController.stepBreakBlock(getWorld(), automaton, pos); }
    @Override public boolean isWithinReach(BlockPos pos) { return pos != null && JobBlockSupport.isWithinReach(automaton, pos); }
    @Override public long consumeStuckGoal() { long stuck = getMovement().getLastStuckGoal(); if (stuck != Long.MIN_VALUE) getMovement().clearLastStuckGoal(); return stuck; }
    public void setActiveWaterDrop(@Nullable BlockPos pos, long tick) { this.activeWaterDropPos = pos == null ? null : pos.toImmutable(); this.waterDropPlacedTick = tick; }
    @Nullable public BlockPos getActiveWaterDropPos() { return activeWaterDropPos; }
    public long getWaterDropPlacedTick() { return waterDropPlacedTick; }
    public void clearActiveWaterDrop() { this.activeWaterDropPos = null; this.waterDropPlacedTick = -1L; }
}
