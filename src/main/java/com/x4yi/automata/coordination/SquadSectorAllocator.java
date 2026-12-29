package com.x4yi.automata.coordination;

import net.minecraft.util.ResourceLocation;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;

public final class SquadSectorAllocator {

    private SquadSectorAllocator() {}

    public record SectorBounds(int minX, int maxX, int minZ, int maxZ, int workerIndex, int workerCount) {

        public boolean isFullZone(int fullMinX, int fullMaxX, int fullMinZ, int fullMaxZ) {
            return minX <= fullMinX && maxX >= fullMaxX && minZ <= fullMinZ && maxZ >= fullMaxZ;
        }

        public boolean contains(int x, int z) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }

        public double distanceSqToSector(double x, double z) {
            double clampedX = Math.max(minX, Math.min(maxX + 1.0D, x));
            double clampedZ = Math.max(minZ, Math.min(maxZ + 1.0D, z));
            double dx = x - clampedX;
            double dz = z - clampedZ;
            return dx * dx + dz * dz;
        }
    }

    public static SectorBounds allocateForContext(
            AutomatonAIContext ctx,
            ResourceLocation jobId,
            int fullMinX,
            int fullMaxX,
            int fullMinZ,
            int fullMaxZ) {
        int loX = Math.min(fullMinX, fullMaxX);
        int hiX = Math.max(fullMinX, fullMaxX);
        int loZ = Math.min(fullMinZ, fullMaxZ);
        int hiZ = Math.max(fullMinZ, fullMaxZ);
        EntityAutomaton bot = ctx.getAutomaton();
        if (!ctx.getTaskConfig().isSquadCooperation() || jobId == null) {
            return new SectorBounds(loX, hiX, loZ, hiZ, 0, 1);
        }
        return ctx.getBlackboard().resolveSector(
                jobId,
                loX,
                hiX,
                loZ,
                hiZ,
                bot.getEntityId(),
                bot.posX,
                bot.posZ,
                ctx.getWorldTime(),
                AutomataConfig.squadSectorLeaseTicks,
                AutomataConfig.squadSectorMinSpan);
    }

    static int computeEffectiveSectorCount(long spanX, long spanZ, int workerCount, int minSpan) {
        if (workerCount <= 1) {
            return 1;
        }
        long safeMinSpan = Math.max(1L, minSpan);
        long maxCols = Math.max(1L, spanX / safeMinSpan);
        long maxRows = Math.max(1L, spanZ / safeMinSpan);
        long cappedCols = Math.min(maxCols, workerCount);
        long cappedRows = Math.min(maxRows, workerCount);
        long maxSectors = Math.min((long) workerCount, cappedCols * cappedRows);
        return (int) Math.max(1L, maxSectors);
    }

    public static SectorBounds allocate(
            int fullMinX,
            int fullMaxX,
            int fullMinZ,
            int fullMaxZ,
            int workerIndex,
            int workerCount,
            int minSpan) {
        int loX = Math.min(fullMinX, fullMaxX);
        int hiX = Math.max(fullMinX, fullMaxX);
        int loZ = Math.min(fullMinZ, fullMaxZ);
        int hiZ = Math.max(fullMinZ, fullMaxZ);
        long spanX = (long) hiX - (long) loX + 1L;
        long spanZ = (long) hiZ - (long) loZ + 1L;
        long safeMinSpan = Math.max(1L, minSpan);
        int effectiveCount = computeEffectiveSectorCount(spanX, spanZ, workerCount, minSpan);
        if (effectiveCount <= 1) {
            return new SectorBounds(loX, hiX, loZ, hiZ, 0, 1);
        }

        long cappedCols = Math.min(Math.max(1L, spanX / safeMinSpan), workerCount);
        long cappedRows = Math.min(Math.max(1L, spanZ / safeMinSpan), workerCount);
        int slot = Math.floorMod(workerIndex, effectiveCount);

        double idealRows = Math.sqrt((double) effectiveCount * (double) spanZ / Math.max(1.0D, (double) spanX));
        int rows = Math.max(1, Math.min((int) cappedRows, (int) Math.round(idealRows)));
        while (((effectiveCount + rows - 1) / rows) > cappedCols && rows < cappedRows) {
            rows++;
        }

        int basePerRow = effectiveCount / rows;
        int extraRows = effectiveCount % rows;
        int rowIndex = 0;
        int colIndex = slot;
        int rowCols = basePerRow;
        for (int r = 0; r < rows; r++) {
            int colsInRow = basePerRow + (r < extraRows ? 1 : 0);
            if (colIndex < colsInRow) {
                rowIndex = r;
                rowCols = colsInRow;
                break;
            }
            colIndex -= colsInRow;
        }

        long rawMinZ = loZ + ((long) rowIndex * spanZ) / rows;
        long rawMaxZ = loZ + ((long) (rowIndex + 1) * spanZ) / rows - 1L;
        long rawMinX = loX + ((long) colIndex * spanX) / rowCols;
        long rawMaxX = loX + ((long) (colIndex + 1) * spanX) / rowCols - 1L;

        int secMinX = (int) Math.max(loX, Math.min(hiX, rawMinX));
        int secMaxX = (int) Math.max(secMinX, Math.min(hiX, rawMaxX));
        int secMinZ = (int) Math.max(loZ, Math.min(hiZ, rawMinZ));
        int secMaxZ = (int) Math.max(secMinZ, Math.min(hiZ, rawMaxZ));
        return new SectorBounds(secMinX, secMaxX, secMinZ, secMaxZ, slot, effectiveCount);
    }
}
