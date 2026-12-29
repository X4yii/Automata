package com.x4yi.automata.navigation;

final class GroundTransitions {

    private GroundTransitions() {}

    static boolean canStandAt(INavigationWorldView world, int x, int y, int z) {
        return world.isSolidSupport(x, y - 1, z) && hasBodyClearance(world, x, y, z);
    }

    static boolean canSwimAt(INavigationWorldView world, int cx, int cy, int cz, int nx, int ny, int nz) {
        if (!(world.isWater(cx, cy, cz) || world.isWater(cx, cy - 1, cz) || world.isWater(nx, ny, nz) || world.isWater(nx, ny - 1, nz))) {
            return false;
        }
        if (world.isWater(nx, ny, nz)) {
            return world.isPassable(nx, ny, nz) && (world.isPassable(nx, ny + 1, nz) || world.isWater(nx, ny + 1, nz));
        }
        return world.isWater(nx, ny - 1, nz) && hasBodyClearance(world, nx, ny, nz);
    }

    static boolean hasBodyClearance(INavigationWorldView world, int x, int y, int z) {
        return world.isPassable(x, y, z) && world.isPassable(x, y + 1, z);
    }

    static int traceSafeFallY(INavigationWorldView world, int x, int startY, int z, int maxFall) {
        int minAllowedY = Math.max(0, startY - maxFall);
        for (int y = startY - 1; y >= minAllowedY; y--) {
            byte cell = world.getCellType(x, y, z);
            if (cell == BlockCellType.HAZARD || cell == BlockCellType.UNLOADED || cell == BlockCellType.TALL_OBSTACLE) {
                return Integer.MIN_VALUE;
            }
            if (cell == BlockCellType.SOLID || cell == BlockCellType.UNBREAKABLE || cell == BlockCellType.LOW_SOLID) {
                return y + 1;
            }
        }
        return Integer.MIN_VALUE;
    }

    static void expandCardinalGround(
            INavigationWorldView world,
            PathSearchContext.ScratchBuffers buf,
            PathfindingSettings settings,
            long parentKey,
            int cx,
            int cy,
            int cz,
            float currentG,
            int goalX,
            int goalY,
            int goalZ,
            boolean grounded,
            boolean onLowSupport,
            boolean canScaffoldMore) {
        boolean headClear = world.isPassable(cx, cy + 2, cz);
        for (int dir = 0; dir < 4; dir++) {
            int dx = PathSearchContext.CARDINAL_DX[dir];
            int dz = PathSearchContext.CARDINAL_DZ[dir];
            int nx = cx + dx;
            int nz = cz + dz;

            if (canStandAt(world, nx, cy, nz)) {
                PathSearchContext.offerNode(world, buf, parentKey, nx, cy, nz, currentG + PathSearchContext.COST_CARDINAL, PathNodeAction.WALK, goalX, goalY, goalZ);
            } else if (canSwimAt(world, cx, cy, cz, nx, cy, nz)) {
                PathSearchContext.offerNode(world, buf, parentKey, nx, cy, nz, currentG + PathSearchContext.COST_CARDINAL, PathNodeAction.WALK, goalX, goalY, goalZ);
                if (headClear && canSwimAt(world, cx, cy, cz, nx, cy + 1, nz)) {
                    PathSearchContext.offerNode(world, buf, parentKey, nx, cy + 1, nz, currentG + PathSearchContext.COST_JUMP_UP, PathNodeAction.JUMP, goalX, goalY, goalZ);
                }
                if (canSwimAt(world, cx, cy, cz, nx, cy - 1, nz)) {
                    PathSearchContext.offerNode(world, buf, parentKey, nx, cy - 1, nz, currentG + PathSearchContext.COST_FALL_PER_BLOCK, PathNodeAction.FALL, goalX, goalY, goalZ);
                }
            } else if (headClear
                    && canStandAt(world, nx, cy + 1, nz)
                    && (!onLowSupport || world.isLowSolid(nx, cy, nz))) {
                PathSearchContext.offerNode(world, buf, parentKey, nx, cy + 1, nz, currentG + PathSearchContext.COST_JUMP_UP, PathNodeAction.JUMP, goalX, goalY, goalZ);
            } else if (world.isPassable(nx, cy, nz) && world.isPassable(nx, cy + 1, nz)) {
                int landY = traceSafeFallY(world, nx, cy, nz, settings.maxFallDistance());
                if (landY != Integer.MIN_VALUE) {
                    int drop = cy - landY;
                    float fallCost = PathSearchContext.COST_CARDINAL + drop * PathSearchContext.COST_FALL_PER_BLOCK;
                    PathSearchContext.offerNode(world, buf, parentKey, nx, landY, nz, currentG + fallCost, PathNodeAction.FALL, goalX, goalY, goalZ);
                } else if (grounded && canScaffoldMore) {
                    ScaffoldTransitions.tryBridge(world, buf, parentKey, nx, cy, nz, currentG, goalX, goalY, goalZ);
                }
            } else if (settings.allowBreakThrough()) {
                ScaffoldTransitions.tryBreakThroughMoves(world, buf, parentKey, cx, cy, cz, nx, nz, currentG, goalX, goalY, goalZ, onLowSupport);
            }

            if (grounded && !onLowSupport && canScaffoldMore && headClear) {
                ScaffoldTransitions.tryStairUp(world, buf, settings, parentKey, nx, cy, nz, currentG, goalX, goalY, goalZ);
            }
            if (grounded && settings.allowSprintJump() && headClear) {
                ParkourTransitions.trySprintJump(world, buf, parentKey, cx, cy, cz, dx, dz, currentG, goalX, goalY, goalZ, onLowSupport);
            }
        }
    }

    static void expandWaterVertical(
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
        if (world.isPassable(cx, cy + 1, cz) && world.isWater(cx, cy + 1, cz)) {
            PathSearchContext.offerNode(world, buf, parentKey, cx, cy + 1, cz, currentG + PathSearchContext.COST_JUMP_UP, PathNodeAction.JUMP, goalX, goalY, goalZ);
        }
        if (world.isPassable(cx, cy - 1, cz) && world.isWater(cx, cy - 1, cz)) {
            PathSearchContext.offerNode(world, buf, parentKey, cx, cy - 1, cz, currentG + PathSearchContext.COST_FALL_PER_BLOCK, PathNodeAction.FALL, goalX, goalY, goalZ);
        }
    }

    static void expandDiagonals(
            INavigationWorldView world,
            PathSearchContext.ScratchBuffers buf,
            PathfindingSettings settings,
            long parentKey,
            int cx,
            int cy,
            int cz,
            float currentG,
            int goalX,
            int goalY,
            int goalZ,
            boolean grounded) {
        for (int dir = 0; dir < 4; dir++) {
            int dx = PathSearchContext.DIAG_DX[dir];
            int dz = PathSearchContext.DIAG_DZ[dir];
            int nx = cx + dx;
            int nz = cz + dz;

            if (!hasBodyClearance(world, cx + dx, cy, cz) || !hasBodyClearance(world, cx, cy, cz + dz)) {
                continue;
            }
            if (canStandAt(world, nx, cy, nz) || canSwimAt(world, cx, cy, cz, nx, cy, nz)) {
                PathSearchContext.offerNode(world, buf, parentKey, nx, cy, nz, currentG + PathSearchContext.COST_DIAGONAL, PathNodeAction.WALK, goalX, goalY, goalZ);
            } else if (world.isPassable(nx, cy, nz) && world.isPassable(nx, cy + 1, nz)) {
                int landY = traceSafeFallY(world, nx, cy, nz, settings.maxFallDistance());
                if (landY != Integer.MIN_VALUE) {
                    int drop = cy - landY;
                    float fallCost = PathSearchContext.COST_DIAGONAL + drop * PathSearchContext.COST_FALL_PER_BLOCK;
                    PathSearchContext.offerNode(world, buf, parentKey, nx, landY, nz, currentG + fallCost, PathNodeAction.FALL, goalX, goalY, goalZ);
                } else if (grounded && settings.allowScaffolding()) {
                    ScaffoldTransitions.tryDiagonalBridge(world, buf, settings, parentKey, cx, cy, cz, dx, dz, nx, nz, currentG, goalX, goalY, goalZ);
                }
            }
        }
    }
}
