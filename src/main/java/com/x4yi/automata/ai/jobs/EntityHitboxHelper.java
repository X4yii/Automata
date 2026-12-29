package com.x4yi.automata.ai.jobs;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.MathHelper;

import com.x4yi.automata.entity.EntityAutomaton;

public final class EntityHitboxHelper {

    private EntityHitboxHelper() {}

    public static double computeMinDistanceSq(EntityAutomaton bot, EntityLivingBase target) {
        double eyeY = bot.posY + bot.getEyeHeight();
        double best = distanceSqToBox(bot.posX, eyeY, bot.posZ, target.getEntityBoundingBox());
        Entity[] parts = target.getParts();
        if (parts != null) {
            for (Entity part : parts) {
                if (part == null || part.isDead) {
                    continue;
                }
                double dSq = distanceSqToBox(bot.posX, eyeY, bot.posZ, part.getEntityBoundingBox());
                if (dSq < best) {
                    best = dSq;
                }
            }
        }
        return best;
    }

    public static Entity resolveNearestAttackTarget(EntityAutomaton bot, EntityLivingBase target) {
        Entity[] parts = target.getParts();
        if (parts == null || parts.length == 0) {
            return target;
        }
        double eyeY = bot.posY + bot.getEyeHeight();
        Entity best = target;
        double bestDistSq = distanceSqToBox(bot.posX, eyeY, bot.posZ, target.getEntityBoundingBox());
        for (Entity part : parts) {
            if (part == null || part.isDead || !part.canBeCollidedWith()) {
                continue;
            }
            double dSq = distanceSqToBox(bot.posX, eyeY, bot.posZ, part.getEntityBoundingBox());
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = part;
            }
        }
        return best;
    }

    public static boolean isBotInFrontOfTarget(EntityAutomaton bot, EntityLivingBase target) {
        double dx = bot.posX - target.posX;
        double dz = bot.posZ - target.posZ;
        double len = Math.hypot(dx, dz);
        if (len < 0.05D) {
            return false;
        }
        float yawRad = target.rotationYaw * 0.017453292F;
        double lookX = -MathHelper.sin(yawRad);
        double lookZ = MathHelper.cos(yawRad);
        double dot = (dx * lookX + dz * lookZ) / len;
        return dot > 0.45D;
    }

    public static int computeRearFlankStrafeDirection(EntityAutomaton bot, EntityLivingBase target) {
        double dx = bot.posX - target.posX;
        double dz = bot.posZ - target.posZ;
        float yawRad = target.rotationYaw * 0.017453292F;
        double lookX = -MathHelper.sin(yawRad);
        double lookZ = MathHelper.cos(yawRad);
        double cross = lookX * dz - lookZ * dx;
        return cross >= 0.0D ? 1 : -1;
    }

    private static double distanceSqToBox(double px, double py, double pz, AxisAlignedBB box) {
        if (box == null) {
            return Double.MAX_VALUE;
        }
        double cx = Math.max(box.minX, Math.min(px, box.maxX));
        double cy = Math.max(box.minY, Math.min(py, box.maxY));
        double cz = Math.max(box.minZ, Math.min(pz, box.maxZ));
        double dx = px - cx;
        double dy = py - cy;
        double dz = pz - cz;
        return dx * dx + dy * dy + dz * dz;
    }
}
