package com.x4yi.automata.movement;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

import com.x4yi.automata.compat.AquaAcrobaticsCompat;

public final class AquaticMotionPolicy {

    public static final double MIN_SWIM_ENTER_DEPTH = 1.45D;
    public static final double MIN_SWIM_KEEP_DEPTH = 1.20D;
    public static final int AIR_SURFACE_ENTER = 75;
    public static final int AIR_SURFACE_ENTER_MINING = 55;
    public static final int AIR_EMERGENCY_THRESHOLD = 45;
    public static final int AIR_SURFACE_EXIT_SLOW = 270;
    public static final int AIR_SURFACE_EXIT_FAST = 285;
    public static final int DEFAULT_MAX_AIR = 300;
    public static final double SUBMERGED_SURFACE_CLEARANCE = 0.90D;
    public static final double FLOOR_CLEARANCE = 0.35D;

    private static final int MAX_DOWN_SCAN = 8;
    private static final int MAX_UP_SCAN = 24;

    public record WaterColumnInfo(
            double floorY,
            double surfaceY,
            double depth,
            boolean hasCeilingAbove,
            boolean inBubbleColumn,
            boolean reachedSurface) {

        public WaterColumnInfo(
                double floorY,
                double surfaceY,
                double depth,
                boolean hasCeilingAbove,
                boolean inBubbleColumn) {
            this(floorY, surfaceY, depth, hasCeilingAbove, inBubbleColumn, true);
        }
    }

    private AquaticMotionPolicy() {}

    public static WaterColumnInfo sampleWaterColumn(World world, double x, double posY, double z, float eyeHeight) {
        int bx = MathHelper.floor(x);
        int by = MathHelper.clamp(MathHelper.floor(posY), 1, 254);
        int bz = MathHelper.floor(z);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(bx, by, bz);

        if (!world.isBlockLoaded(cursor)) {
            return new WaterColumnInfo(posY, posY, 0.0D, false, false, false);
        }

        int eyeY = MathHelper.clamp(MathHelper.floor(posY + eyeHeight), 1, 254);
        cursor.setPos(bx, eyeY, bz);
        boolean inBubble = AquaAcrobaticsCompat.isAirRefillBubbleColumn(world.getBlockState(cursor));

        cursor.setPos(bx, by, bz);
        IBlockState atFeet = world.getBlockState(cursor);
        if (!isWaterCell(atFeet)) {
            cursor.setPos(bx, Math.min(254, by + 1), bz);
            IBlockState above = world.getBlockState(cursor);
            if (isWaterCell(above)) {
                by = by + 1;
            } else {
                return new WaterColumnInfo(posY, posY, 0.0D, false, inBubble, true);
            }
        }

        int topWaterY = by;
        boolean ceilingAbove = false;
        boolean reachedSurface = false;
        for (int dy = 1; dy <= MAX_UP_SCAN; dy++) {
            int checkY = by + dy;
            if (checkY > 254) {
                reachedSurface = true;
                break;
            }
            cursor.setPos(bx, checkY, bz);
            IBlockState state = world.getBlockState(cursor);
            if (isWaterCell(state)) {
                topWaterY = checkY;
            } else {
                ceilingAbove = state.getMaterial().blocksMovement();
                reachedSurface = true;
                break;
            }
        }

        int bottomWaterY = by;
        for (int dy = 1; dy <= MAX_DOWN_SCAN; dy++) {
            int checkY = by - dy;
            if (checkY < 1) {
                break;
            }
            cursor.setPos(bx, checkY, bz);
            IBlockState state = world.getBlockState(cursor);
            if (isWaterCell(state)) {
                bottomWaterY = checkY;
            } else {
                break;
            }
        }

        double floorY = bottomWaterY;
        double surfaceY = topWaterY + 1.0D;
        double depth = Math.max(0.0D, surfaceY - floorY);
        return new WaterColumnInfo(floorY, surfaceY, depth, ceilingAbove, inBubble, reachedSurface);
    }

    private static boolean isWaterCell(IBlockState state) {
        return AquaAcrobaticsCompat.isSwimmableWater(state);
    }

    public static boolean updateAirSurfaceHysteresis(
            boolean currentlySurfacing,
            int air,
            boolean inWater,
            boolean hasWaterBreathing,
            boolean inBubbleColumn,
            boolean miningActive,
            boolean slowAirReplenish) {
        return updateAirSurfaceHysteresis(
                currentlySurfacing, air, inWater, hasWaterBreathing, inBubbleColumn,
                miningActive, slowAirReplenish, 0, DEFAULT_MAX_AIR);
    }

    public static boolean updateAirSurfaceHysteresis(
            boolean currentlySurfacing,
            int air,
            boolean inWater,
            boolean hasWaterBreathing,
            boolean inBubbleColumn,
            boolean miningActive,
            boolean slowAirReplenish,
            int respirationLevel,
            int maxObservedAir) {
        if (!inWater || hasWaterBreathing) {
            return false;
        }
        if (inBubbleColumn && !currentlySurfacing) {
            return false;
        }
        int baseEnter = miningActive ? AIR_SURFACE_ENTER_MINING : AIR_SURFACE_ENTER;
        int respDiscount = Math.max(0, Math.min(3, respirationLevel)) * 10;
        int enter = Math.max(25, baseEnter - respDiscount);
        int rawExit = slowAirReplenish ? AIR_SURFACE_EXIT_SLOW : AIR_SURFACE_EXIT_FAST;
        int safeMaxAir = Math.max(enter + 25, maxObservedAir);
        int exit = Math.min(rawExit, safeMaxAir - 15);
        if (currentlySurfacing) {
            return air < exit;
        }
        return air <= enter;
    }

    public static boolean isAirEmergency(
            int air,
            boolean inWater,
            boolean hasWaterBreathing,
            boolean inBubbleColumn,
            boolean hasCeilingAbove) {
        if (!inWater || hasWaterBreathing || inBubbleColumn) {
            return false;
        }
        if (air <= AIR_EMERGENCY_THRESHOLD) {
            return true;
        }
        return hasCeilingAbove && air <= AIR_SURFACE_ENTER;
    }

    public static boolean shouldSwimPose(
            boolean aquaLoaded,
            boolean currentlySwimming,
            boolean inWater,
            boolean eyesInWater,
            double waterDepth,
            boolean swimDesired,
            boolean surfacingForAir,
            boolean hasCeilingAbove,
            boolean canStandUp,
            boolean downed,
            boolean riding,
            boolean flightActive) {
        if (!aquaLoaded || downed || riding || flightActive) {
            return false;
        }
        if (surfacingForAir) {
            return inWater && (hasCeilingAbove || !canStandUp);
        }
        if (!inWater) {
            return currentlySwimming && !canStandUp;
        }
        if (currentlySwimming) {
            return (swimDesired && (eyesInWater || waterDepth >= MIN_SWIM_KEEP_DEPTH)) || !canStandUp;
        }
        return swimDesired && (eyesInWater || waterDepth >= MIN_SWIM_ENTER_DEPTH);
    }

    public static boolean isDeepWaterContext(
            boolean inWater,
            boolean eyesInWater,
            boolean swimming,
            double waterDepth,
            boolean onGround) {
        if (!inWater) {
            return false;
        }
        if (swimming || eyesInWater || waterDepth >= MIN_SWIM_ENTER_DEPTH) {
            return true;
        }
        return !onGround && waterDepth >= MIN_SWIM_KEEP_DEPTH;
    }

    public static double computeSubmergedCruiseY(
            double desiredY,
            double floorY,
            double surfaceY,
            double waterDepth,
            boolean exitingToDryShore) {
        if (exitingToDryShore || waterDepth < MIN_SWIM_ENTER_DEPTH) {
            return desiredY;
        }
        double maxY = surfaceY - SUBMERGED_SURFACE_CLEARANCE;
        double minY = floorY + FLOOR_CLEARANCE;
        if (minY > maxY) {
            return (floorY + surfaceY) * 0.5D - 0.30D;
        }
        return Math.max(minY, Math.min(maxY, desiredY));
    }

    public static double computeSurfaceBreathingMotionY(
            boolean eyesInWater,
            double currentMotionY,
            double posY,
            double surfaceY,
            float eyeHeight) {
        if (eyesInWater) {
            return Math.min(0.16D, Math.max(currentMotionY + 0.045D, 0.10D));
        }
        double idealFeetY = surfaceY - Math.max(0.28D, eyeHeight - 0.12D);
        double dy = idealFeetY - posY;
        if (dy > 0.12D) {
            return Math.min(0.06D, Math.max(currentMotionY, 0.03D));
        }
        if (dy < -0.15D) {
            return Math.max(-0.04D, Math.min(currentMotionY, -0.02D));
        }
        return MathHelper.clamp(currentMotionY * 0.4D, -0.015D, 0.02D);
    }

    public static boolean shouldAllowVerticalLookThrust(
            double lookY,
            boolean isJumping,
            boolean surfacingForAir,
            boolean waterAboveHead) {
        if (lookY <= 0.0D || waterAboveHead) {
            return true;
        }
        return isJumping || surfacingForAir;
    }

    public static double applyAquaWaterGravity(double motionY, boolean sprinting, boolean noGravity) {
        if (sprinting || noGravity) {
            return motionY;
        }
        double next = motionY - 0.005D;
        if (motionY <= 0.0D && Math.abs(next) < 0.003D) {
            return -0.003D;
        }
        return next;
    }
}
