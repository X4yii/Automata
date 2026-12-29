package com.x4yi.automata.navigation;

import com.x4yi.automata.movement.construction.ScaffoldShape;
import com.x4yi.automata.movement.construction.ScaffoldShapePlanner;

final class ScaffoldTransitions {

    private ScaffoldTransitions() {}

    static void tryBridge(
            INavigationWorldView world,
            PathSearchContext.ScratchBuffers buf,
            long parentKey,
            int nx,
            int cy,
            int nz,
            float currentG,
            int goalX,
            int goalY,
            int goalZ) {
        if (world.getCellType(nx, cy - 1, nz) == BlockCellType.HAZARD) {
            return;
        }
        float bridgeCost = ScaffoldShapePlanner.scoreShape(ScaffoldShape.BRIDGE, buf.currentScaffolds, buf.followerCount);
        PathSearchContext.offerNode(world, buf, parentKey, nx, cy, nz, currentG + bridgeCost, PathNodeAction.BRIDGE, goalX, goalY, goalZ);
    }

    static void tryDiagonalBridge(
            INavigationWorldView world,
            PathSearchContext.ScratchBuffers buf,
            PathfindingSettings settings,
            long parentKey,
            int cx,
            int cy,
            int cz,
            int dx,
            int dz,
            int nx,
            int nz,
            float currentG,
            int goalX,
            int goalY,
            int goalZ) {
        if (world.getCellType(nx, cy - 1, nz) == BlockCellType.HAZARD
                || !ScaffoldShapePlanner.hasValidDiagonalHelper(world, cx, cy, cz, dx, dz)) {
            return;
        }
        int needed = ScaffoldShapePlanner.diagonalBlockCost(world, cx, cy, cz, dx, dz);
        if (settings.availableScaffoldBlocks() == Integer.MAX_VALUE
                || buf.currentScaffolds + needed <= settings.availableScaffoldBlocks()) {
            float diagBridgeCost = ScaffoldShapePlanner.scoreShape(
                    ScaffoldShape.DIAGONAL_BRIDGE, buf.currentScaffolds, buf.followerCount);
            PathSearchContext.offerNode(world, buf, parentKey, nx, cy, nz, currentG + diagBridgeCost, PathNodeAction.BRIDGE_DIAGONAL, goalX, goalY, goalZ);
        }
    }

    static void tryStairUp(
            INavigationWorldView world,
            PathSearchContext.ScratchBuffers buf,
            PathfindingSettings settings,
            long parentKey,
            int nx,
            int cy,
            int nz,
            float currentG,
            int goalX,
            int goalY,
            int goalZ) {
        if (!(goalY > cy || !GroundTransitions.canStandAt(world, nx, cy, nz))
                || !world.isPassable(nx, cy, nz)
                || !world.isPassable(nx, cy + 1, nz)
                || !world.isPassable(nx, cy + 2, nz)
                || world.getCellType(nx, cy, nz) == BlockCellType.HAZARD
                || world.getCellType(nx, cy - 1, nz) == BlockCellType.HAZARD) {
            return;
        }
        int neededForStair = world.isSolidSupport(nx, cy - 1, nz) ? 1 : 2;
        boolean hasStairBudget = settings.availableScaffoldBlocks() == Integer.MAX_VALUE
                || buf.currentScaffolds + neededForStair <= settings.availableScaffoldBlocks();
        if (hasStairBudget) {
            float stairCost = ScaffoldShapePlanner.scoreShape(ScaffoldShape.STAIR_UP, buf.currentScaffolds, buf.followerCount);
            PathSearchContext.offerNode(world, buf, parentKey, nx, cy + 1, nz, currentG + stairCost, PathNodeAction.STAIR_UP, goalX, goalY, goalZ);
        }
    }

    static void tryPillarUp(
            INavigationWorldView world,
            PathSearchContext.ScratchBuffers buf,
            long parentKey,
            int cx,
            int cy,
            int cz,
            float currentG,
            int goalX,
            int goalY,
            int goalZ) {
        if (goalY > cy
                && world.isPassable(cx, cy + 1, cz)
                && world.isPassable(cx, cy + 2, cz)
                && world.getCellType(cx, cy, cz) != BlockCellType.HAZARD) {
            float pillarCost = ScaffoldShapePlanner.scoreShape(ScaffoldShape.PILLAR, buf.currentScaffolds, buf.followerCount);
            PathSearchContext.offerNode(world, buf, parentKey, cx, cy + 1, cz, currentG + pillarCost, PathNodeAction.PILLAR_UP, goalX, goalY, goalZ);
        }
    }

    static void tryBreakThroughMoves(
            INavigationWorldView world,
            PathSearchContext.ScratchBuffers buf,
            long parentKey,
            int cx,
            int cy,
            int cz,
            int nx,
            int nz,
            float currentG,
            int goalX,
            int goalY,
            int goalZ,
            boolean onLowSupport) {
        boolean canAscendBreak = (!onLowSupport || world.isLowSolid(nx, cy, nz))
                && (goalY > cy || (world.isPassable(nx, cy + 2, nz) && !world.isPassable(nx, cy, nz)));
        if (canAscendBreak
                && isBreakableCell(world, cx, cy + 2, cz)
                && isBreakableCell(world, nx, cy + 1, nz)
                && isBreakableCell(world, nx, cy + 2, nz)
                && world.isSolidSupport(nx, cy, nz)) {
            PathSearchContext.offerNode(world, buf, parentKey, nx, cy + 1, nz, currentG + PathSearchContext.COST_BREAK_THROUGH + 2.0F, PathNodeAction.BREAK_THROUGH, goalX, goalY, goalZ);
        }
        if (goalY < cy
                && isBreakableCell(world, nx, cy - 1, nz)
                && isBreakableCell(world, nx, cy, nz)
                && isBreakableCell(world, nx, cy + 1, nz)
                && world.isSolidSupport(nx, cy - 2, nz)) {
            PathSearchContext.offerNode(world, buf, parentKey, nx, cy - 1, nz, currentG + PathSearchContext.COST_BREAK_THROUGH + 2.0F, PathNodeAction.BREAK_THROUGH, goalX, goalY, goalZ);
        }
        if (isBreakableCell(world, nx, cy, nz)
                && isBreakableCell(world, nx, cy + 1, nz)
                && world.isSolidSupport(nx, cy - 1, nz)) {
            PathSearchContext.offerNode(world, buf, parentKey, nx, cy, nz, currentG + PathSearchContext.COST_BREAK_THROUGH, PathNodeAction.BREAK_THROUGH, goalX, goalY, goalZ);
        }
    }

    private static boolean isBreakableCell(INavigationWorldView world, int x, int y, int z) {
        if (y < 0 || y > 255) {
            return false;
        }
        byte cell = world.getCellType(x, y, z);
        return cell != BlockCellType.HAZARD
                && cell != BlockCellType.UNLOADED
                && cell != BlockCellType.UNBREAKABLE;
    }
}
