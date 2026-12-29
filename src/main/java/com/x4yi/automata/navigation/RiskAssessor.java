package com.x4yi.automata.navigation;

import com.x4yi.automata.config.AutomataConfig;

public final class RiskAssessor {

    public record RiskContext(
            int scaffoldBlocks,
            int nearbyHostiles,
            boolean jobCritical,
            int failedParkourAttempts) {

        public static final RiskContext DEFAULT = new RiskContext(0, 0, false, 0);
    }

    private RiskAssessor() {}

    public static double evaluateParkourPathRisk(
            INavigationWorldView world,
            PathResult parkourPath,
            RiskContext context) {
        if (parkourPath == null || parkourPath.isEmpty()) {
            return Double.POSITIVE_INFINITY;
        }
        RiskContext ctx = context != null ? context : RiskContext.DEFAULT;
        double maxJumpRisk = 0.0D;
        int jumpCount = 0;
        for (int i = 1; i < parkourPath.length(); i++) {
            if (parkourPath.getAction(i) != PathNodeAction.SPRINT_JUMP) {
                continue;
            }
            jumpCount++;
            long from = parkourPath.getStep(i - 1);
            long to = parkourPath.getStep(i);
            double jumpRisk = evaluateSingleJumpRisk(world, from, to, ctx);
            if (jumpRisk > maxJumpRisk) {
                maxJumpRisk = jumpRisk;
            }
        }
        if (jumpCount == 0) {
            return 0.0D;
        }
        double multiJumpBonus = Math.min(0.25D, (jumpCount - 1) * 0.04D);
        return maxJumpRisk + multiJumpBonus;
    }

    public static double evaluateSingleJumpRisk(
            INavigationWorldView world,
            long fromKey,
            long toKey,
            RiskContext ctx) {
        int fx = PackedPos.unpackX(fromKey);
        int fy = PackedPos.unpackY(fromKey);
        int fz = PackedPos.unpackZ(fromKey);
        int tx = PackedPos.unpackX(toKey);
        int ty = PackedPos.unpackY(toKey);
        int tz = PackedPos.unpackZ(toKey);

        int maxDrop = 0;
        boolean hasHazardBelow = false;
        if (world != null) {
            int steps = Math.max(Math.abs(tx - fx), Math.abs(tz - fz));
            int lastGapStep = steps > 1 ? steps - 1 : 1;
            for (int s = 1; s <= lastGapStep; s++) {
                double frac = steps > 0 ? (double) s / (double) steps : 1.0D;
                int mx = (int) Math.round(fx + (tx - fx) * frac);
                int mz = (int) Math.round(fz + (tz - fz) * frac);
                int drop = measureDropBelow(world, mx, fy, mz, 12);
                if (drop > maxDrop) {
                    maxDrop = drop;
                }
                if (hasHazardUnder(world, mx, fy, mz, Math.min(12, drop + 2))) {
                    hasHazardBelow = true;
                }
            }
        }

        double fallComponent = Math.min(1.0D, Math.max(0, maxDrop - 2) / 8.0D) * AutomataConfig.riskWeightFallHeight;
        double hazardComponent = hasHazardBelow ? AutomataConfig.riskWeightHazard : 0.0D;
        double enemyComponent = Math.min(1.0D, ctx.nearbyHostiles() / 3.0D) * AutomataConfig.riskWeightEnemies;
        double invComponent = ctx.scaffoldBlocks() >= AutomataConfig.scaffoldMinReserve
                ? AutomataConfig.riskWeightInventory
                : (ctx.scaffoldBlocks() > 0 ? AutomataConfig.riskWeightInventory * 0.4D : 0.0D);
        double jobComponent = ctx.jobCritical() ? AutomataConfig.riskWeightJobCritical : 0.0D;
        double attemptComponent = Math.min(0.6D, ctx.failedParkourAttempts() * 0.25D);

        return fallComponent + hazardComponent + enemyComponent + invComponent + jobComponent + attemptComponent;
    }

    public static boolean shouldPreferParkourOverConstruction(
            INavigationWorldView world,
            PathResult parkourPath,
            RiskContext context) {
        if (parkourPath == null || parkourPath.isEmpty() || !parkourPath.isComplete()) {
            return false;
        }
        if (!parkourPath.containsParkour()) {
            return true;
        }
        RiskContext ctx = context != null ? context : RiskContext.DEFAULT;
        if (ctx.scaffoldBlocks() <= 0) {
            return true;
        }
        double risk = evaluateParkourPathRisk(world, parkourPath, ctx);
        return risk <= AutomataConfig.parkourRiskThreshold;
    }

    private static int measureDropBelow(INavigationWorldView world, int x, int startY, int z, int maxScan) {
        for (int d = 1; d <= maxScan; d++) {
            int y = startY - d;
            if (y < 0) {
                return maxScan;
            }
            if (world.isSolidSupport(x, y, z) || world.isWater(x, y, z)) {
                return d - 1;
            }
        }
        return maxScan;
    }

    private static boolean hasHazardUnder(INavigationWorldView world, int x, int startY, int z, int depth) {
        for (int d = 0; d <= depth; d++) {
            int y = startY - d;
            if (y < 0) {
                break;
            }
            if (world.isHazard(x, y, z)) {
                return true;
            }
            if (world.isSolidSupport(x, y, z)) {
                break;
            }
        }
        return false;
    }
}
