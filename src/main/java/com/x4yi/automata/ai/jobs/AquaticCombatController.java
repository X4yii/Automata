package com.x4yi.automata.ai.jobs;

import net.minecraft.block.material.Material;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.entity.monster.EntityEnderman;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.BotLoadoutProfile;
import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.compat.AquaAcrobaticsCompat;
import com.x4yi.automata.compat.ModCompatBridge;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.AquaticMotionPolicy;
import com.x4yi.automata.movement.SwimController;

public final class AquaticCombatController {

    private static final double AQUATIC_ENGAGE_MAX_DIST_SQ = 225.0D;
    private static final double AQUATIC_SURFACE_RANGED_MAX_DIST_SQ = 676.0D;
    private static final double AQUATIC_SUBMERGED_RANGED_MAX_DIST_SQ = 36.0D;
    private static final long AQUATIC_TURN_CLAIM_TTL_TICKS = 16L;

    public enum AquaticRangedMode {
        NONE,
        SURFACE_FIRE,
        CLOSE_SUBMERGED_FIRE
    }

    private AquaticCombatController() {}

    public static boolean engageUnderwater(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state,
            double hitboxDistSq,
            long now,
            boolean coop) {
        if (!SwimController.isDeepWaterForCombat(bot, target)) {
            return false;
        }

        AquaticMotionPolicy.WaterColumnInfo col = bot.getCachedWaterColumn();

        if (SwimController.updateAirHysteresis(bot, false)) {
            if (coop) {
                ctx.getBlackboard().releaseAttackTurn(bot.getEntityId(), target.getEntityId(), now);
            }
            CombatJobSupport.cancelBowDraw(bot);
            MeleeCombatController.equipShieldIfAvailable(bot);
            TacticalUtilityController.updateShieldDefense(ctx, bot, target, hitboxDistSq);
            ctx.pauseNavigationForDirectControl();
            if (col.hasCeilingAbove()) {
                BlockPos airSpot = SwimController.findNearestAirOrBubbleSpot(bot, 12, 6);
                double escapeY = AquaticMotionPolicy.computeSubmergedCruiseY(
                        airSpot != null ? airSpot.getY() : bot.posY, col.floorY(), col.surfaceY(), col.depth(), false);
                if (airSpot != null) {
                    ctx.getMovement().lookSmoothlyAt(
                            airSpot.getX() + 0.5D, escapeY + 0.25D, airSpot.getZ() + 0.5D);
                    bot.setSprinting(bot.getHunger() > 6.0F);
                    ctx.getMovement().applyDirectStrafe(0.95F, 0.0F, 1.15F);
                } else {
                    ctx.getMovement().lookSmoothlyAt(target.posX, escapeY + 0.25D, target.posZ);
                    bot.setSprinting(bot.getHunger() > 6.0F);
                    ctx.getMovement().applyDirectStrafe(0.65F, state.strafeDir * 0.70F, 1.10F);
                }
                if (bot.posY > col.surfaceY() - 0.70D && bot.motionY > -0.04D) {
                    bot.motionY = Math.min(bot.motionY, -0.04D);
                }
                return true;
            }
            ctx.getMovement().lookSmoothlyAt(target.posX, col.surfaceY() + 0.2D, target.posZ);
            bot.setSprinting(false);
            ctx.getMovement().applyDirectStrafe(0.25F, state.strafeDir * 0.45F, 1.0F);
            SwimController.applyCalmSurfaceBreathing(bot, col);
            return true;
        }

        if (bot.getHealthRatio() < CombatTuning.AQUATIC_LOW_HEALTH_RETREAT_RATIO && hitboxDistSq < 144.0D) {
            if (coop) {
                ctx.getBlackboard().releaseAttackTurn(bot.getEntityId(), target.getEntityId(), now);
            }
            bot.markAquaticCombatTick(now);
            CombatJobSupport.cancelBowDraw(bot);
            MeleeCombatController.equipShieldIfAvailable(bot);
            TacticalUtilityController.updateShieldDefense(ctx, bot, target, hitboxDistSq);
            if (swimAwayFromThreat(ctx, bot, target, now)) {
                return true;
            }
        }

        BotLoadoutProfile loadout = ctx.getLoadoutProfile();
        double distSq = bot.getDistanceSq(target);
        boolean canSee = ctx.canSeeEntityCached(target);
        boolean hasRanged = !(target instanceof EntityEnderman) && loadout.hasReadyRangedWeapon();
        boolean hasViableMelee = loadout.bestMeleeDamage() > 2.5D;
        boolean targetSubmerged = target.isInWater() && target.isInsideOfMaterial(Material.WATER);
        AquaticRangedMode rangedMode = resolveAquaticRangedMode(
                hasRanged, hasViableMelee, targetSubmerged, col.hasCeilingAbove(), distSq, canSee);

        if (rangedMode == AquaticRangedMode.SURFACE_FIRE) {
            if (RangedCombatController.equipBowIfReady(bot)) {
                if (coop) {
                    ctx.getBlackboard().releaseAttackTurn(bot.getEntityId(), target.getEntityId(), now);
                }
                ctx.pauseNavigationForDirectControl();
                bot.setSprinting(false);
                SwimController.applyCalmSurfaceBreathing(bot, col);
                float fwd = distSq < 64.0D ? -0.55F : (distSq > 400.0D ? 0.45F : 0.0F);
                ctx.getMovement().applyDirectStrafe(fwd, state.strafeDir * 0.55F, 1.0F);
                if (!bot.isInsideOfMaterial(Material.WATER)) {
                    RangedCombatController.aimAndFireFromPosition(ctx, bot, target, state, distSq, now);
                } else {
                    ctx.getMovement().lookSmoothlyAt(target.posX, target.posY + target.getEyeHeight(), target.posZ);
                }
                return true;
            }
        } else if (rangedMode == AquaticRangedMode.CLOSE_SUBMERGED_FIRE) {
            if (RangedCombatController.equipBowIfReady(bot)) {
                if (coop) {
                    ctx.getBlackboard().releaseAttackTurn(bot.getEntityId(), target.getEntityId(), now);
                }
                bot.markAquaticCombatTick(now);
                ctx.pauseNavigationForDirectControl();
                bot.setSprinting(false);
                float fwd = distSq < 25.0D ? -0.55F : 0.0F;
                ctx.getMovement().applyDirectStrafe(fwd, state.strafeDir * 0.65F, 1.05F);
                double desiredY = AquaticMotionPolicy.computeSubmergedCruiseY(
                        target.posY + target.height * 0.5D, col.floorY(), col.surfaceY(), col.depth(), false);
                AquaticCombatPositioning.applySubmergedVerticalAssist(bot, col, desiredY, false);
                RangedCombatController.aimAndFireFromPosition(ctx, bot, target, state, distSq, now);
                return true;
            }
        }

        if (hitboxDistSq > AQUATIC_ENGAGE_MAX_DIST_SQ) {
            return false;
        }

        bot.markAquaticCombatTick(now);
        CombatJobSupport.cancelBowDraw(bot);
        int secondarySlot = loadout.secondaryMeleeSlot();
        if (now < state.preferSecondaryWeaponUntilTick && secondarySlot != -1) {
            if (secondarySlot >= 0) {
                EquipmentSelector.equipSlotInMainHand(bot, secondarySlot);
            }
        } else {
            EquipmentSelector.equipBestNonBookWeapon(bot);
        }
        if (ModCompatBridge.isTwoHandedWeapon(bot.getHeldItemMainhand())) {
            MeleeCombatController.unequipOffhandForTwoHanded(bot);
        } else {
            MeleeCombatController.equipShieldIfAvailable(bot);
        }
        TacticalUtilityController.updateShieldDefense(ctx, bot, target, hitboxDistSq);

        WeaponCombatProfile profile = WeaponCombatProfile.resolve(bot.getHeldItemMainhand());
        double effectiveRangeSq = Math.max(9.0D, profile.getAttackRangeSq());
        ModCompatBridge.TacticalDirective directive = ModCompatBridge.resolveTacticalDirective(target);
        ThreatFieldEvaluator.ThreatAssessment threats = ctx.getCachedThreatAssessment();

        boolean readySoon = bot.isAttackReady()
                || bot.getTicksSinceLastAttack() >= Math.max(0.0D, bot.getAttackCooldownPeriodTicks() - 3.0D);
        boolean inTurnRange = hitboxDistSq <= effectiveRangeSq + 4.0D && readySoon && canSee;
        boolean allowFocus = !inTurnRange
                || threats.enemyCount() >= 3
                || bot.hurtTime > 0
                || profile.getStyle() == WeaponCombatProfile.WeaponCombatStyle.RAPID_BRAWLER
                || profile.getStyle() == WeaponCombatProfile.WeaponCombatStyle.DUELIST_AGGRESSIVE
                || directive.highPriorityFocus()
                || (target instanceof EntityCreeper creeper && creeper.getCreeperState() > 0);
        boolean waitingTurn = coop
                && inTurnRange
                && !ctx.getBlackboard().tryClaimAttackTurn(
                        bot.getEntityId(), target.getEntityId(), now, AQUATIC_TURN_CLAIM_TTL_TICKS, allowFocus);

        int slotIndex = Math.floorMod(bot.getEntityId(), 6);
        int totalSlots = 6;
        if (coop && ctx.getBlackboard().getAssignedMeleeRankAndTotal(
                bot.getEntityId(), target.getEntityId(), now, state.aerialRankScratch)) {
            slotIndex = state.aerialRankScratch[0];
            totalSlots = Math.max(1, state.aerialRankScratch[1]);
        }
        Vec3d flankTarget = AquaticCombatPositioning.computeAquaticFlankTarget(
                slotIndex,
                totalSlots,
                target.posX,
                target.posY + target.height * 0.5D,
                target.posZ,
                col.floorY(),
                col.surfaceY(),
                col.depth(),
                targetSubmerged,
                profile.getStyle(),
                Math.sqrt(effectiveRangeSq),
                waitingTurn,
                now,
                state.strafeDir);

        Vec3d separation = AquaticCombatPositioning.computeAquaticAllySeparation(ctx, bot, coop);
        double steerX = flankTarget.x + separation.x;
        double steerY = AquaticMotionPolicy.computeSubmergedCruiseY(
                flankTarget.y + separation.y,
                col.floorY(),
                col.surfaceY(),
                col.depth(),
                !targetSubmerged && target.posY >= col.surfaceY() - 0.35D);
        double steerZ = flankTarget.z + separation.z;

        ctx.pauseNavigationForDirectControl();
        boolean strikeReady = bot.isAttackReady() && !waitingTurn;
        double aimX = strikeReady ? target.posX : steerX;
        double aimY = strikeReady
                ? AquaticMotionPolicy.computeSubmergedCruiseY(
                        target.posY + target.height * 0.5D,
                        col.floorY(),
                        col.surfaceY(),
                        col.depth(),
                        !targetSubmerged && target.posY >= col.surfaceY() - 0.35D)
                : steerY;
        double aimZ = strikeReady ? target.posZ : steerZ;
        ctx.getMovement().lookSmoothlyAt(aimX, aimY, aimZ);

        boolean aqua = AquaAcrobaticsCompat.isLoaded();
        float[] input = AquaticCombatPositioning.computePlaystyleApproachInputs(
                aqua,
                profile.getStyle(),
                hitboxDistSq,
                effectiveRangeSq,
                strikeReady,
                waitingTurn,
                state.strafeDir);

        bot.setSprinting(bot.getHunger() > 6.0F && input[0] > 0.20F);
        ctx.getMovement().applyDirectStrafe(input[0], input[1], 1.20F);

        AquaticCombatPositioning.applySubmergedVerticalAssist(bot, col, aimY, aqua && bot.isSwimming());

        boolean rapid = profile.getStyle() == WeaponCombatProfile.WeaponCombatStyle.RAPID_BRAWLER;
        boolean targetInvulnerable = target.hurtResistantTime > target.maxHurtResistantTime / 2;
        if (!waitingTurn
                && hitboxDistSq <= effectiveRangeSq
                && bot.isAttackReady()
                && (rapid || !targetInvulnerable)
                && canSee) {
            if (bot.isHandActive()) {
                bot.resetActiveHand();
            }
            MeleeCombatController.performMeleeStrike(ctx, bot, target, state, now, coop, false);
        }
        return true;
    }

    public static boolean swimAwayFromThreat(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase threat,
            long now) {
        if (!bot.isInWater()) {
            return false;
        }
        bot.markAquaticCombatTick(now);
        AquaticMotionPolicy.WaterColumnInfo col = bot.getCachedWaterColumn();
        ThreatFieldEvaluator.ThreatAssessment threats = ctx.getCachedThreatAssessment();
        double escX;
        double escZ;
        if (threats.hasEscapeVector()) {
            escX = threats.escapeX();
            escZ = threats.escapeZ();
        } else {
            double dx = bot.posX - threat.posX;
            double dz = bot.posZ - threat.posZ;
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len < 1.0E-4D) {
                escX = 1.0D;
                escZ = 0.0D;
            } else {
                escX = dx / len;
                escZ = dz / len;
            }
        }
        double targetX = bot.posX + escX * 6.0D;
        double targetZ = bot.posZ + escZ * 6.0D;
        double targetY = AquaticMotionPolicy.computeSubmergedCruiseY(
                bot.posY, col.floorY(), col.surfaceY(), col.depth(), false);

        ctx.pauseNavigationForDirectControl();
        ctx.getMovement().lookSmoothlyAt(targetX, targetY + 0.25D, targetZ);
        bot.setSprinting(bot.getHunger() > 6.0F);
        ctx.getMovement().applyDirectStrafe(1.0F, 0.0F, 1.25F);
        AquaticCombatPositioning.applySubmergedVerticalAssist(
                bot, col, targetY, AquaAcrobaticsCompat.isLoaded() && bot.isSwimming());
        return true;
    }

    static AquaticRangedMode resolveAquaticRangedMode(
            boolean hasReadyRanged,
            boolean hasViableMelee,
            boolean targetSubmerged,
            boolean hasCeilingAbove,
            double distSq,
            boolean canSeeTarget) {
        if (!hasReadyRanged || !canSeeTarget) {
            return AquaticRangedMode.NONE;
        }
        if (!targetSubmerged) {
            if (!hasCeilingAbove && distSq <= AQUATIC_SURFACE_RANGED_MAX_DIST_SQ && distSq >= 16.0D) {
                return AquaticRangedMode.SURFACE_FIRE;
            }
            return AquaticRangedMode.NONE;
        }
        if (!hasViableMelee && distSq <= AQUATIC_SUBMERGED_RANGED_MAX_DIST_SQ) {
            return AquaticRangedMode.CLOSE_SUBMERGED_FIRE;
        }
        return AquaticRangedMode.NONE;
    }

    static Vec3d computeAquaticFlankTarget(
            int botEntityId,
            double targetX,
            double targetCenterY,
            double targetZ,
            double floorY,
            double surfaceY,
            double waterDepth,
            boolean targetSubmerged,
            WeaponCombatProfile.WeaponCombatStyle style,
            double reachBlocks,
            boolean waitingTurn,
            long worldTick,
            int strafeDir) {
        return AquaticCombatPositioning.computeAquaticFlankTarget(
                Math.floorMod(botEntityId, 6), 6, targetX, targetCenterY, targetZ,
                floorY, surfaceY, waterDepth, targetSubmerged, style, reachBlocks, waitingTurn, worldTick, strafeDir);
    }

    static float[] computePlaystyleApproachInputs(
            boolean aquaAcrobatics,
            WeaponCombatProfile.WeaponCombatStyle style,
            double hitboxDistSq,
            double effectiveRangeSq,
            boolean attackReady,
            boolean waitingTurn,
            int flankSign) {
        return AquaticCombatPositioning.computePlaystyleApproachInputs(
                aquaAcrobatics, style, hitboxDistSq, effectiveRangeSq, attackReady, waitingTurn, flankSign);
    }

    static float[] computeAquaticApproachInputs(
            boolean aquaAcrobatics,
            boolean attackReady,
            int flankSign) {
        return AquaticCombatPositioning.computeAquaticApproachInputs(aquaAcrobatics, attackReady, flankSign);
    }
}
