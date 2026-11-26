package com.x4yi.automata.ai.jobs;

import java.util.List;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.Vec3d;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.AquaticMotionPolicy;

final class AquaticCombatPositioning {

    private static final double AQUATIC_ALLY_SEPARATION_RADIUS = 2.2D;
    private static final double AQUATIC_FLANK_STEP_RAD = Math.PI / 3.0D;

    private AquaticCombatPositioning() {}

    static void applySubmergedVerticalAssist(
            EntityAutomaton bot,
            AquaticMotionPolicy.WaterColumnInfo col,
            double desiredY,
            boolean aquaSwimming) {
        if (aquaSwimming) {
            if (bot.posY > col.surfaceY() - 0.65D && desiredY < col.surfaceY() - 0.50D && bot.motionY > -0.05D) {
                bot.motionY = Math.min(bot.motionY, -0.05D);
            }
            return;
        }
        double dy = desiredY - (bot.posY + bot.getEyeHeight() * 0.5D);
        if (dy > 0.35D && (bot.posY < col.surfaceY() - 0.75D || desiredY >= col.surfaceY() - 0.35D)) {
            bot.getJumpHelper().setJumping();
            if (bot.motionY < 0.12D) {
                bot.motionY += 0.04D;
            }
        } else if (dy < -0.35D && bot.motionY > -0.14D) {
            bot.motionY -= 0.035D;
        }
    }

    static Vec3d computeAquaticAllySeparation(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            boolean coop) {
        if (!coop) {
            return Vec3d.ZERO;
        }
        List<EntityLivingBase> nearby = ctx.getNearbyFriendlies(6.0D);
        double sx = 0.0D;
        double sy = 0.0D;
        double sz = 0.0D;
        double radiusSq = AQUATIC_ALLY_SEPARATION_RADIUS * AQUATIC_ALLY_SEPARATION_RADIUS;
        for (int i = 0, n = nearby.size(); i < n; i++) {
            EntityLivingBase entity = nearby.get(i);
            if (!(entity instanceof EntityAutomaton ally)
                    || ally == bot
                    || !ally.isEntityAlive()
                    || ally.isDowned()) {
                continue;
            }
            double dx = bot.posX - ally.posX;
            double dy = bot.posY - ally.posY;
            double dz = bot.posZ - ally.posZ;
            double dSq = dx * dx + dy * dy + dz * dz;
            if (dSq > 1.0E-4D && dSq < radiusSq) {
                double dist = Math.sqrt(dSq);
                double weight = (AQUATIC_ALLY_SEPARATION_RADIUS - dist) / AQUATIC_ALLY_SEPARATION_RADIUS;
                sx += (dx / dist) * weight * 1.35D;
                sy += (dy / dist) * weight * 0.65D;
                sz += (dz / dist) * weight * 1.35D;
            }
        }
        double mag = Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (mag > 1.8D) {
            double scale = 1.8D / mag;
            return new Vec3d(sx * scale, sy * scale, sz * scale);
        }
        return new Vec3d(sx, sy, sz);
    }

    static Vec3d computeAquaticFlankTarget(
            int slotIndex,
            int totalSlots,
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
        int dir = strafeDir >= 0 ? 1 : -1;
        double stepRad = totalSlots > 1 ? (Math.PI * 2.0D) / totalSlots : AQUATIC_FLANK_STEP_RAD;
        double phase = slotIndex * stepRad + (worldTick * 0.04D * dir);
        double standoff;
        if (waitingTurn) {
            standoff = Math.max(3.6D, reachBlocks + 1.0D);
        } else if (style == WeaponCombatProfile.WeaponCombatStyle.POLEARM_REACH) {
            standoff = Math.max(2.6D, reachBlocks * 0.84D);
        } else if (style == WeaponCombatProfile.WeaponCombatStyle.RAPID_BRAWLER) {
            standoff = 1.6D;
        } else {
            standoff = Math.max(2.2D, reachBlocks * 0.72D);
        }
        double fx = targetX + Math.cos(phase) * standoff;
        double fz = targetZ + Math.sin(phase) * standoff;
        double depthOffset = ((Math.floorMod(slotIndex, 3)) - 1) * 0.45D;
        double rawY = targetCenterY + depthOffset;
        double clampedY = AquaticMotionPolicy.computeSubmergedCruiseY(
                rawY, floorY, surfaceY, waterDepth, !targetSubmerged && targetCenterY >= surfaceY - 0.35D);
        return new Vec3d(fx, clampedY, fz);
    }

    static float[] computePlaystyleApproachInputs(
            boolean aquaAcrobatics,
            WeaponCombatProfile.WeaponCombatStyle style,
            double hitboxDistSq,
            double effectiveRangeSq,
            boolean attackReady,
            boolean waitingTurn,
            int flankSign) {
        int sign = flankSign >= 0 ? 1 : -1;
        if (waitingTurn) {
            double tooCloseSq = Math.max(6.25D, effectiveRangeSq * 0.70D);
            float forward = hitboxDistSq < tooCloseSq ? -0.35F : 0.35F;
            return new float[] {forward, sign * 0.90F};
        }
        if (style == WeaponCombatProfile.WeaponCombatStyle.POLEARM_REACH) {
            double minKeepSq = effectiveRangeSq * 0.56D;
            double idealMaxSq = effectiveRangeSq * 0.92D;
            if (!attackReady) {
                float forward = hitboxDistSq < idealMaxSq ? -0.45F : (aquaAcrobatics ? 0.55F : 0.35F);
                return new float[] {forward, sign * 0.90F};
            }
            if (hitboxDistSq < minKeepSq) {
                return new float[] {-0.30F, sign * 0.70F};
            }
            float forward = hitboxDistSq > idealMaxSq ? 0.95F : 0.45F;
            return new float[] {forward, sign * 0.35F};
        }
        if (style == WeaponCombatProfile.WeaponCombatStyle.RAPID_BRAWLER) {
            float forward = aquaAcrobatics ? 1.0F : 0.95F;
            float strafe = sign * (hitboxDistSq <= effectiveRangeSq ? 0.55F : 0.25F);
            return new float[] {forward, strafe};
        }
        return computeAquaticApproachInputs(aquaAcrobatics, attackReady, sign);
    }

    static float[] computeAquaticApproachInputs(
            boolean aquaAcrobatics,
            boolean attackReady,
            int flankSign) {
        int sign = flankSign >= 0 ? 1 : -1;
        if (aquaAcrobatics) {
            float forward = attackReady ? 0.95F : 0.70F;
            float strafe = attackReady ? sign * 0.25F : sign * 0.85F;
            return new float[] {forward, strafe};
        }
        float forward = attackReady ? 0.90F : 0.45F;
        float strafe = sign * 0.65F;
        return new float[] {forward, strafe};
    }
}
