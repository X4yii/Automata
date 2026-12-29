package com.x4yi.automata.navigation;

final class FlightTransitions {

    private FlightTransitions() {}

    static boolean isAirFlightCell(INavigationWorldView world, int x, int y, int z) {
        return world.getCellType(x, y, z) == BlockCellType.AIR;
    }

    static void tryWingFlightMoves(
            INavigationWorldView world,
            PathSearchContext.ScratchBuffers buf,
            long parentKey,
            byte parentAction,
            int cx,
            int cy,
            int cz,
            float currentG,
            int goalX,
            int goalY,
            int goalZ,
            int maxFlightY) {
        byte originCell = world.getCellType(cx, cy, cz);
        if (originCell == BlockCellType.HAZARD || originCell == BlockCellType.WATER) {
            return;
        }
        boolean parentWasAir = parentAction == PathNodeAction.FLY || parentAction == PathNodeAction.GLIDE_DOWN;
        float takeoffCost = parentWasAir ? 0.0F : PathSearchContext.COST_TAKEOFF;
        boolean originThreeTall = isAirFlightCell(world, cx, cy + 2, cz);

        if (cy + 1 <= maxFlightY
                && originThreeTall
                && isAirFlightCell(world, cx, cy + 1, cz)
                && isAirFlightCell(world, cx, cy + 3, cz)) {
            PathSearchContext.offerNode(world, buf, parentKey, cx, cy + 1, cz, currentG + takeoffCost + PathSearchContext.COST_FLY_VERTICAL, PathNodeAction.FLY, goalX, goalY, goalZ);
        }
        if (cy - 1 > 0
                && isAirFlightCell(world, cx, cy - 1, cz)
                && world.getCellType(cx, cy - 2, cz) != BlockCellType.HAZARD) {
            PathSearchContext.offerNode(world, buf, parentKey, cx, cy - 1, cz, currentG + PathSearchContext.COST_GLIDE_VERTICAL, PathNodeAction.GLIDE_DOWN, goalX, goalY, goalZ);
        }

        for (int dir = 0; dir < 4; dir++) {
            int nx = cx + PathSearchContext.CARDINAL_DX[dir];
            int nz = cz + PathSearchContext.CARDINAL_DZ[dir];
            for (int dy = -1; dy <= 1; dy++) {
                int ny = cy + dy;
                if (ny <= 0 || ny > maxFlightY) {
                    continue;
                }
                if ((dy > 0 || !parentWasAir) && !originThreeTall) {
                    continue;
                }
                if (dy < 0 && !isAirFlightCell(world, nx, cy + 1, nz)) {
                    continue;
                }
                boolean allowLowHeadroom = dy < 0 || (dy == 0 && (parentWasAir || GroundTransitions.canStandAt(world, nx, ny, nz)));
                if (isAirFlightCell(world, nx, ny, nz)
                        && isAirFlightCell(world, nx, ny + 1, nz)
                        && (allowLowHeadroom || isAirFlightCell(world, nx, ny + 2, nz))
                        && world.getCellType(nx, ny - 1, nz) != BlockCellType.HAZARD) {
                    byte action = dy < 0 ? PathNodeAction.GLIDE_DOWN : PathNodeAction.FLY;
                    float baseCost = dy < 0 ? PathSearchContext.COST_GLIDE_DOWN
                            : (dy > 0 ? PathSearchContext.COST_FLY_ASCEND : PathSearchContext.COST_FLY_LEVEL);
                    float stepCost = dy < 0 ? baseCost : (takeoffCost + baseCost);
                    PathSearchContext.offerNode(world, buf, parentKey, nx, ny, nz, currentG + stepCost, action, goalX, goalY, goalZ);
                }
            }
        }

        for (int dir = 0; dir < 4; dir++) {
            int dx = PathSearchContext.DIAG_DX[dir];
            int dz = PathSearchContext.DIAG_DZ[dir];
            int nx = cx + dx;
            int nz = cz + dz;
            if (!isAirFlightCell(world, cx + dx, cy, cz)
                    || !isAirFlightCell(world, cx + dx, cy + 1, cz)
                    || !isAirFlightCell(world, cx, cy, cz + dz)
                    || !isAirFlightCell(world, cx, cy + 1, cz + dz)) {
                continue;
            }
            for (int dy = -1; dy <= 1; dy++) {
                int ny = cy + dy;
                if (ny <= 0 || ny > maxFlightY) {
                    continue;
                }
                if ((dy > 0 || !parentWasAir) && !originThreeTall) {
                    continue;
                }
                if (dy > 0 && (!isAirFlightCell(world, cx + dx, cy + 2, cz)
                        || !isAirFlightCell(world, cx, cy + 2, cz + dz))) {
                    continue;
                }
                if (dy < 0 && !isAirFlightCell(world, nx, cy + 1, nz)) {
                    continue;
                }
                boolean allowLowHeadroom = dy < 0 || (dy == 0 && (parentWasAir || GroundTransitions.canStandAt(world, nx, ny, nz)));
                if (isAirFlightCell(world, nx, ny, nz)
                        && isAirFlightCell(world, nx, ny + 1, nz)
                        && (allowLowHeadroom || isAirFlightCell(world, nx, ny + 2, nz))
                        && world.getCellType(nx, ny - 1, nz) != BlockCellType.HAZARD) {
                    byte action = dy < 0 ? PathNodeAction.GLIDE_DOWN : PathNodeAction.FLY;
                    float baseCost = dy < 0 ? PathSearchContext.COST_GLIDE_DIAG_DOWN
                            : (dy > 0 ? PathSearchContext.COST_FLY_DIAG_ASCEND : PathSearchContext.COST_FLY_DIAGONAL);
                    float stepCost = dy < 0 ? baseCost : (takeoffCost + baseCost);
                    PathSearchContext.offerNode(world, buf, parentKey, nx, ny, nz, currentG + stepCost, action, goalX, goalY, goalZ);
                }
            }
        }
    }
}
