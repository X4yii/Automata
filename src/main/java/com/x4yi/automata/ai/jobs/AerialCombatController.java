package com.x4yi.automata.ai.jobs;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

import javax.annotation.Nullable;

import net.minecraft.entity.EntityFlying;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.boss.EntityDragon;
import net.minecraft.entity.boss.EntityWither;
import net.minecraft.entity.monster.EntityBlaze;
import net.minecraft.entity.monster.EntityEnderman;
import net.minecraft.entity.monster.EntitySpider;
import net.minecraft.entity.monster.EntityVex;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.UtilityArbiter;
import com.x4yi.automata.compat.ModCompatBridge;
import com.x4yi.automata.compat.flight.FlightProviderRegistry;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.CellClassifier;
import com.x4yi.automata.movement.FlightController;
import com.x4yi.automata.movement.SwimController;
import com.x4yi.automata.navigation.BlockCellType;

public final class AerialCombatController {

    public enum AerialTactic {
        GROUND_ONLY,
        TACTICAL_LAND_TO_ENGAGE,
        EMERGENCY_LAND_LOW_SATIATION,
        AERIAL_RETREAT_LOW_HEALTH,
        AIR_VS_AIR_DOGFIGHT,
        AERIAL_RANGED_OVERWATCH
    }

    public static final class CombatUtilitySnapshot {
        public boolean hasUsableFlight;
        public boolean canFly;
        public boolean canSafeLand;
        public boolean hasOpenSkyHeadroom;
        public boolean currentlyAirborne;
        public boolean targetAirborne;
        public boolean lowHealth;
        public boolean cornered;
        public boolean hasReadyRanged;
        public boolean canOverwatchTarget;
        public boolean hasOverwatchSatiation;
        public boolean lineOfFireObstructed;
        public double distSq;
        public int nearbyEnemyCount;
        public int nearbyGroundAllies;
        public int nearbyAerialAllies;

        public void reset() {
            hasUsableFlight = false;
            canFly = false;
            canSafeLand = false;
            hasOpenSkyHeadroom = false;
            currentlyAirborne = false;
            targetAirborne = false;
            lowHealth = false;
            cornered = false;
            hasReadyRanged = false;
            canOverwatchTarget = false;
            hasOverwatchSatiation = false;
            lineOfFireObstructed = false;
            distSq = 0.0D;
            nearbyEnemyCount = 0;
            nearbyGroundAllies = 0;
            nearbyAerialAllies = 0;
        }
    }

    public static final int MIN_TAKEOFF_HEADROOM_BLOCKS = 3;
    private static final double AIRBORNE_FALL_MOTION_THRESHOLD = -0.08D;
    private static final float DIVING_FLYER_MAX_FALL_DIST = 2.5F;
    private static final double EMERGENCY_LAND_LOOK_DY = 2.0D;
    private static final float EMERGENCY_LAND_TURN_DEG = 16.0F;
    private static final double EMERGENCY_LAND_GLIDE_THRUST = 0.055D;
    private static final double TACTICAL_LAND_GLIDE_THRUST = 0.075D;
    private static final float LOW_HEALTH_RETREAT_RATIO = CombatTuning.LOW_HEALTH_RETREAT_RATIO;
    private static final double RETREAT_ESCAPE_DIST = 12.0D;
    private static final double RETREAT_CLIMB_DY = 4.0D;
    private static final float RETREAT_TURN_DEG = 26.0F;
    private static final double MIN_ESCAPE_DIR_LEN = 0.05D;
    private static final String DEC_EMERGENCY_LAND = "Aerial emergency landing";
    private static final String DEC_TACTICAL_LAND = "Aerial tactical landing";
    private static final String DEC_RETREAT = "Aerial low-health retreat";
    private static final String DEC_EVADE = "Aerial emergency evade";

    private static final UtilityArbiter<AerialTactic, CombatUtilitySnapshot> ARBITER;

    static {
        Map<AerialTactic, ToDoubleFunction<CombatUtilitySnapshot>> scorers = new EnumMap<>(AerialTactic.class);
        scorers.put(AerialTactic.EMERGENCY_LAND_LOW_SATIATION, AerialCombatController::scoreEmergencyLand);
        scorers.put(AerialTactic.AERIAL_RETREAT_LOW_HEALTH, AerialCombatController::scoreAerialRetreat);
        scorers.put(AerialTactic.AIR_VS_AIR_DOGFIGHT, AerialCombatController::scoreAirDogfight);
        scorers.put(AerialTactic.AERIAL_RANGED_OVERWATCH, AerialCombatController::scoreAerialOverwatch);
        scorers.put(AerialTactic.TACTICAL_LAND_TO_ENGAGE, AerialCombatController::scoreTacticalLand);
        scorers.put(AerialTactic.GROUND_ONLY, AerialCombatController::scoreGroundOnly);
        ARBITER = new UtilityArbiter<>(AerialTactic.class, scorers);
    }

    private AerialCombatController() {}

    private static double scoreEmergencyLand(CombatUtilitySnapshot s) {
        return (s.hasUsableFlight && !s.canFly && s.currentlyAirborne && s.canSafeLand)
                ? CombatTuning.TACTIC_SCORE_EMERGENCY_LAND
                : 0.0D;
    }

    private static double scoreAerialRetreat(CombatUtilitySnapshot s) {
        if (!s.hasUsableFlight || !s.canFly || !s.lowHealth || (!s.currentlyAirborne && !s.hasOpenSkyHeadroom)) {
            return 0.0D;
        }
        return CombatTuning.TACTIC_SCORE_AERIAL_RETREAT
                + (s.cornered ? CombatTuning.TACTIC_SCORE_AERIAL_RETREAT_CORNERED_BONUS : 0.0D);
    }

    private static double scoreAirDogfight(CombatUtilitySnapshot s) {
        if (!s.hasUsableFlight || !s.canFly || !s.targetAirborne || (!s.currentlyAirborne && !s.hasOpenSkyHeadroom)) {
            return 0.0D;
        }
        return CombatTuning.TACTIC_SCORE_AIR_DOGFIGHT;
    }

    private static double scoreAerialOverwatch(CombatUtilitySnapshot s) {
        if (!s.hasUsableFlight
                || !s.canFly
                || !s.hasReadyRanged
                || !s.canOverwatchTarget
                || !s.hasOverwatchSatiation
                || (!s.currentlyAirborne && !s.hasOpenSkyHeadroom)) {
            return 0.0D;
        }
        double score = 0.0D;
        score += Math.min(s.nearbyEnemyCount, CombatTuning.OVERWATCH_ENEMY_CAP) * CombatTuning.OVERWATCH_ENEMY_WEIGHT;
        int crowding = Math.min(s.nearbyGroundAllies + s.nearbyAerialAllies, CombatTuning.OVERWATCH_ALLY_CROWD_CAP);
        score += crowding * CombatTuning.OVERWATCH_ALLY_CROWD_WEIGHT;
        if (s.lineOfFireObstructed) {
            score += CombatTuning.OVERWATCH_OBSTRUCTED_BONUS;
        }
        double closePressure = MathHelper.clamp(
                (CombatTuning.OVERWATCH_CLOSE_RANGE_START_SQ - s.distSq) / CombatTuning.OVERWATCH_CLOSE_RANGE_SPAN_SQ,
                0.0D,
                1.0D);
        score += closePressure * CombatTuning.OVERWATCH_CLOSE_PRESSURE_WEIGHT;
        if (s.cornered) {
            score += CombatTuning.OVERWATCH_CORNERED_BONUS;
        }
        if (s.nearbyGroundAllies >= 1 && s.nearbyEnemyCount >= 2) {
            score += CombatTuning.OVERWATCH_MIXED_SQUAD_BONUS;
        }
        return Math.min(CombatTuning.TACTIC_SCORE_OVERWATCH_MAX, score);
    }

    private static double scoreTacticalLand(CombatUtilitySnapshot s) {
        if (!s.hasUsableFlight || !s.currentlyAirborne || !s.canSafeLand || s.targetAirborne) {
            return 0.0D;
        }
        return CombatTuning.TACTIC_SCORE_TACTICAL_LAND;
    }

    private static double scoreGroundOnly(CombatUtilitySnapshot s) {
        return s.currentlyAirborne ? CombatTuning.TACTIC_SCORE_GROUND_FALLBACK : CombatTuning.TACTIC_SCORE_GROUND_BASE;
    }

    public static AerialTactic selectTactic(
            CombatUtilitySnapshot snapshot,
            @Nullable AerialTactic currentTactic) {
        return ARBITER.selectBest(
                snapshot,
                currentTactic,
                CombatTuning.DOMAIN_HYSTERESIS_BONUS,
                CombatTuning.DOMAIN_CRITICAL_OVERRIDE_SCORE,
                AerialTactic.GROUND_ONLY);
    }

    public static AerialTactic selectTactic(
            boolean hasUsableFlight,
            boolean canFly,
            boolean hasOpenSkyHeadroom,
            boolean targetAirborne,
            boolean currentlyAirborne) {
        return selectTactic(hasUsableFlight, canFly, hasOpenSkyHeadroom, targetAirborne, currentlyAirborne, false);
    }

    public static AerialTactic selectTactic(
            boolean hasUsableFlight,
            boolean canFly,
            boolean hasOpenSkyHeadroom,
            boolean targetAirborne,
            boolean currentlyAirborne,
            boolean lowHealth) {
        CombatUtilitySnapshot s = new CombatUtilitySnapshot();
        s.hasUsableFlight = hasUsableFlight;
        s.canFly = canFly;
        s.canSafeLand = hasUsableFlight;
        s.hasOpenSkyHeadroom = hasOpenSkyHeadroom;
        s.currentlyAirborne = currentlyAirborne;
        s.targetAirborne = targetAirborne;
        s.lowHealth = lowHealth;
        return selectTactic(s, null);
    }

    public static boolean hasOpenSkyHeadroom(WorldServer world, BlockPos pos) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        return hasOpenSkyHeadroom(world, pos.getX(), pos.getY(), pos.getZ(), cursor);
    }

    static boolean hasOpenSkyHeadroom(
            WorldServer world,
            int bx,
            int by,
            int bz,
            BlockPos.MutableBlockPos cursor) {
        for (int dy = 1; dy <= MIN_TAKEOFF_HEADROOM_BLOCKS; dy++) {
            cursor.setPos(bx, by + dy, bz);
            if (!world.isBlockLoaded(cursor) || !CellClassifier.isPassable(world, cursor)) {
                return false;
            }
        }
        return true;
    }

    public static boolean isAerialEnemy(WorldServer world, EntityLivingBase target) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        return isAerialEnemy(world, target, cursor);
    }

    static boolean isAerialEnemy(WorldServer world, EntityLivingBase target, BlockPos.MutableBlockPos cursor) {
        if (ModCompatBridge.isModdedFlying(target)
                || target instanceof EntityFlying
                || target instanceof EntityBlaze
                || target instanceof EntityWither
                || target instanceof EntityDragon
                || target instanceof EntityVex
                || target.hasNoGravity()) {
            return true;
        }
        if (target.onGround || target.isInWater() || target.isInLava() || target.isOnLadder()) {
            return false;
        }
        if (target instanceof EntitySpider && target.collidedHorizontally) {
            return false;
        }
        int tx = MathHelper.floor(target.posX);
        int ty = MathHelper.floor(target.posY);
        int tz = MathHelper.floor(target.posZ);
        int requiredAirBelow = target.motionY < AIRBORNE_FALL_MOTION_THRESHOLD ? 3 : 2;
        if (target.motionY < AIRBORNE_FALL_MOTION_THRESHOLD
                && target.fallDistance >= 6.0F
                && Math.hypot(target.motionX, target.motionZ) < 0.25D) {
            return false;
        }
        for (int drop = 1; drop <= requiredAirBelow; drop++) {
            cursor.setPos(tx, ty - drop, tz);
            if (!world.isBlockLoaded(cursor)) {
                return true;
            }
            if (CellClassifier.classify(world, cursor, world.getBlockState(cursor)) != BlockCellType.AIR) {
                return false;
            }
        }
        return true;
    }

    public static void tickSafeGlideDescent(AutomatonAIContext ctx, EntityAutomaton bot) {
        WorldServer world = ctx.getWorld();
        CombatJobSupport.CombatTacticsState state = ctx.getCombatTacticsState();
        CombatJobSupport.cancelBowDraw(bot);
        bot.getFlightController().armGlideDescent();
        if (AerialFlightManeuvers.findSafeEmergencyLandingPointCached(
                world, bot, state, ctx.getWorldTime(), state.aerialPredScratch)) {
            FlightController.steerToward(
                    bot,
                    state.aerialPredScratch[0],
                    state.aerialPredScratch[1],
                    state.aerialPredScratch[2],
                    EMERGENCY_LAND_TURN_DEG,
                    1.0F);
            FlightController.applyHorizontalGlideThrust(
                    bot, state.aerialPredScratch[0], state.aerialPredScratch[2], EMERGENCY_LAND_GLIDE_THRUST);
        } else {
            FlightController.steerToward(
                    bot, bot.posX, bot.posY - EMERGENCY_LAND_LOOK_DY, bot.posZ, EMERGENCY_LAND_TURN_DEG, 1.0F);
        }
        ctx.recordDecision("COMBAT", DEC_EMERGENCY_LAND);
    }

    private static void tickTacticalLandToEngage(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state,
            WorldServer world) {
        CombatJobSupport.cancelBowDraw(bot);
        MeleeCombatController.equipShieldIfAvailable(bot);
        TacticalUtilityController.updateShieldDefense(ctx, bot, target, bot.getDistanceSq(target));
        bot.getFlightController().armGlideDescent();
        if (AerialFlightManeuvers.findTacticalLandingPointNearTargetCached(
                world, bot, target.posX, target.posY, target.posZ, state, ctx.getWorldTime(), state.aerialPredScratch)) {
            FlightController.steerToward(
                    bot,
                    state.aerialPredScratch[0],
                    state.aerialPredScratch[1],
                    state.aerialPredScratch[2],
                    EMERGENCY_LAND_TURN_DEG,
                    1.0F);
            FlightController.applyHorizontalGlideThrust(
                    bot, state.aerialPredScratch[0], state.aerialPredScratch[2], TACTICAL_LAND_GLIDE_THRUST);
        } else {
            FlightController.steerToward(
                    bot, target.posX, bot.posY - EMERGENCY_LAND_LOOK_DY, target.posZ, EMERGENCY_LAND_TURN_DEG, 1.0F);
            FlightController.applyHorizontalGlideThrust(bot, target.posX, target.posZ, EMERGENCY_LAND_GLIDE_THRUST);
        }
        ctx.recordDecision("COMBAT", DEC_TACTICAL_LAND);
    }

    public static boolean tryAerialLowHealthRetreat(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            @Nullable EntityLivingBase target,
            ThreatFieldEvaluator.ThreatAssessment threats,
            long now) {
        if (!FlightProviderRegistry.canFly(bot)) {
            return false;
        }
        WorldServer world = ctx.getWorld();
        CombatJobSupport.CombatTacticsState state = ctx.getCombatTacticsState();
        if (bot.onGround && !hasOpenSkyHeadroom(
                world, MathHelper.floor(bot.posX), MathHelper.floor(bot.posY), MathHelper.floor(bot.posZ), state.aerialPosScratch)) {
            return false;
        }
        CombatJobSupport.cancelBowDraw(bot);
        MeleeCombatController.equipShieldIfAvailable(bot);
        if (target != null) {
            TacticalUtilityController.updateShieldDefense(ctx, bot, target, bot.getDistanceSq(target));
        }

        double dirX;
        double dirZ;
        if (threats.hasEscapeVector()) {
            dirX = threats.escapeX();
            dirZ = threats.escapeZ();
        } else if (target != null) {
            double dx = bot.posX - target.posX;
            double dz = bot.posZ - target.posZ;
            double len = Math.sqrt(dx * dx + dz * dz);
            dirX = len > MIN_ESCAPE_DIR_LEN ? dx / len : 1.0D;
            dirZ = len > MIN_ESCAPE_DIR_LEN ? dz / len : 0.0D;
        } else {
            double yawRad = Math.toRadians(bot.rotationYaw + 90.0D);
            dirX = Math.cos(yawRad);
            dirZ = Math.sin(yawRad);
        }
        double baseY = target != null ? Math.max(bot.posY, target.posY + target.height) : bot.posY;
        flyEscapeVector(world, ctx, bot, state, dirX, dirZ, baseY, now, DEC_RETREAT);
        return true;
    }

    public static boolean flyAwayFromThreat(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            net.minecraft.entity.Entity threat,
            long now) {
        double dx = bot.posX - threat.posX;
        double dz = bot.posZ - threat.posZ;
        double len = Math.sqrt(dx * dx + dz * dz);
        double dirX = len > MIN_ESCAPE_DIR_LEN ? dx / len : 1.0D;
        double dirZ = len > MIN_ESCAPE_DIR_LEN ? dz / len : 0.0D;
        return flyAwayAlongVector(ctx, bot, dirX, dirZ, now);
    }

    public static boolean flyAwayAlongVector(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            double dirX,
            double dirZ,
            long now) {
        if (!FlightProviderRegistry.canFly(bot)) {
            return false;
        }
        CombatJobSupport.CombatTacticsState state = ctx.getCombatTacticsState();
        if (!bot.isFlightActive() && !hasOpenSkyHeadroom(
                ctx.getWorld(), MathHelper.floor(bot.posX), MathHelper.floor(bot.posY), MathHelper.floor(bot.posZ), state.aerialPosScratch)) {
            return false;
        }
        flyEscapeVector(ctx.getWorld(), ctx, bot, state, dirX, dirZ, bot.posY, now, DEC_EVADE);
        return true;
    }

    private static void flyEscapeVector(
            WorldServer world,
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            CombatJobSupport.CombatTacticsState state,
            double dirX,
            double dirZ,
            double baseY,
            long now,
            String decision) {
        double goalX = bot.posX + dirX * RETREAT_ESCAPE_DIST;
        double goalZ = bot.posZ + dirZ * RETREAT_ESCAPE_DIST;
        double goalY = AerialFlightManeuvers.clampSafeAerialY(
                world, goalX, baseY + RETREAT_CLIMB_DY, goalZ, state.aerialPosScratch);
        AerialFlightManeuvers.flyTowardAnchor3D(
                world, bot, now, goalX, goalY, goalZ, false, RETREAT_TURN_DEG, state.aerialPosScratch);
        ctx.recordDecision("COMBAT", decision);
    }

    public static boolean tickAerialCombat(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state) {
        FlightController flight = bot.getFlightController();
        if (!FlightProviderRegistry.hasUsableFlight(bot) || bot.isInWater() || bot.isInLava() || bot.isRiding()) {
            flight.setFlying(false);
            state.activeCombatTactic = AerialTactic.GROUND_ONLY;
            return false;
        }

        WorldServer world = ctx.getWorld();
        long now = ctx.getWorldTime();
        boolean rawTargetAirborne = isAerialEnemy(world, target, state.aerialPosScratch);
        boolean currentlyAirborne = flight.isEffectivelyAirborne(bot);
        if (rawTargetAirborne) {
            state.targetGroundedTicks = 0;
        } else {
            state.targetGroundedTicks++;
        }
        boolean targetAirborne = rawTargetAirborne
                || (currentlyAirborne && state.targetGroundedTicks < CombatTuning.TARGET_GROUNDED_HYSTERESIS_TICKS);

        ThreatFieldEvaluator.ThreatAssessment threats = ctx.getCachedThreatAssessment();
        int groundAllies = 0;
        int aerialAllies = 0;
        List<EntityLivingBase> friendlies = ctx.getNearbyFriendlies(16.0D);
        for (int i = 0, n = friendlies.size(); i < n; i++) {
            EntityLivingBase other = friendlies.get(i);
            if (other instanceof EntityAutomaton ally && ally != bot && ally.isEntityAlive() && !ally.isDowned()) {
                if (ally.isFlightActive()) {
                    aerialAllies++;
                } else {
                    groundAllies++;
                }
            }
        }

        CombatUtilitySnapshot snap = state.aerialUtilitySnapshot;
        snap.reset();
        snap.hasUsableFlight = true;
        snap.canFly = FlightProviderRegistry.canFly(bot);
        snap.canSafeLand = FlightProviderRegistry.canSafeLand(bot);
        snap.hasOpenSkyHeadroom = hasOpenSkyHeadroom(
                world, MathHelper.floor(bot.posX), MathHelper.floor(bot.posY), MathHelper.floor(bot.posZ), state.aerialPosScratch);
        snap.currentlyAirborne = currentlyAirborne;
        snap.targetAirborne = targetAirborne;
        snap.lowHealth = bot.getHealthRatio() < LOW_HEALTH_RETREAT_RATIO;
        snap.cornered = threats.cornered();
        snap.hasReadyRanged = RangedCombatController.hasReadyRangedWeapon(bot);
        snap.canOverwatchTarget = !(target instanceof EntityEnderman) && !SwimController.isSubmergedForRanged(bot);
        snap.hasOverwatchSatiation = bot.getHunger() >= CombatTuning.OVERWATCH_MIN_HUNGER;
        snap.lineOfFireObstructed = state.obstructedTicks > 0;
        snap.distSq = bot.getDistanceSq(target);
        snap.nearbyEnemyCount = threats.enemyCount();
        snap.nearbyGroundAllies = groundAllies;
        snap.nearbyAerialAllies = aerialAllies;

        AerialTactic candidate = selectTactic(snap, state.activeCombatTactic);
        boolean criticalOverride = ARBITER.score(candidate, snap) >= CombatTuning.DOMAIN_CRITICAL_OVERRIDE_SCORE;
        boolean stillCommitted = state.activeCombatTactic != null
                && state.activeCombatTactic != AerialTactic.GROUND_ONLY
                && now < state.tacticCommitUntilTick
                && ARBITER.score(state.activeCombatTactic, snap) > 0.0D;
        AerialTactic tactic = (!criticalOverride && stillCommitted) ? state.activeCombatTactic : candidate;
        if (tactic != state.activeCombatTactic) {
            if (tactic != AerialTactic.AERIAL_RANGED_OVERWATCH && tactic != AerialTactic.AIR_VS_AIR_DOGFIGHT) {
                state.aerialHoverGliding = false;
            }
            state.activeCombatTactic = tactic;
            state.tacticCommitUntilTick = tactic == AerialTactic.GROUND_ONLY
                    ? -1L
                    : now + CombatTuning.DOMAIN_TACTIC_COMMIT_TICKS;
        }

        return switch (tactic) {
            case GROUND_ONLY -> {
                if (flight.isFlying()) {
                    flight.setFlying(false);
                }
                yield false;
            }
            case TACTICAL_LAND_TO_ENGAGE -> {
                tickTacticalLandToEngage(ctx, bot, target, state, world);
                yield true;
            }
            case EMERGENCY_LAND_LOW_SATIATION -> {
                tickSafeGlideDescent(ctx, bot);
                yield true;
            }
            case AERIAL_RETREAT_LOW_HEALTH -> tryAerialLowHealthRetreat(ctx, bot, target, threats, now);
            case AERIAL_RANGED_OVERWATCH -> {
                boolean handled = AerialRangedCombatHandler.tickAerialRanged(ctx, bot, target, state, snap.distSq, now, true);
                if (!handled) {
                    state.aerialHoverGliding = false;
                    state.tacticCommitUntilTick = -1L;
                    if (currentlyAirborne && snap.canSafeLand) {
                        state.activeCombatTactic = AerialTactic.TACTICAL_LAND_TO_ENGAGE;
                        tickTacticalLandToEngage(ctx, bot, target, state, world);
                        yield true;
                    }
                    state.activeCombatTactic = AerialTactic.GROUND_ONLY;
                }
                yield handled;
            }
            case AIR_VS_AIR_DOGFIGHT -> tickAirDogfight(ctx, bot, target, state, world, now);
        };
    }

    private static boolean tickAirDogfight(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state,
            WorldServer world,
            long now) {
        double distSq = bot.getDistanceSq(target);
        if (AerialMeleeCombatHandler.tryAerialVengeanceSlam(ctx, bot, target, state, world, distSq, now)) {
            return true;
        }
        if (!(target instanceof EntityEnderman) && RangedCombatController.hasReadyRangedWeapon(bot)) {
            if (AerialRangedCombatHandler.tickAerialRanged(ctx, bot, target, state, distSq, now, false)) {
                return true;
            }
        }
        return AerialMeleeCombatHandler.tickAerialMelee(ctx, bot, target, state, world, distSq, now);
    }
}
