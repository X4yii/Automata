package com.x4yi.automata.navigation;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

final class CacheSnapshotViews {

    private CacheSnapshotViews() {}

    static final class FlatCorridorSnapshotView implements INavigationWorldView {
        private final byte[][] sections;
        private final int minCx;
        private final int minCz;
        private final int minSy;
        private final int spanX;
        private final int spanZ;
        private final int spanSy;
        private final int worldHeight;
        private long lastSectionKey = Long.MIN_VALUE;
        private byte[] lastSectionCells;

        FlatCorridorSnapshotView(
                byte[][] sections, int minCx, int minCz, int minSy,
                int spanX, int spanZ, int spanSy, int worldHeight) {
            this.sections = sections;
            this.minCx = minCx;
            this.minCz = minCz;
            this.minSy = minSy;
            this.spanX = spanX;
            this.spanZ = spanZ;
            this.spanSy = spanSy;
            this.worldHeight = worldHeight;
        }

        @Override
        public byte getCellType(int x, int y, int z) {
            if (y < 0 || y >= worldHeight) {
                return BlockCellType.UNLOADED;
            }
            int cx = x >> 4;
            int sy = y >> 4;
            int cz = z >> 4;
            long key = PackedPos.packSection(cx, sy, cz);
            byte[] cells;
            if (key == lastSectionKey) {
                cells = lastSectionCells;
            } else {
                int rx = cx - minCx;
                int rz = cz - minCz;
                int rsy = sy - minSy;
                if (rx < 0 || rx >= spanX || rz < 0 || rz >= spanZ || rsy < 0 || rsy >= spanSy) {
                    return BlockCellType.UNLOADED;
                }
                cells = sections[((rx * spanZ) + rz) * spanSy + rsy];
                lastSectionKey = key;
                lastSectionCells = cells;
            }
            return cells == null ? BlockCellType.UNLOADED : cells[WorldSectionClassifier.index(x & 15, y & 15, z & 15)];
        }
    }

    static final class SnapshotView implements INavigationWorldView {
        private final Long2ObjectOpenHashMap<byte[]> sections;
        private final int worldHeight;
        private long lastSectionKey = Long.MIN_VALUE;
        private byte[] lastSectionCells;

        SnapshotView(@Nullable Long2ObjectOpenHashMap<byte[]> sections, int worldHeight) {
            this.sections = sections;
            this.worldHeight = worldHeight;
        }

        @Override
        public byte getCellType(int x, int y, int z) {
            if (y < 0 || y >= worldHeight || sections == null) {
                return BlockCellType.UNLOADED;
            }
            long key = PackedPos.packSection(x >> 4, y >> 4, z >> 4);
            byte[] cells;
            if (key == lastSectionKey) {
                cells = lastSectionCells;
            } else {
                cells = sections.get(key);
                lastSectionKey = key;
                lastSectionCells = cells;
            }
            return cells == null ? BlockCellType.UNLOADED : cells[WorldSectionClassifier.index(x & 15, y & 15, z & 15)];
        }
    }
}
