package com.x4yi.automata.navigation;

import java.util.Arrays;

final class PathSmoother {

    private PathSmoother() {}

    static PathResult smoothWalkSegments(
            INavigationWorldView world,
            long[] steps,
            byte[] actions,
            int count,
            boolean complete,
            PathResult.Status status,
            int expanded,
            long elapsedNanos,
            PathSearchContext.ScratchBuffers buf) {
        if (count <= 2) {
            return new PathResult(steps, actions, complete, expanded, elapsedNanos, status);
        }
        long[] outSteps = new long[count];
        byte[] outActions = new byte[count];
        int out = 0;
        outSteps[out] = steps[0];
        outActions[out] = actions[0];
        out++;

        int anchor = 0;
        while (anchor < count - 1) {
            byte nextAction = actions[anchor + 1];
            if (nextAction == PathNodeAction.WALK) {
                int anchorY = PackedPos.unpackY(steps[anchor]);
                int farthest = anchor + 1;
                int maxProbe = Math.min(count, anchor + 25);
                for (int probe = anchor + 2; probe < maxProbe; probe++) {
                    if (actions[probe] != PathNodeAction.WALK || PackedPos.unpackY(steps[probe]) != anchorY) {
                        break;
                    }
                    if (hasWalkLineOfSight(world, steps[anchor], steps[probe], buf)) {
                        farthest = probe;
                    }
                }
                anchor = farthest;
                outSteps[out] = steps[anchor];
                outActions[out] = PathNodeAction.WALK;
                out++;
                continue;
            }
            if (actions[anchor] == PathNodeAction.FLY && nextAction == PathNodeAction.FLY) {
                int farthest = anchor + 1;
                int maxProbe = Math.min(count, anchor + 12);
                for (int probe = anchor + 2; probe < maxProbe; probe++) {
                    if (actions[probe] != PathNodeAction.FLY) {
                        break;
                    }
                    if (hasFlightLineOfSight(world, steps[anchor], steps[probe], buf)) {
                        farthest = probe;
                    }
                }
                anchor = farthest;
                outSteps[out] = steps[anchor];
                outActions[out] = PathNodeAction.FLY;
                out++;
                continue;
            }
            anchor++;
            outSteps[out] = steps[anchor];
            outActions[out] = actions[anchor];
            out++;
        }
        return new PathResult(
                Arrays.copyOf(outSteps, out),
                Arrays.copyOf(outActions, out),
                complete,
                expanded,
                elapsedNanos,
                status);
    }

    private static boolean hasFlightLineOfSight(
            INavigationWorldView world,
            long fromKey,
            long toKey,
            PathSearchContext.ScratchBuffers buf) {
        double x0 = PackedPos.unpackX(fromKey) + 0.5D;
        double y0 = PackedPos.unpackY(fromKey) + 0.5D;
        double z0 = PackedPos.unpackZ(fromKey) + 0.5D;
        double x1 = PackedPos.unpackX(toKey) + 0.5D;
        double y1 = PackedPos.unpackY(toKey) + 0.5D;
        double z1 = PackedPos.unpackZ(toKey) + 0.5D;
        double dx = x1 - x0;
        double dy = y1 - y0;
        double dz = z1 - z0;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 0.001D) {
            return true;
        }
        double horizLen = Math.sqrt(dx * dx + dz * dz);
        double perpX = horizLen > 1.0E-4D ? (-dz / horizLen) * 0.38D : 0.0D;
        double perpZ = horizLen > 1.0E-4D ? (dx / horizLen) * 0.38D : 0.0D;
        int samples = Math.max(2, (int) Math.ceil(dist / 0.30D));
        for (int i = 1; i <= samples; i++) {
            double t = (double) i / samples;
            double cx = x0 + dx * t;
            double cy = y0 + dy * t;
            double cz = z0 + dz * t;
            int sy = (int) Math.floor(cy);
            if (!isFlightColumnClear(world, (int) Math.floor(cx), sy, (int) Math.floor(cz), buf)) {
                return false;
            }
            if (horizLen > 1.0E-4D) {
                if (!isFlightColumnClear(world, (int) Math.floor(cx + perpX), sy, (int) Math.floor(cz + perpZ), buf)
                        || !isFlightColumnClear(world, (int) Math.floor(cx - perpX), sy, (int) Math.floor(cz - perpZ), buf)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isFlightColumnClear(
            INavigationWorldView world,
            int sx,
            int sy,
            int sz,
            PathSearchContext.ScratchBuffers buf) {
        if (!FlightTransitions.isAirFlightCell(world, sx, sy, sz)
                || !FlightTransitions.isAirFlightCell(world, sx, sy + 1, sz)
                || !FlightTransitions.isAirFlightCell(world, sx, sy + 2, sz)
                || world.getCellType(sx, sy - 1, sz) == BlockCellType.HAZARD) {
            return false;
        }
        return buf.activePenalties == null || buf.activePenalties.get(PackedPos.pack(sx, sy, sz)) <= 0.0F;
    }

    private static boolean hasWalkLineOfSight(
            INavigationWorldView world,
            long fromKey,
            long toKey,
            PathSearchContext.ScratchBuffers buf) {
        int y = PackedPos.unpackY(fromKey);
        int x0i = PackedPos.unpackX(fromKey);
        int z0i = PackedPos.unpackZ(fromKey);
        int x1i = PackedPos.unpackX(toKey);
        int z1i = PackedPos.unpackZ(toKey);
        boolean allowWater = world.isWater(x0i, y, z0i) || world.isWater(x1i, y, z1i);
        boolean startLow = world.isLowSolid(x0i, y - 1, z0i);
        if (startLow != world.isLowSolid(x1i, y - 1, z1i)) {
            return false;
        }
        double x0 = x0i + 0.5D;
        double z0 = z0i + 0.5D;
        double x1 = x1i + 0.5D;
        double z1 = z1i + 0.5D;
        double dx = x1 - x0;
        double dz = z1 - z0;
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist < 0.001D) {
            return true;
        }
        double perpX = -dz / dist * 0.38D;
        double perpZ = dx / dist * 0.38D;
        int samples = Math.max(2, (int) Math.ceil(dist / 0.3D));
        for (int i = 1; i <= samples; i++) {
            double t = (double) i / samples;
            double px = x0 + dx * t;
            double pz = z0 + dz * t;
            int sx = (int) Math.floor(px);
            int sz = (int) Math.floor(pz);
            int sxPlus = (int) Math.floor(px + perpX);
            int szPlus = (int) Math.floor(pz + perpZ);
            int sxMinus = (int) Math.floor(px - perpX);
            int szMinus = (int) Math.floor(pz - perpZ);
            if (world.isLowSolid(sx, y - 1, sz) != startLow
                    || !isWalkSampleClear(world, sx, y, sz, allowWater, buf)
                    || !isWalkSampleClear(world, sxPlus, y, szPlus, allowWater, buf)
                    || !isWalkSampleClear(world, sxMinus, y, szMinus, allowWater, buf)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isWalkSampleClear(
            INavigationWorldView world,
            int x,
            int y,
            int z,
            boolean allowWater,
            PathSearchContext.ScratchBuffers buf) {
        if (!GroundTransitions.canStandAt(world, x, y, z)) {
            return false;
        }
        if (world.isClosedDoor(x, y, z) || world.isClosedDoor(x, y + 1, z)) {
            return false;
        }
        if (!allowWater && (world.isWater(x, y, z) || world.isWater(x, y - 1, z))) {
            return false;
        }
        return buf.activePenalties == null || buf.activePenalties.get(PackedPos.pack(x, y, z)) <= 0.0F;
    }
}
