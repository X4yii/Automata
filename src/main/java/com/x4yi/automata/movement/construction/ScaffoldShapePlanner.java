package com.x4yi.automata.movement.construction;

import javax.annotation.Nullable;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.movement.CellClassifier;
import com.x4yi.automata.navigation.BlockCellType;
import com.x4yi.automata.navigation.INavigationWorldView;

public final class ScaffoldShapePlanner {

    private static final float COST_SCAFFOLD_ESCALATION = 0.75F;
    private static final float STRANDED_FOLLOWER_PENALTY = 8.5F;
    private static final EnumFacing[] SPIRAL_ORDER = {
        EnumFacing.NORTH,
        EnumFacing.EAST,
        EnumFacing.SOUTH,
        EnumFacing.WEST
    };

    private ScaffoldShapePlanner() {}

    public static float scoreShape(ScaffoldShape shape, int currentScaffolds, int followerCount) {
        int clampedFollowers = Math.max(0, Math.min(4, followerCount));
        float cost = shape.getBaseCost() + currentScaffolds * COST_SCAFFOLD_ESCALATION;
        if (clampedFollowers > 0) {
            cost -= shape.getSharedUseBonus() * Math.min(2, clampedFollowers);
            if (shape.leavesFollowersStranded() && clampedFollowers >= Math.max(1, AutomataConfig.stairMinFollowers)) {
                cost += STRANDED_FOLLOWER_PENALTY * clampedFollowers;
            }
        }
        return Math.max((float) AutomataConfig.minScaffoldCost, cost);
    }

    public static ScaffoldShape selectVerticalShape(int followerCount) {
        if (followerCount >= Math.max(1, AutomataConfig.stairMinFollowers)) {
            return ScaffoldShape.PLATFORM_PILLAR;
        }
        return ScaffoldShape.PILLAR;
    }

    public static boolean shouldPlacePlatformAtLevel(int pillarLevel, int followerCount) {
        if (followerCount < Math.max(1, AutomataConfig.stairMinFollowers)) {
            return false;
        }
        int interval = Math.max(1, AutomataConfig.platformPillarInterval);
        return pillarLevel > 0 && (pillarLevel % interval == 0);
    }

    public static EnumFacing computeSpiralPlatformFacing(int pillarLevel) {
        int interval = Math.max(1, AutomataConfig.platformPillarInterval);
        int idx = Math.floorMod(pillarLevel / interval, SPIRAL_ORDER.length);
        return SPIRAL_ORDER[idx];
    }

    public static boolean hasValidDiagonalHelper(
            INavigationWorldView world,
            int fromX,
            int y,
            int fromZ,
            int dx,
            int dz) {
        if (dx == 0 || dz == 0) {
            return false;
        }
        boolean helperA = isHelperUsable(world, fromX + dx, y, fromZ);
        boolean helperB = isHelperUsable(world, fromX, y, fromZ + dz);
        return helperA || helperB;
    }

    public static int diagonalBlockCost(
            INavigationWorldView world,
            int fromX,
            int y,
            int fromZ,
            int dx,
            int dz) {
        if (world.isSolidSupport(fromX + dx, y - 1, fromZ) || world.isSolidSupport(fromX, y - 1, fromZ + dz)) {
            return 1;
        }
        return 2;
    }

    @Nullable
    public static BlockPos chooseCardinalHelperSupport(
            WorldServer world,
            BlockPos fromFeet,
            int targetX,
            int targetY,
            int targetZ) {
        int dx = Integer.compare(targetX, fromFeet.getX());
        int dz = Integer.compare(targetZ, fromFeet.getZ());
        if (dx == 0 || dz == 0) {
            return null;
        }
        BlockPos candA = new BlockPos(fromFeet.getX() + dx, targetY - 1, fromFeet.getZ());
        BlockPos candB = new BlockPos(fromFeet.getX(), targetY - 1, fromFeet.getZ() + dz);
        if (world.isBlockLoaded(candA) && CellClassifier.isSolidSupport(world, candA)) {
            return candA;
        }
        if (world.isBlockLoaded(candB) && CellClassifier.isSolidSupport(world, candB)) {
            return candB;
        }
        if (world.isBlockLoaded(candA) && world.getBlockState(candA).getMaterial().isReplaceable()) {
            return candA;
        }
        if (world.isBlockLoaded(candB) && world.getBlockState(candB).getMaterial().isReplaceable()) {
            return candB;
        }
        return candA;
    }

    private static boolean isHelperUsable(INavigationWorldView world, int hx, int y, int hz) {
        if (!world.isPassable(hx, y, hz) || !world.isPassable(hx, y + 1, hz)) {
            return false;
        }
        byte below = world.getCellType(hx, y - 1, hz);
        return below != BlockCellType.HAZARD && below != BlockCellType.UNLOADED;
    }
}
