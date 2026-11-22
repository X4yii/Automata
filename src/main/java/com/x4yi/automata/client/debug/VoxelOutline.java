package com.x4yi.automata.client.debug;

import java.util.Arrays;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

import com.x4yi.automata.navigation.PackedPos;

public final class VoxelOutline {

    @FunctionalInterface
    public interface EdgeConsumer {
        void accept(double x1, double y1, double z1, double x2, double y2, double z2);
    }

    public static final class EdgeBuffer {
        private static final int COORDS_PER_EDGE = 6;
        private double[] coords = new double[256 * COORDS_PER_EDGE];
        private int edgeCount;

        public void clear() {
            edgeCount = 0;
        }

        public int size() {
            return edgeCount;
        }

        public void add(double x1, double y1, double z1, double x2, double y2, double z2) {
            int offset = edgeCount * COORDS_PER_EDGE;
            if (offset + COORDS_PER_EDGE > coords.length) {
                coords = Arrays.copyOf(coords, coords.length << 1);
            }
            coords[offset] = x1;
            coords[offset + 1] = y1;
            coords[offset + 2] = z1;
            coords[offset + 3] = x2;
            coords[offset + 4] = y2;
            coords[offset + 5] = z2;
            edgeCount++;
        }

        public void forEach(EdgeConsumer consumer) {
            for (int i = 0; i < edgeCount; i++) {
                int o = i * COORDS_PER_EDGE;
                consumer.accept(coords[o], coords[o + 1], coords[o + 2], coords[o + 3], coords[o + 4], coords[o + 5]);
            }
        }
    }

    private static final int AXIS_X = 0;
    private static final int AXIS_Y = 1;
    private static final int AXIS_Z = 2;
    private static final int REL_XZ_BIAS = 1 << 18;
    private static final long REL_XZ_MASK = (1L << 19) - 1L;
    private static final int REL_Y_BIAS = 1 << 11;
    private static final long REL_Y_MASK = (1L << 12) - 1L;

    private VoxelOutline() {}

    public static void collectExteriorEdges(LongSet cells, EdgeConsumer out) {
        if (cells == null || cells.isEmpty()) {
            return;
        }
        LongOpenHashSet seenEdges = new LongOpenHashSet(cells.size() * 6);
        collectExteriorEdges(cells, seenEdges, out);
    }

    public static void collectExteriorEdges(LongSet cells, LongOpenHashSet seenEdgesScratch, EdgeConsumer out) {
        if (cells == null || cells.isEmpty()) {
            return;
        }
        seenEdgesScratch.clear();
        LongIterator firstIt = cells.iterator();
        long firstPacked = firstIt.nextLong();
        int originX = PackedPos.unpackX(firstPacked);
        int originY = PackedPos.unpackY(firstPacked);
        int originZ = PackedPos.unpackZ(firstPacked);

        LongIterator it = cells.iterator();
        while (it.hasNext()) {
            long packed = it.nextLong();
            int x = PackedPos.unpackX(packed);
            int y = PackedPos.unpackY(packed);
            int z = PackedPos.unpackZ(packed);

            for (int dy = 0; dy <= 1; dy++) {
                for (int dz = 0; dz <= 1; dz++) {
                    int ey = y + dy;
                    int ez = z + dz;
                    long key = packRelativeEdgeKey(AXIS_X, x - originX, ey - originY, ez - originZ);
                    if (seenEdgesScratch.add(key) && isExteriorXEdge(cells, x, ey, ez)) {
                        out.accept(x, ey, ez, x + 1, ey, ez);
                    }
                }
            }

            for (int dx = 0; dx <= 1; dx++) {
                for (int dz = 0; dz <= 1; dz++) {
                    int ex = x + dx;
                    int ez = z + dz;
                    long key = packRelativeEdgeKey(AXIS_Y, ex - originX, y - originY, ez - originZ);
                    if (seenEdgesScratch.add(key) && isExteriorYEdge(cells, ex, y, ez)) {
                        out.accept(ex, y, ez, ex, y + 1, ez);
                    }
                }
            }

            for (int dx = 0; dx <= 1; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    int ex = x + dx;
                    int ey = y + dy;
                    long key = packRelativeEdgeKey(AXIS_Z, ex - originX, ey - originY, z - originZ);
                    if (seenEdgesScratch.add(key) && isExteriorZEdge(cells, ex, ey, z)) {
                        out.accept(ex, ey, z, ex, ey, z + 1);
                    }
                }
            }
        }
    }

    private static boolean isExteriorXEdge(LongSet cells, int x, int ey, int ez) {
        boolean c00 = cells.contains(PackedPos.pack(x, ey - 1, ez - 1));
        boolean c10 = cells.contains(PackedPos.pack(x, ey, ez - 1));
        boolean c01 = cells.contains(PackedPos.pack(x, ey - 1, ez));
        boolean c11 = cells.contains(PackedPos.pack(x, ey, ez));
        return shouldEmitEdge(c00, c10, c01, c11);
    }

    private static boolean isExteriorYEdge(LongSet cells, int ex, int y, int ez) {
        boolean c00 = cells.contains(PackedPos.pack(ex - 1, y, ez - 1));
        boolean c10 = cells.contains(PackedPos.pack(ex, y, ez - 1));
        boolean c01 = cells.contains(PackedPos.pack(ex - 1, y, ez));
        boolean c11 = cells.contains(PackedPos.pack(ex, y, ez));
        return shouldEmitEdge(c00, c10, c01, c11);
    }

    private static boolean isExteriorZEdge(LongSet cells, int ex, int ey, int z) {
        boolean c00 = cells.contains(PackedPos.pack(ex - 1, ey - 1, z));
        boolean c10 = cells.contains(PackedPos.pack(ex, ey - 1, z));
        boolean c01 = cells.contains(PackedPos.pack(ex - 1, ey, z));
        boolean c11 = cells.contains(PackedPos.pack(ex, ey, z));
        return shouldEmitEdge(c00, c10, c01, c11);
    }

    private static boolean shouldEmitEdge(boolean c00, boolean c10, boolean c01, boolean c11) {
        int count = (c00 ? 1 : 0) + (c10 ? 1 : 0) + (c01 ? 1 : 0) + (c11 ? 1 : 0);
        return count == 1 || count == 3 || (count == 2 && c00 == c11);
    }

    private static long packRelativeEdgeKey(int axis, int rx, int ry, int rz) {
        return (((long) axis) << 50)
                | ((((long) (rx + REL_XZ_BIAS)) & REL_XZ_MASK) << 31)
                | ((((long) (ry + REL_Y_BIAS)) & REL_Y_MASK) << 19)
                | (((long) (rz + REL_XZ_BIAS)) & REL_XZ_MASK);
    }
}
