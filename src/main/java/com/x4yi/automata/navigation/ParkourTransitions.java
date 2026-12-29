package com.x4yi.automata.navigation;

import com.x4yi.automata.movement.JumpFeasibility;

final class ParkourTransitions {

    private static final int[][] DIAG_PARKOUR_OFFSETS = {
            {2, 1}, {2, -1}, {-2, 1}, {-2, -1},
            {1, 2}, {1, -2}, {-1, 2}, {-1, -2},
            {2, 2}, {2, -2}, {-2, 2}, {-2, -2},
            {3, 1}, {3, -1}, {-3, 1}, {-3, -1},
            {1, 3}, {1, -3}, {-1, 3}, {-1, -3},
            {3, 2}, {3, -2}, {-3, 2}, {-3, -2},
            {2, 3}, {2, -3}, {-2, 3}, {-2, -3}
    };
    private static final float[] DIAG_PARKOUR_DIST = computeOffsetDistances();

    private ParkourTransitions() {}

    private static float[] computeOffsetDistances() {
        float[] dists = new float[DIAG_PARKOUR_OFFSETS.length];
        for (int i = 0; i < DIAG_PARKOUR_OFFSETS.length; i++) {
            dists[i] = (float) Math.hypot(DIAG_PARKOUR_OFFSETS[i][0], DIAG_PARKOUR_OFFSETS[i][1]);
        }
        return dists;
    }

    static void trySprintJump(
            INavigationWorldView world,
            PathSearchContext.ScratchBuffers buf,
            long parentKey,
            int cx,
            int cy,
            int cz,
            int dx,
            int dz,
            float currentG,
            int goalX,
            int goalY,
            int goalZ,
            boolean onLowSupport) {
        int parentSlot = buf.table.findSlot(parentKey);
        long grandParent = parentSlot >= 0 ? buf.table.getParent(parentSlot) : parentKey;
        boolean straightRunup = grandParent == parentKey
                || (PackedPos.unpackX(grandParent) == cx - dx
                        && PackedPos.unpackZ(grandParent) == cz - dz
                        && PackedPos.unpackY(grandParent) == cy);
        boolean hasRunup = straightRunup
                && GroundTransitions.canStandAt(world, cx - dx, cy, cz - dz)
                && world.isPassable(cx - dx, cy + 2, cz - dz);
        int maxGap = hasRunup ? 4 : 2;
        boolean sawGap = false;
        for (int gap = 1; gap <= maxGap; gap++) {
            int checkX = cx + dx * gap;
            int checkZ = cz + dz * gap;
            if (!world.isPassable(checkX, cy, checkZ)
                    || !world.isPassable(checkX, cy + 1, checkZ)
                    || !world.isPassable(checkX, cy + 2, checkZ)
                    || world.isClosedDoor(checkX, cy, checkZ)
                    || world.isClosedDoor(checkX, cy + 1, checkZ)) {
                return;
            }
            if (world.isHazard(checkX, cy - 1, checkZ)) {
                return;
            }
            if (!world.isSolidSupport(checkX, cy - 1, checkZ)) {
                sawGap = true;
            }
            if (!sawGap) {
                continue;
            }
            int landX = cx + dx * (gap + 1);
            int landZ = cz + dz * (gap + 1);
            double horizJump = gap + 1.0D;
            if (gap <= 3 && JumpFeasibility.isJumpFeasible(horizJump, 0, hasRunup)
                    && GroundTransitions.canStandAt(world, landX, cy, landZ) && world.isPassable(landX, cy + 2, landZ)) {
                float cost = PathSearchContext.COST_SPRINT_JUMP_BASE + gap * 0.9F;
                PathSearchContext.offerNode(world, buf, parentKey, landX, cy, landZ, currentG + cost, PathNodeAction.SPRINT_JUMP, goalX, goalY, goalZ);
            }
            if (gap <= 1
                    && JumpFeasibility.isJumpFeasible(horizJump, 1, hasRunup)
                    && (!onLowSupport || world.isLowSolid(landX, cy, landZ))
                    && world.isPassable(checkX, cy + 3, checkZ)
                    && GroundTransitions.canStandAt(world, landX, cy + 1, landZ)
                    && world.isPassable(landX, cy + 3, landZ)) {
                float cost = PathSearchContext.COST_SPRINT_JUMP_BASE + gap * 1.1F + 0.5F;
                PathSearchContext.offerNode(world, buf, parentKey, landX, cy + 1, landZ, currentG + cost, PathNodeAction.SPRINT_JUMP, goalX, goalY, goalZ);
            }
            if (JumpFeasibility.isJumpFeasible(horizJump, -1, hasRunup)
                    && GroundTransitions.canStandAt(world, landX, cy - 1, landZ) && world.isPassable(landX, cy + 1, landZ)) {
                float cost = PathSearchContext.COST_SPRINT_JUMP_BASE + gap * 0.95F + 0.3F;
                PathSearchContext.offerNode(world, buf, parentKey, landX, cy - 1, landZ, currentG + cost, PathNodeAction.SPRINT_JUMP, goalX, goalY, goalZ);
            }
            if (gap >= 2 && JumpFeasibility.isJumpFeasible(horizJump, -2, hasRunup)
                    && GroundTransitions.canStandAt(world, landX, cy - 2, landZ) && world.isPassable(landX, cy + 1, landZ)) {
                float cost = PathSearchContext.COST_SPRINT_JUMP_BASE + gap * 1.0F + 0.6F;
                PathSearchContext.offerNode(world, buf, parentKey, landX, cy - 2, landZ, currentG + cost, PathNodeAction.SPRINT_JUMP, goalX, goalY, goalZ);
            }
        }
    }

    static void tryDiagonalParkourJumps(
            INavigationWorldView world,
            PathSearchContext.ScratchBuffers buf,
            long parentKey,
            int cx,
            int cy,
            int cz,
            float currentG,
            int goalX,
            int goalY,
            int goalZ,
            boolean onLowSupport) {
        boolean highHeadroom = world.isPassable(cx, cy + 3, cz);
        for (int i = 0; i < DIAG_PARKOUR_OFFSETS.length; i++) {
            int ox = DIAG_PARKOUR_OFFSETS[i][0];
            int oz = DIAG_PARKOUR_OFFSETS[i][1];
            int landX = cx + ox;
            int landZ = cz + oz;
            float dist = DIAG_PARKOUR_DIST[i];

            boolean canLevel = GroundTransitions.canStandAt(world, landX, cy, landZ) && world.isPassable(landX, cy + 2, landZ);
            boolean canUp = dist <= 3.25F
                    && highHeadroom
                    && (!onLowSupport || world.isLowSolid(landX, cy, landZ))
                    && GroundTransitions.canStandAt(world, landX, cy + 1, landZ)
                    && world.isPassable(landX, cy + 3, landZ);
            boolean canDown1 = GroundTransitions.canStandAt(world, landX, cy - 1, landZ) && world.isPassable(landX, cy + 1, landZ);
            boolean canDown2 = GroundTransitions.canStandAt(world, landX, cy - 2, landZ) && world.isPassable(landX, cy + 1, landZ);
            if (!canLevel && !canUp && !canDown1 && !canDown2) {
                continue;
            }

            if ((canLevel || canDown1 || canDown2) && isDiagonalParkourCorridorClear(world, cx, cy, cz, ox, oz, false)) {
                if (canLevel) {
                    float cost = PathSearchContext.COST_SPRINT_JUMP_BASE + dist * 0.85F;
                    PathSearchContext.offerNode(world, buf, parentKey, landX, cy, landZ, currentG + cost, PathNodeAction.SPRINT_JUMP, goalX, goalY, goalZ);
                }
                if (canDown1) {
                    float cost = PathSearchContext.COST_SPRINT_JUMP_BASE + dist * 0.9F + 0.3F;
                    PathSearchContext.offerNode(world, buf, parentKey, landX, cy - 1, landZ, currentG + cost, PathNodeAction.SPRINT_JUMP, goalX, goalY, goalZ);
                }
                if (canDown2) {
                    float cost = PathSearchContext.COST_SPRINT_JUMP_BASE + dist * 0.95F + 0.55F;
                    PathSearchContext.offerNode(world, buf, parentKey, landX, cy - 2, landZ, currentG + cost, PathNodeAction.SPRINT_JUMP, goalX, goalY, goalZ);
                }
            }
            if (canUp && isDiagonalParkourCorridorClear(world, cx, cy, cz, ox, oz, true)) {
                float cost = PathSearchContext.COST_SPRINT_JUMP_BASE + dist * 1.05F + 0.5F;
                PathSearchContext.offerNode(world, buf, parentKey, landX, cy + 1, landZ, currentG + cost, PathNodeAction.SPRINT_JUMP, goalX, goalY, goalZ);
            }
        }
    }

    private static boolean isDiagonalParkourCorridorClear(
            INavigationWorldView world,
            int cx,
            int cy,
            int cz,
            int ox,
            int oz,
            boolean ascending) {
        int signX = Integer.signum(ox);
        int signZ = Integer.signum(oz);
        boolean xCornerFree = GroundTransitions.hasBodyClearance(world, cx + signX, cy, cz) && world.isPassable(cx + signX, cy + 2, cz);
        boolean zCornerFree = GroundTransitions.hasBodyClearance(world, cx, cy, cz + signZ) && world.isPassable(cx, cy + 2, cz + signZ);
        if (!xCornerFree && !zCornerFree) {
            return false;
        }
        int steps = Math.max(Math.abs(ox), Math.abs(oz));
        boolean sawGap = false;
        for (int s = 1; s < steps; s++) {
            float t = (float) s / (float) steps;
            int sx = cx + Math.round(ox * t);
            int sz = cz + Math.round(oz * t);
            if ((!ascending && !world.isPassable(sx, cy, sz))
                    || !world.isPassable(sx, cy + 1, sz)
                    || !world.isPassable(sx, cy + 2, sz)
                    || (ascending && !world.isPassable(sx, cy + 3, sz))
                    || world.isClosedDoor(sx, cy, sz)
                    || world.isClosedDoor(sx, cy + 1, sz)
                    || world.isHazard(sx, cy - 1, sz)) {
                return false;
            }
            if (!world.isSolidSupport(sx, cy - 1, sz)) {
                sawGap = true;
            }
        }
        return sawGap;
    }
}
