package com.x4yi.automata.ai.jobs;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.BotLoadoutProfile;
import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.compat.ModCompatBridge;
import com.x4yi.automata.compat.SrpCompat;
import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.entity.EntityAutomaton;

final class AerialMeleeCombatHandler {

    private static final double VENGEANCE_MIN_DIST_SQ = 4.0D;
    private static final float VENGEANCE_MULTI_SLAM_HP = 55.0F;
    private static final String DEC_VENGEANCE = "Aerial vengeance slam";
    private static final float DOGFIGHT_TURN_DEG = 24.0F;
    private static final double ATTACK_RANGE_SQ = 9.0D;
    private static final double TURN_CLAIM_MAX_DIST_SQ = CombatTuning.AERIAL_TURN_CLAIM_MAX_DIST_SQ;
    private static final long TURN_CLAIM_TTL_TICKS = 14L;
    private static final double READY_SOON_WINDOW_TICKS = 4.0D;
    private static final double POLEARM_MIN_ORBIT = 2.6D;
    private static final double POLEARM_REACH_MARGIN = 0.35D;
    private static final double POLEARM_INTERCEPT_MIN_STANDOFF = 1.6D;
    private static final double POLEARM_INTERCEPT_REACH_MARGIN = 0.35D;
    private static final double POLEARM_INTERCEPT_ALT_BONUS = 0.25D;
    private static final double POLEARM_ALTITUDE = 1.6D;
    private static final double RAPID_ORBIT = 2.0D;
    private static final double RAPID_ALTITUDE = 1.2D;
    private static final double DUELIST_ORBIT = 2.4D;
    private static final double DUELIST_ALTITUDE = 1.6D;
    private static final double HEAVY_ORBIT = 3.2D;
    private static final double HEAVY_ALTITUDE = 2.6D;
    private static final double HAZARD_ORBIT_EXTRA = 3.0D;
    private static final double HAZARD_ALTITUDE_EXTRA = 2.0D;
    private static final double CRIT_ALTITUDE_READY_MARGIN = 0.6D;
    private static final double CRIT_CLIMB_MIN_DIST_SQ = 16.0D;
    private static final double UPPER_INTERCEPT_HEIGHT_RATIO = 0.80D;
    private static final long PERIODIC_ORBIT_FLIP_TICKS = 28L;
    private static final long HURT_ORBIT_FLIP_COOLDOWN = 10L;
    private static final String DEC_ORBIT = "Aerial melee climb/orbit";
    private static final String DEC_INTERCEPT = "Aerial melee intercept";
    private static final String DEC_STRIKE = "Aerial melee dive strike";

    private AerialMeleeCombatHandler() {}

    static boolean tryAerialVengeanceSlam(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state,
            WorldServer world,
            double distSq,
            long now) {
        if (now < state.vengeanceSlamCooldownUntilTick) {
            return false;
        }
        double maxRange = SrpCompat.getVengeanceBookRange();
        if (distSq < VENGEANCE_MIN_DIST_SQ || distSq > maxRange * maxRange) {
            return false;
        }
        if (!ctx.canSeeEntityCached(target)
                || !VengeanceBookController.hasBookEquippedOrInInventory(bot)
                || VengeanceBookController.shouldConserveBookAgainstEasyTarget(bot, target)
                || VengeanceBookController.isVengeanceProtected(bot, target)) {
            return false;
        }
        boolean coop = ctx.getTaskConfig().isSquadCooperation();
        if (coop
                && target.getHealth() <= VENGEANCE_MULTI_SLAM_HP
                && !AdaptiveThreatAnalyzer.isBossOrHighThreat(target)
                && ctx.getBlackboard().isVengeanceSlamClaimedByOther(bot.getEntityId(), target.getEntityId(), now)) {
            return false;
        }
        if (!VengeanceBookController.isValidSlamGeometry(bot, target)
                || !VengeanceBookController.hasClearLinearDashCorridor(world, bot, target)) {
            return false;
        }
        if (!EquipmentSelector.equipBookOfVengeance(bot, false)) {
            return false;
        }
        if (VengeanceBookController.engageWithVengeanceBook(ctx, bot, target, state, distSq, now)) {
            ctx.recordDecision("COMBAT", DEC_VENGEANCE);
            return true;
        }
        return false;
    }

    static boolean tickAerialMelee(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state,
            WorldServer world,
            double distSq,
            long now) {
        CombatJobSupport.cancelBowDraw(bot);
        BotLoadoutProfile loadout = ctx.getLoadoutProfile();
        int secondarySlot = loadout.secondaryMeleeSlot();
        if (now < state.preferSecondaryWeaponUntilTick && secondarySlot != -1) {
            if (secondarySlot >= 0) {
                EquipmentSelector.equipSlotInMainHand(bot, secondarySlot);
            }
        } else {
            EquipmentSelector.equipBestWeapon(bot);
        }
        if (ModCompatBridge.isTwoHandedWeapon(bot.getHeldItemMainhand())) {
            MeleeCombatController.unequipOffhandForTwoHanded(bot);
        } else {
            MeleeCombatController.equipShieldIfAvailable(bot);
        }

        WeaponCombatProfile profile = WeaponCombatProfile.resolve(bot.getHeldItemMainhand());
        WeaponCombatProfile.WeaponCombatStyle style = profile.getStyle();
        ModCompatBridge.TacticalDirective directive = ModCompatBridge.resolveTacticalDirective(target);

        boolean rapidBrawler = style == WeaponCombatProfile.WeaponCombatStyle.RAPID_BRAWLER;
        boolean polearm = style == WeaponCombatProfile.WeaponCombatStyle.POLEARM_REACH;
        boolean duelist = style == WeaponCombatProfile.WeaponCombatStyle.DUELIST_AGGRESSIVE;
        boolean boomAndZoom = !rapidBrawler && !polearm && !duelist;

        double orbitRadius = polearm
                ? Math.max(POLEARM_MIN_ORBIT, profile.getAttackRange() - POLEARM_REACH_MARGIN)
                : (rapidBrawler ? RAPID_ORBIT : (duelist ? DUELIST_ORBIT : HEAVY_ORBIT));
        double baseAltitude = polearm
                ? POLEARM_ALTITUDE
                : (rapidBrawler ? RAPID_ALTITUDE : (duelist ? DUELIST_ALTITUDE : HEAVY_ALTITUDE));

        boolean hazardKeepOut = (directive.fleeWhenSwelling() && ModCompatBridge.isImminentSwellingExplosive(target))
                || (directive.avoidMeleeRush() && !bot.isAttackReady());
        if (hazardKeepOut) {
            orbitRadius += HAZARD_ORBIT_EXTRA;
            baseAltitude += HAZARD_ALTITUDE_EXTRA;
        }

        if ((bot.hurtTime > 0 && now - state.lastStrafeFlipTick >= HURT_ORBIT_FLIP_COOLDOWN)
                || (now - state.lastStrafeFlipTick >= PERIODIC_ORBIT_FLIP_TICKS)) {
            state.lastStrafeFlipTick = now;
            state.strafeDir = -state.strafeDir;
        }

        AerialFormationCoordinator.computeMeleeSlot(
                ctx, bot, target, state, orbitRadius, baseAltitude, now);

        boolean sTapActive = now < state.sTapUntilTick;
        boolean readySoon = bot.isAttackReady()
                || bot.getTicksSinceLastAttack() >= Math.max(0.0D, bot.getAttackCooldownPeriodTicks() - READY_SOON_WINDOW_TICKS);
        boolean needsAltitudeAdvantage = boomAndZoom
                && bot.posY < (target.posY + target.height + CRIT_ALTITUDE_READY_MARGIN)
                && distSq > CRIT_CLIMB_MIN_DIST_SQ
                && AerialFlightManeuvers.hasClearClimbHeadroom(world, bot, state.aerialPosScratch);

        boolean coop = ctx.getTaskConfig().isSquadCooperation();
        boolean canSee = ctx.canSeeEntityCached(target);
        boolean eligibleForTurn = !hazardKeepOut
                && !sTapActive
                && (rapidBrawler || readySoon)
                && !needsAltitudeAdvantage
                && distSq <= TURN_CLAIM_MAX_DIST_SQ
                && canSee;

        SquadBlackboard board = ctx.getBlackboard();
        boolean hasStrikeTurn;
        if (!coop) {
            hasStrikeTurn = true;
        } else if (eligibleForTurn) {
            boolean allowFocus = rapidBrawler || duelist || directive.highPriorityFocus() || bot.hurtTime > 0;
            hasStrikeTurn = board.tryClaimAttackTurn(
                    bot.getEntityId(),
                    target.getEntityId(),
                    com.x4yi.automata.coordination.CombatDomain.AERIAL,
                    now,
                    TURN_CLAIM_TTL_TICKS,
                    allowFocus);
        } else {
            board.releaseAttackTurn(
                    bot.getEntityId(),
                    target.getEntityId(),
                    com.x4yi.automata.coordination.CombatDomain.AERIAL,
                    now);
            hasStrikeTurn = false;
        }

        boolean executeStrikePass = !hazardKeepOut
                && !sTapActive
                && (rapidBrawler || readySoon)
                && !needsAltitudeAdvantage
                && (hasStrikeTurn || distSq > TURN_CLAIM_MAX_DIST_SQ);

        if (!executeStrikePass) {
            TacticalUtilityController.updateShieldDefense(ctx, bot, target, distSq);
            double anchorX = state.aerialSlotScratch[AerialFormationCoordinator.SLOT_X];
            double anchorY = state.aerialSlotScratch[AerialFormationCoordinator.SLOT_Y];
            double anchorZ = state.aerialSlotScratch[AerialFormationCoordinator.SLOT_Z];
            AerialFlightManeuvers.flyTowardAnchor3D(
                    world, bot, now, anchorX, anchorY, anchorZ, false, DOGFIGHT_TURN_DEG, state.aerialPosScratch);
            ctx.recordDecision("COMBAT", DEC_ORBIT);
            return true;
        }

        double interceptX = state.aerialPredScratch[0] + state.aerialSepScratch[0];
        double interceptZ = state.aerialPredScratch[2] + state.aerialSepScratch[2];
        double interceptY = state.aerialPredScratch[1] + target.height * UPPER_INTERCEPT_HEIGHT_RATIO;
        if (polearm) {
            double azimuth = state.aerialSlotScratch[AerialFormationCoordinator.SLOT_AZIMUTH];
            double interceptYOffset = target.height * 0.5D + POLEARM_INTERCEPT_ALT_BONUS;
            double standOff = computePolearmInterceptStandOff(
                    profile.getAttackRange(), bot.getEyeHeight(), target.height, interceptYOffset);
            interceptX = state.aerialPredScratch[0] + Math.cos(azimuth) * standOff;
            interceptZ = state.aerialPredScratch[2] + Math.sin(azimuth) * standOff;
            interceptY = state.aerialPredScratch[1] + interceptYOffset;
        }
        interceptY = AerialFlightManeuvers.clampSafeAerialY(
                world, interceptX, interceptY, interceptZ, CombatTuning.AERIAL_MELEE_LOW_FLOOR_CLEARANCE, state.aerialPosScratch);

        AerialFlightManeuvers.flyTowardAnchor3D(
                world, bot, now, interceptX, interceptY, interceptZ, boomAndZoom, DOGFIGHT_TURN_DEG, state.aerialPosScratch);

        double hitboxDistSq = CombatJobSupport.computeDistanceSqToHitbox(bot, target);
        double effectiveRangeSq = Math.max(ATTACK_RANGE_SQ, profile.getAttackRangeSq());
        boolean targetInvulnerable = target.hurtResistantTime > target.maxHurtResistantTime / 2;
        if (hitboxDistSq <= effectiveRangeSq
                && bot.isAttackReady()
                && (rapidBrawler || !targetInvulnerable)
                && canSee) {
            if (bot.isHandActive()) {
                bot.resetActiveHand();
            }
            MeleeCombatController.performMeleeStrike(ctx, bot, target, state, now, coop, !rapidBrawler);
            ctx.recordDecision("COMBAT", DEC_STRIKE);
        } else {
            ctx.recordDecision("COMBAT", DEC_INTERCEPT);
        }
        return true;
    }

    static double computePolearmInterceptStandOff(
            double attackRange,
            double botEyeHeight,
            double targetHeight,
            double interceptYOffset) {
        double reachBudget = Math.max(1.5D, attackRange - POLEARM_INTERCEPT_REACH_MARGIN);
        double eyeYRel = interceptYOffset + botEyeHeight;
        double clampedBoxY = Math.max(0.0D, Math.min(targetHeight, eyeYRel));
        double eyeDy = Math.abs(eyeYRel - clampedBoxY);
        double maxHoriz = Math.sqrt(Math.max(0.25D, reachBudget * reachBudget - eyeDy * eyeDy));
        double desired = Math.max(POLEARM_INTERCEPT_MIN_STANDOFF, reachBudget * 0.78D);
        return Math.min(maxHoriz, desired);
    }
}
