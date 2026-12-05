package com.x4yi.automata.ai.jobs;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumHand;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.compat.ModdedWeaponCompat;
import com.x4yi.automata.compat.SpartanWeaponryCompat;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.world.FakePlayerService;

final class AerialRangedCombatHandler {

    private static final double BOW_IDEAL_RANGE = 16.0D;
    private static final double BOW_MIN_RANGE = 8.0D;
    private static final double BOW_MAX_RANGE = 24.0D;
    private static final double SKIRMISH_IDEAL_RANGE = 11.0D;
    private static final double SKIRMISH_MIN_RANGE = 6.0D;
    private static final double SKIRMISH_MAX_RANGE = 17.0D;
    private static final double KITE_ABORT_DRAW_DIST_SQ = 36.0D;
    private static final float RANGED_FLIGHT_TURN_DEG = 26.0F;
    private static final long BOW_CHARGE_TICKS = 20L;
    private static final long BOW_SHORT_CHARGE_TICKS = 12L;
    private static final long MIN_RANGED_CHARGE_TICKS = 4L;
    private static final long MIN_CROSSBOW_AIM_TICKS = 2L;
    private static final long MIN_CROSSBOW_RELOAD_TICKS = 10L;
    private static final double SHORT_CHARGE_DIST_SQ = 100.0D;
    private static final double BASE_PROJECTILE_SPEED = 3.0D;
    private static final double EYE_SHOOT_Y_OFFSET = 1.52D;
    private static final double TARGET_AIM_HEIGHT_RATIO = 0.55D;
    private static final int MAX_OBSTRUCTED_REPOSITION_TICKS = 18;
    private static final int OBSTRUCTED_FLIP_INTERVAL_TICKS = 45;
    private static final long POST_SHOT_BOW_COOLDOWN = 8L;
    private static final long POST_SHOT_BOOMERANG_COOLDOWN = 10L;
    private static final long POST_SHOT_TICK_WEAPON_COOLDOWN = 4L;
    private static final long POST_CROSSBOW_FIRE_COOLDOWN = 8L;
    private static final long POST_CROSSBOW_RELOAD_COOLDOWN = 4L;
    private static final String DEC_KITE = "Aerial ranged kite/orbit";
    private static final String DEC_REPOS = "Aerial ranged reposition";
    private static final String DEC_DRAW = "Aerial ranged draw";
    private static final String DEC_RELOAD = "Aerial crossbow reload";
    private static final String DEC_SHOT = "Aerial ranged shot";

    private AerialRangedCombatHandler() {}

    static boolean tickAerialRanged(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state,
            double distSq,
            long now,
            boolean overwatchMode) {
        if (!RangedAmmoResolver.equipRangedIfReady(bot)) {
            RangedCombatController.warnIfOnlyExplosiveArrows(ctx, bot, state, now);
            CombatJobSupport.cancelBowDraw(bot);
            return false;
        }

        ItemStack held = bot.getHeldItemMainhand();
        WeaponCombatProfile profile = WeaponCombatProfile.resolve(held);

        if (profile.getStyle() == WeaponCombatProfile.WeaponCombatStyle.THROWING_SKIRMISHER
                && SpartanWeaponryCompat.isThrowableWeapon(held)
                && SpartanWeaponryCompat.getRemainingThrowingAmmo(held) <= 0) {
            CombatJobSupport.cancelBowDraw(bot);
            return false;
        }

        boolean boomerangWaiting = false;
        if (profile.getStyle() == WeaponCombatProfile.WeaponCombatStyle.BOOMERANG_SKIRMISHER) {
            boolean inFlight = SpartanWeaponryCompat.hasBoomerangInFlight(bot);
            int remaining = SpartanWeaponryCompat.getRemainingThrowingAmmo(held);
            if (remaining <= 0 && !inFlight) {
                CombatJobSupport.cancelBowDraw(bot);
                return false;
            }
            boomerangWaiting = remaining <= 0 || inFlight;
        }

        boolean skirmish = profile.getStyle() == WeaponCombatProfile.WeaponCombatStyle.THROWING_SKIRMISHER
                || profile.getStyle() == WeaponCombatProfile.WeaponCombatStyle.BOOMERANG_SKIRMISHER;
        double idealRange = skirmish ? SKIRMISH_IDEAL_RANGE : BOW_IDEAL_RANGE;
        double minRange = skirmish ? SKIRMISH_MIN_RANGE : BOW_MIN_RANGE;
        double maxRange = skirmish ? SKIRMISH_MAX_RANGE : BOW_MAX_RANGE;

        if (distSq < 16.0D && bot.collidedHorizontally) {
            CombatJobSupport.cancelBowDraw(bot);
            return false;
        }

        WorldServer world = ctx.getWorld();
        boolean isCrossbow = SpartanWeaponryCompat.isCrossbow(held);
        boolean crossbowLoaded = isCrossbow && SpartanWeaponryCompat.isCrossbowLoaded(held);
        boolean reloadingCrossbow = isCrossbow && !crossbowLoaded;

        EntityLivingBase aimTarget = target;
        boolean obstructed = !reloadingCrossbow
                && (RangedCombatController.hasFriendlyInLineOfFire(ctx, bot, aimTarget)
                        || RangedCombatController.shouldHoldShotForCloseMeleeAlly(ctx, bot, aimTarget)
                        || !RangedCombatController.isBowArcClear(world, bot, aimTarget));
        if (obstructed) {
            state.obstructedTicks++;
            if (state.obstructedTicks > MAX_OBSTRUCTED_REPOSITION_TICKS) {
                EntityLivingBase alt = RangedCombatController.findAlternativeClearBowTarget(ctx, bot, aimTarget);
                if (alt != null
                        && CombatJobSupport.isTargetWithinLeash(state.leashAnchor, state.leashRadius, alt.posX, alt.posY, alt.posZ)
                        && (overwatchMode || AerialCombatController.isAerialEnemy(world, alt, state.aerialPosScratch))) {
                    ctx.getBlackboard().releaseTarget(bot.getEntityId(), target.getEntityId());
                    aimTarget = alt;
                    state.activeTargetId = alt.getEntityId();
                    distSq = bot.getDistanceSq(alt);
                    obstructed = false;
                    state.obstructedTicks = 0;
                }
            }
            if (obstructed && (state.obstructedTicks % OBSTRUCTED_FLIP_INTERVAL_TICKS) == 0) {
                state.strafeDir = -state.strafeDir;
            }
        } else {
            state.obstructedTicks = 0;
        }

        AerialFormationCoordinator.computeRangedSlot(
                ctx, bot, aimTarget, state, idealRange, minRange, maxRange, obstructed, now);
        double anchorX = state.aerialSlotScratch[AerialFormationCoordinator.SLOT_X];
        double anchorY = state.aerialSlotScratch[AerialFormationCoordinator.SLOT_Y];
        double anchorZ = state.aerialSlotScratch[AerialFormationCoordinator.SLOT_Z];
        double orbitAzimuth = state.aerialSlotScratch[AerialFormationCoordinator.SLOT_AZIMUTH];

        if (boomerangWaiting || now < state.bowCooldownUntilTick || (!reloadingCrossbow && distSq < KITE_ABORT_DRAW_DIST_SQ)) {
            if (boomerangWaiting || distSq < KITE_ABORT_DRAW_DIST_SQ) {
                CombatJobSupport.cancelBowDraw(bot);
            }
            AerialFlightManeuvers.flyTowardAnchor3D(
                    world, bot, now, anchorX, anchorY, anchorZ, true, RANGED_FLIGHT_TURN_DEG, state.aerialPosScratch);
            ctx.recordDecision("COMBAT", DEC_KITE);
            return true;
        }

        if (!reloadingCrossbow && (obstructed || !ctx.canSeeEntityCached(aimTarget))) {
            if (state.obstructedTicks > MAX_OBSTRUCTED_REPOSITION_TICKS) {
                CombatJobSupport.cancelBowDraw(bot);
            }
            AerialFlightManeuvers.flyTowardAnchor3D(
                    world, bot, now, anchorX, anchorY, anchorZ, true, RANGED_FLIGHT_TURN_DEG, state.aerialPosScratch);
            ctx.recordDecision("COMBAT", DEC_REPOS);
            return true;
        }

        if (reloadingCrossbow) {
            AerialFlightManeuvers.flyTowardAnchor3D(
                    world, bot, now, anchorX, anchorY, anchorZ, true, RANGED_FLIGHT_TURN_DEG, state.aerialPosScratch);
            if (state.bowChargeStartTick < 0L) {
                state.bowChargeStartTick = now;
                bot.setActiveHand(EnumHand.MAIN_HAND);
                ctx.recordDecision("COMBAT", DEC_RELOAD);
                return true;
            }
            long reloadNeeded = Math.max(MIN_CROSSBOW_RELOAD_TICKS, SpartanWeaponryCompat.getCrossbowReloadTicks(held));
            if (now - state.bowChargeStartTick >= reloadNeeded) {
                bot.resetActiveHand();
                int boltSlot = RangedCombatController.findBoltSlot(bot);
                FakePlayerService.fireOrLoadCrossbow(
                        world, bot, bot.getInventory().getCombinedInventory(), boltSlot, (int) reloadNeeded);
                state.bowChargeStartTick = -1L;
                state.bowCooldownUntilTick = now + POST_CROSSBOW_RELOAD_COOLDOWN;
            }
            return true;
        }

        double projectileSpeed = isCrossbow
                ? SpartanWeaponryCompat.getCrossbowBoltSpeed(held) * BASE_PROJECTILE_SPEED
                : BASE_PROJECTILE_SPEED;
        double shooterEyeY = bot.posY + Math.max(0.35D, bot.getEyeHeight() - 0.10D);
        float[] ballistic = state.aerialAimScratch;
        RangedCombatController.computeBowAimAngles(
                bot.posX, shooterEyeY, bot.posZ,
                aimTarget.posX, aimTarget.posY + aimTarget.height * TARGET_AIM_HEIGHT_RATIO, aimTarget.posZ,
                aimTarget.motionX, aimTarget.onGround ? 0.0D : aimTarget.motionY, aimTarget.motionZ,
                projectileSpeed,
                ballistic);

        AerialFlightManeuvers.stabilizeAndAimForShot(
                world,
                bot,
                state,
                now,
                anchorX,
                anchorY,
                anchorZ,
                orbitAzimuth,
                state.strafeDir,
                ballistic[0],
                ballistic[1],
                state.aerialPosScratch);

        if (state.bowChargeStartTick < 0L) {
            state.bowChargeStartTick = now;
            bot.setActiveHand(EnumHand.MAIN_HAND);
            ctx.recordDecision("COMBAT", DEC_DRAW);
            return true;
        }

        long chargeNeeded = profile.getStyle() == WeaponCombatProfile.WeaponCombatStyle.BOW_MARKSMAN
                ? (distSq < SHORT_CHARGE_DIST_SQ ? BOW_SHORT_CHARGE_TICKS : BOW_CHARGE_TICKS)
                : Math.max(MIN_RANGED_CHARGE_TICKS, profile.getRangedChargeTicks());
        if (isCrossbow) {
            chargeNeeded = Math.max(MIN_CROSSBOW_AIM_TICKS, SpartanWeaponryCompat.getCrossbowAimTicks(held));
        }

        if (now - state.bowChargeStartTick >= chargeNeeded) {
            bot.rotationYaw = ballistic[0];
            bot.rotationYawHead = ballistic[0];
            bot.rotationPitch = ballistic[1];
            bot.resetActiveHand();

            if (isCrossbow) {
                FakePlayerService.fireOrLoadCrossbow(
                        world, bot, bot.getInventory().getCombinedInventory(), -1, (int) chargeNeeded);
                state.bowChargeStartTick = -1L;
                state.bowCooldownUntilTick = now + POST_CROSSBOW_FIRE_COOLDOWN;
            } else {
                int ammoSlot = RangedAmmoResolver.resolveAmmoSlotForShot(bot, held, profile);
                if (ammoSlot != RangedAmmoResolver.AMMO_MISSING) {
                    FakePlayerService.releaseBowShot(
                            world, bot, bot.getInventory().getCombinedInventory(), ammoSlot, (int) chargeNeeded);
                }
                state.bowChargeStartTick = -1L;
                long cooldown = profile.getStyle() == WeaponCombatProfile.WeaponCombatStyle.BOOMERANG_SKIRMISHER
                        ? POST_SHOT_BOOMERANG_COOLDOWN
                        : ((ModdedWeaponCompat.isNoCubesTickRangedWeapon(held) || RangedAmmoResolver.isBeamOverride(held))
                                ? POST_SHOT_TICK_WEAPON_COOLDOWN
                                : POST_SHOT_BOW_COOLDOWN);
                state.bowCooldownUntilTick = now + cooldown;
            }
            ctx.recordDecision("COMBAT", DEC_SHOT);
        }
        return true;
    }
}
