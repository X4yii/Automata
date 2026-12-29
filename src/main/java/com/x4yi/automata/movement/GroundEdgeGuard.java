package com.x4yi.automata.movement;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

import com.x4yi.automata.entity.EntityAutomaton;

public final class GroundEdgeGuard {

    public static final int SPACING_MAX_DROP_BLOCKS = 1;
    private static final double SAMPLE_NEAR = 0.65D;
    private static final double SAMPLE_MID = 1.25D;
    private static final double SAMPLE_SPRINT = 1.65D;
    private static final int MAX_SAFE_DROP_BLOCKS = 3;
    private static final double[] ESCAPE_ANGLES = {
        0.0D, Math.PI * 0.25D, -Math.PI * 0.25D, Math.PI * 0.5D,
        -Math.PI * 0.5D, Math.PI * 0.75D, -Math.PI * 0.75D, Math.PI
    };

    private GroundEdgeGuard() {}

    public static boolean isDirectionSafe(EntityAutomaton bot, double dirX, double dirZ, boolean sprinting) {
        double mag = Math.hypot(dirX, dirZ);
        if (mag < 1.0E-4D) {
            return true;
        }
        return isDirectionSafeWithDistance(bot, dirX / mag, dirZ / mag, sprinting ? SAMPLE_SPRINT : SAMPLE_MID, sprinting);
    }

    public static boolean isDirectionSafeToTarget(
            EntityAutomaton bot,
            double targetX,
            double targetZ,
            boolean sprinting) {
        double dx = targetX - bot.posX;
        double dz = targetZ - bot.posZ;
        double dist = Math.hypot(dx, dz);
        if (dist < 1.0E-4D) {
            return true;
        }
        return isDirectionSafeWithDistance(bot, dx / dist, dz / dist, dist, sprinting);
    }

    private static boolean isDirectionSafeWithDistance(
            EntityAutomaton bot,
            double nx,
            double nz,
            double maxDist,
            boolean sprinting) {
        if (bot == null || bot.world == null || !bot.onGround || bot.isInWater() || bot.isFlightActive()) {
            return true;
        }
        double nearDist = Math.min(maxDist, SAMPLE_NEAR);
        if (!isPointGroundSafe(bot.world, bot.posX + nx * nearDist, bot.posY, bot.posZ + nz * nearDist)) {
            return false;
        }
        if (maxDist > SAMPLE_NEAR) {
            double midDist = Math.min(maxDist, SAMPLE_MID);
            if (!isPointGroundSafe(bot.world, bot.posX + nx * midDist, bot.posY, bot.posZ + nz * midDist)) {
                return false;
            }
        }
        if (sprinting && maxDist > SAMPLE_MID) {
            double sprintDist = Math.min(maxDist, SAMPLE_SPRINT);
            if (!isPointGroundSafe(bot.world, bot.posX + nx * sprintDist, bot.posY, bot.posZ + nz * sprintDist)) {
                return false;
            }
        }
        return true;
    }

    public static boolean isCorridorSafe(EntityAutomaton bot, double targetX, double targetZ, double stepSize) {
        if (bot == null || bot.world == null || !bot.onGround || bot.isInWater() || bot.isFlightActive()) {
            return true;
        }
        double dx = targetX - bot.posX;
        double dz = targetZ - bot.posZ;
        double dist = Math.hypot(dx, dz);
        if (dist < 0.25D) {
            return true;
        }
        int samples = Math.max(1, MathHelper.ceil(dist / Math.max(0.45D, stepSize)));
        for (int i = 1; i <= samples; i++) {
            double t = (double) i / (double) samples;
            if (!isPointGroundSafe(bot.world, bot.posX + dx * t, bot.posY, bot.posZ + dz * t)) {
                return false;
            }
        }
        return true;
    }

    public static boolean clampToSafeEdge(
            EntityAutomaton bot,
            double dirX,
            double dirZ,
            boolean sprinting,
            double[] outSafeDir) {
        if (isDirectionSafe(bot, dirX, dirZ, sprinting)) {
            outSafeDir[0] = dirX;
            outSafeDir[1] = dirZ;
            return true;
        }
        boolean xSafe = Math.abs(dirX) > 1.0E-4D && isDirectionSafe(bot, dirX, 0.0D, false);
        boolean zSafe = Math.abs(dirZ) > 1.0E-4D && isDirectionSafe(bot, 0.0D, dirZ, false);
        if (xSafe && (!zSafe || Math.abs(dirX) >= Math.abs(dirZ))) {
            outSafeDir[0] = dirX;
            outSafeDir[1] = 0.0D;
            return true;
        }
        if (zSafe) {
            outSafeDir[0] = 0.0D;
            outSafeDir[1] = dirZ;
            return true;
        }
        outSafeDir[0] = 0.0D;
        outSafeDir[1] = 0.0D;
        return false;
    }

    public static boolean isDirectionLevelSafe(
            EntityAutomaton bot,
            double dirX,
            double dirZ,
            int maxDropBlocks) {
        if (bot == null || bot.world == null || !bot.onGround || bot.isInWater() || bot.isFlightActive()) {
            return true;
        }
        double magSq = dirX * dirX + dirZ * dirZ;
        if (!Double.isFinite(magSq)) {
            return false;
        }
        if (magSq < 1.0E-8D) {
            return true;
        }
        double invMag = 1.0D / Math.sqrt(magSq);
        double nx = dirX * invMag;
        double nz = dirZ * invMag;
        if (!isPointLevelSafe(bot.world, bot.posX + nx * SAMPLE_NEAR, bot.posY, bot.posZ + nz * SAMPLE_NEAR, maxDropBlocks, false)) {
            return false;
        }
        return isPointLevelSafe(bot.world, bot.posX + nx * SAMPLE_MID, bot.posY, bot.posZ + nz * SAMPLE_MID, maxDropBlocks, false);
    }

    public static boolean findSafeEscapeDirection(
            EntityAutomaton bot,
            double desiredX,
            double desiredZ,
            double[] outSafeDir) {
        return findSafeLevelDirection(bot, desiredX, desiredZ, MAX_SAFE_DROP_BLOCKS, outSafeDir);
    }

    public static boolean findSafeLevelDirection(
            EntityAutomaton bot,
            double desiredX,
            double desiredZ,
            int maxDropBlocks,
            double[] outSafeDir) {
        double magSq = desiredX * desiredX + desiredZ * desiredZ;
        double baseX;
        double baseZ;
        if (!Double.isFinite(magSq) || magSq < 1.0E-8D) {
            float yawRad = bot != null ? bot.rotationYaw * 0.017453292F : 0.0F;
            baseX = -Math.sin(yawRad);
            baseZ = Math.cos(yawRad);
        } else {
            double invMag = 1.0D / Math.sqrt(magSq);
            baseX = desiredX * invMag;
            baseZ = desiredZ * invMag;
        }
        for (int i = 0; i < ESCAPE_ANGLES.length; i++) {
            double cos = Math.cos(ESCAPE_ANGLES[i]);
            double sin = Math.sin(ESCAPE_ANGLES[i]);
            double cx = baseX * cos - baseZ * sin;
            double cz = baseX * sin + baseZ * cos;
            if (isDirectionLevelSafe(bot, cx, cz, maxDropBlocks)) {
                outSafeDir[0] = cx;
                outSafeDir[1] = cz;
                return true;
            }
        }
        outSafeDir[0] = 0.0D;
        outSafeDir[1] = 0.0D;
        return false;
    }

    public static boolean isPointGroundSafe(World world, double x, double y, double z) {
        return isPointLevelSafe(world, x, y, z, MAX_SAFE_DROP_BLOCKS, true);
    }

    public static boolean isPointLevelSafe(World world, double x, double y, double z, int maxDropBlocks) {
        return isPointLevelSafe(world, x, y, z, maxDropBlocks, false);
    }

    public static boolean isPointLevelSafe(
            World world,
            double x,
            double y,
            double z,
            int maxDropBlocks,
            boolean allowWaterLanding) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            return false;
        }
        int bx = MathHelper.floor(x);
        int by = MathHelper.floor(y + 0.1D);
        int bz = MathHelper.floor(z);
        int dropLimit = Math.max(0, maxDropBlocks);
        BlockPos.PooledMutableBlockPos cursor = BlockPos.PooledMutableBlockPos.retain(bx, by, bz);
        try {
            if (!world.isBlockLoaded(cursor)) {
                return false;
            }
            IBlockState feetState = world.getBlockState(cursor);
            if (HazardBlockClassifier.isDamagingContactBlock(world, cursor, feetState)) {
                return false;
            }
            if (CellClassifier.isSolidSupport(world, cursor)) {
                return true;
            }
            for (int drop = 1; drop <= dropLimit; drop++) {
                int dy = by - drop;
                if (dy < 0) {
                    return false;
                }
                cursor.setPos(bx, dy, bz);
                if (!world.isBlockLoaded(cursor)) {
                    return false;
                }
                IBlockState belowState = world.getBlockState(cursor);
                if (HazardBlockClassifier.isDamagingContactBlock(world, cursor, belowState)) {
                    return false;
                }
                if (belowState.getMaterial().isLiquid()) {
                    return allowWaterLanding && belowState.getMaterial() == net.minecraft.block.material.Material.WATER;
                }
                if (CellClassifier.isSolidSupport(world, cursor)) {
                    return true;
                }
            }
            return false;
        } finally {
            cursor.release();
        }
    }

    public static boolean isNarrowElevatedStand(World world, double x, double y, double z) {
        if (world == null || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            return false;
        }
        int bx = MathHelper.floor(x);
        int by = MathHelper.floor(y + 0.1D);
        int bz = MathHelper.floor(z);
        double cx = bx + 0.5D;
        double cz = bz + 0.5D;
        int dropSides = 0;
        if (!isPointLevelSafe(world, cx + 1.0D, by, cz, SPACING_MAX_DROP_BLOCKS, false)) dropSides++;
        if (!isPointLevelSafe(world, cx - 1.0D, by, cz, SPACING_MAX_DROP_BLOCKS, false)) dropSides++;
        if (!isPointLevelSafe(world, cx, by, cz + 1.0D, SPACING_MAX_DROP_BLOCKS, false)) dropSides++;
        if (!isPointLevelSafe(world, cx, by, cz - 1.0D, SPACING_MAX_DROP_BLOCKS, false)) dropSides++;
        return dropSides >= 2;
    }

    public static boolean isExposedLedge(World world, BlockPos feetPos) {
        if (world == null || feetPos == null) {
            return false;
        }
        double cx = feetPos.getX() + 0.5D;
        double cy = feetPos.getY();
        double cz = feetPos.getZ() + 0.5D;
        return !isPointGroundSafe(world, cx + 1.0D, cy, cz)
                || !isPointGroundSafe(world, cx - 1.0D, cy, cz)
                || !isPointGroundSafe(world, cx, cy, cz + 1.0D)
                || !isPointGroundSafe(world, cx, cy, cz - 1.0D);
    }

    public static boolean hasJumpHeadroom(EntityAutomaton bot) {
        if (bot == null || bot.world == null) {
            return true;
        }
        net.minecraft.util.math.AxisAlignedBB box = bot.getEntityBoundingBox();
        if (box == null) {
            return true;
        }
        net.minecraft.util.math.AxisAlignedBB headCheck = new net.minecraft.util.math.AxisAlignedBB(
                box.minX + 0.04D,
                box.maxY + 0.02D,
                box.minZ + 0.04D,
                box.maxX - 0.04D,
                box.maxY + 0.92D,
                box.maxZ - 0.04D);
        return bot.world.getCollisionBoxes(bot, headCheck).isEmpty();
    }
}
