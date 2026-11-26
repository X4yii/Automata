package com.x4yi.automata.ai.jobs;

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
import com.x4yi.automata.compat.ModCompatBridge;
import com.x4yi.automata.compat.flight.FlightProviderRegistry;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.CellClassifier;
import com.x4yi.automata.movement.FlightController;
import com.x4yi.automata.navigation.BlockCellType;

public final class AerialCombatController {

    public enum AerialTactic {
        GROUND_ONLY,
        EMERGENCY_LAND_LOW_SATIATION,
        AERIAL_RETREAT_LOW_HEALTH,
        AIR_VS_AIR_DOGFIGHT
    }

    public static final int MIN_TAKEOFF_HEADROOM_BLOCKS = 3;
    private static final double AIRBORNE_FALL_MOTION_THRESHOLD = -0.08D;
    private static final float DIVING_FLYER_MAX_FALL_DIST = 2.5F;
    private static final double EMERGENCY_LAND_LOOK_DY = 2.0D;
    private static final float EMERGENCY_LAND_TURN_DEG = 16.0F;
    private static final double EMERGENCY_LAND_GLIDE_THRUST = 0.055D;
    private static final float LOW_HEALTH_RETREAT_RATIO = CombatTuning.LOW_HEALTH_RETREAT_RATIO;
    private static final double RETREAT_ESCAPE_DIST = 12.0D;
    private static final double RETREAT_CLIMB_DY = 4.0D;
    private static final float RETREAT_TURN_DEG = 26.0F;
    private static final double MIN_ESCAPE_DIR_LEN = 0.05D;
    private static final String DEC_EMERGENCY_LAND = "Aerial emergency landing";
    private static final String DEC_RETREAT = "Aerial low-health retreat";
    private static final String DEC_EVADE = "Aerial emergency evade";

    private AerialCombatController() {}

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
        if (!hasUsableFlight) {
            return AerialTactic.GROUND_ONLY;
        }
        if (!canFly) {
            return currentlyAirborne ? AerialTactic.EMERGENCY_LAND_LOW_SATIATION : AerialTactic.GROUND_ONLY;
        }
        if (lowHealth && (currentlyAirborne || hasOpenSkyHeadroom)) {
            return AerialTactic.AERIAL_RETREAT_LOW_HEALTH;
        }
        if (!targetAirborne) {
            return AerialTactic.GROUND_ONLY;
        }
        if (!hasOpenSkyHeadroom && !currentlyAirborne) {
            return AerialTactic.GROUND_ONLY;
        }
        return AerialTactic.AIR_VS_AIR_DOGFIGHT;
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
        if (target.motionY < AIRBORNE_FALL_MOTION_THRESHOLD && target.fallDistance >= DIVING_FLYER_MAX_FALL_DIST) {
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

    public static boolean tryAerialLowHealthRetreat(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            @javax.annotation.Nullable EntityLivingBase target,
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
        if (!FlightProviderRegistry.hasUsableFlight(bot) || bot.isInWater() || bot.isInLava() || bot.isRiding()) {
            bot.getFlightController().setFlying(false);
            return false;
        }

        WorldServer world = ctx.getWorld();
        boolean canFly = FlightProviderRegistry.canFly(bot);
        boolean openSky = hasOpenSkyHeadroom(
                world, MathHelper.floor(bot.posX), MathHelper.floor(bot.posY), MathHelper.floor(bot.posZ), state.aerialPosScratch);
        boolean rawTargetAirborne = isAerialEnemy(world, target, state.aerialPosScratch);
        boolean currentlyAirborne = !bot.onGround && !bot.isInWater() && !bot.isInLava();
        if (rawTargetAirborne) {
            state.targetGroundedTicks = 0;
        } else {
            state.targetGroundedTicks++;
        }
        boolean targetAirborne = rawTargetAirborne || (currentlyAirborne && state.targetGroundedTicks < 10);
        boolean lowHealth = bot.getHealthRatio() < LOW_HEALTH_RETREAT_RATIO;
        long now = ctx.getWorldTime();

        AerialTactic tactic = selectTactic(true, canFly, openSky, targetAirborne, currentlyAirborne, lowHealth);
        FlightController flight = bot.getFlightController();
        switch (tactic) {
            case GROUND_ONLY:
                if (currentlyAirborne && FlightProviderRegistry.canSafeLand(bot)) {
                    tickSafeGlideDescent(ctx, bot);
                    return true;
                }
                flight.setFlying(false);
                return false;
            case EMERGENCY_LAND_LOW_SATIATION:
                tickSafeGlideDescent(ctx, bot);
                return true;
            case AERIAL_RETREAT_LOW_HEALTH:
                return tryAerialLowHealthRetreat(ctx, bot, target, ctx.getCachedThreatAssessment(), now);
            case AIR_VS_AIR_DOGFIGHT:
            default:
                return tickAirDogfight(ctx, bot, target, state, world, now);
        }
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
            if (AerialRangedCombatHandler.tickAerialRanged(ctx, bot, target, state, distSq, now)) {
                return true;
            }
        }
        return AerialMeleeCombatHandler.tickAerialMelee(ctx, bot, target, state, world, distSq, now);
    }
}
