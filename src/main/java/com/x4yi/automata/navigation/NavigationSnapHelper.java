package com.x4yi.automata.navigation;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.x4yi.automata.movement.CellClassifier;

public final class NavigationSnapHelper {

    private static final int[][] HORIZONTAL_OFFSETS = {
        { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 },
        { 1, 1 }, { 1, -1 }, { -1, 1 }, { -1, -1 }
    };

    private NavigationSnapHelper() {}

    public static BlockPos snapStartPos(World world, BlockPos raw) {
        if (isPassableBody(world, raw)) {
            if (isSupportedOrFluid(world, raw)) {
                return raw;
            }
            for (int dy = 1; dy <= 2; dy++) {
                BlockPos below = raw.down(dy);
                if (isPassableBody(world, below) && isSupportedOrFluid(world, below)) {
                    return below;
                }
            }
            return raw;
        }
        BlockPos up = raw.up();
        if (isPassableBody(world, up)) {
            return up;
        }
        for (int[] off : HORIZONTAL_OFFSETS) {
            BlockPos cand = raw.add(off[0], 0, off[1]);
            if (isPassableBody(world, cand) && isSupportedOrFluid(world, cand)) {
                return cand;
            }
            BlockPos candUp = raw.add(off[0], 1, off[1]);
            if (isPassableBody(world, candUp) && isSupportedOrFluid(world, candUp)) {
                return candUp;
            }
        }
        return raw;
    }

    public static BlockPos snapGoalPos(World world, BlockPos raw, BlockPos start) {
        if (isPassableBody(world, raw)) {
            if (isSupportedOrFluid(world, raw)) {
                return raw;
            }
            for (int dy = 1; dy <= 3; dy++) {
                BlockPos below = raw.down(dy);
                if (isPassableBody(world, below) && isSupportedOrFluid(world, below)) {
                    return below;
                }
            }
            return raw;
        }
        BlockPos up = raw.up();
        if (isPassableBody(world, up) && isSupportedOrFluid(world, up)) {
            return up;
        }
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int dy = 0; dy >= -1; dy--) {
            for (int[] off : HORIZONTAL_OFFSETS) {
                BlockPos cand = raw.add(off[0], dy, off[1]);
                if (!isPassableBody(world, cand) || !isSupportedOrFluid(world, cand)) {
                    continue;
                }
                double dSq = cand.distanceSq(start);
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    best = cand;
                }
            }
            if (best != null) {
                return best;
            }
        }
        return raw;
    }

    private static boolean isPassableBody(World world, BlockPos feet) {
        if (feet.getY() < 1 || feet.getY() > 253 || !world.isBlockLoaded(feet)) {
            return false;
        }
        byte feetCell = CellClassifier.classify(world, feet, world.getBlockState(feet));
        if (feetCell != BlockCellType.AIR && feetCell != BlockCellType.WATER && feetCell != BlockCellType.DOOR_CLOSED) {
            return false;
        }
        BlockPos head = feet.up();
        if (!world.isBlockLoaded(head)) {
            return false;
        }
        byte headCell = CellClassifier.classify(world, head, world.getBlockState(head));
        return headCell == BlockCellType.AIR || headCell == BlockCellType.WATER || headCell == BlockCellType.DOOR_CLOSED;
    }

    public static boolean isGoalSupported(World world, BlockPos goal) {
        if (world == null || goal == null || goal.getY() < 1 || !world.isBlockLoaded(goal)) {
            return false;
        }
        return isSupportedOrFluid(world, goal);
    }

    private static boolean isSupportedOrFluid(World world, BlockPos feet) {
        byte feetCell = CellClassifier.classify(world, feet, world.getBlockState(feet));
        if (feetCell == BlockCellType.WATER) {
            return true;
        }
        BlockPos below = feet.down();
        if (!world.isBlockLoaded(below)) {
            return false;
        }
        byte belowCell = CellClassifier.classify(world, below, world.getBlockState(below));
        return belowCell == BlockCellType.SOLID
                || belowCell == BlockCellType.UNBREAKABLE
                || belowCell == BlockCellType.LOW_SOLID
                || belowCell == BlockCellType.WATER;
    }
}
