package com.x4yi.automata.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;

class PathStitcherTest {

    private static final class SimpleWorld implements INavigationWorldView {
        private final Long2ByteOpenHashMap cells = new Long2ByteOpenHashMap();

        SimpleWorld() {
            cells.defaultReturnValue(BlockCellType.AIR);
        }

        void fillFloor(int minX, int maxX, int y, int minZ, int maxZ) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    cells.put(PackedPos.pack(x, y, z), BlockCellType.SOLID);
                }
            }
        }

        void set(int x, int y, int z, byte type) {
            cells.put(PackedPos.pack(x, y, z), type);
        }

        @Override
        public byte getCellType(int x, int y, int z) {
            return cells.get(PackedPos.pack(x, y, z));
        }
    }

    @Test
    void stitchesLocalDetourAroundNewlyPlacedObstaclePreservingLongSuffix() {
        SimpleWorld world = new SimpleWorld();
        world.fillFloor(0, 24, 63, -4, 4);

        long[] steps = new long[21];
        byte[] actions = new byte[21];
        for (int i = 0; i <= 20; i++) {
            steps[i] = PackedPos.pack(i, 64, 0);
            actions[i] = PathNodeAction.WALK;
        }
        PathResult original = new PathResult(steps, actions, true, 20, 1000L, PathResult.Status.FOUND);

        world.set(3, 64, 0, BlockCellType.SOLID);
        world.set(3, 65, 0, BlockCellType.SOLID);

        PathResult stitched = PathStitcher.tryLocalStitch(world, 1, 64, 0, original, 1, 6);
        assertNotNull(stitched);
        assertTrue(stitched.isComplete());
        assertEquals(PackedPos.pack(1, 64, 0), stitched.getStep(0));
        assertEquals(PackedPos.pack(20, 64, 0), stitched.getStep(stitched.length() - 1));
        for (int i = 0; i < stitched.length(); i++) {
            assertTrue(stitched.getStep(i) != PackedPos.pack(3, 64, 0));
            if (i > 0) {
                assertTrue(stitched.getStep(i) != stitched.getStep(i - 1));
            }
        }
    }

    @Test
    void returnsNullWhenObstacleSealsCorridorCompletelyOrTooFewStepsRemain() {
        SimpleWorld world = new SimpleWorld();
        world.fillFloor(0, 12, 63, 0, 0);
        long[] steps = new long[11];
        byte[] actions = new byte[11];
        for (int i = 0; i <= 10; i++) {
            steps[i] = PackedPos.pack(i, 64, 0);
            actions[i] = PathNodeAction.WALK;
        }
        PathResult original = new PathResult(steps, actions, true, 10, 1000L, PathResult.Status.FOUND);

        world.set(3, 64, 0, BlockCellType.SOLID);
        world.set(3, 65, 0, BlockCellType.SOLID);
        assertNull(PathStitcher.tryLocalStitch(world, 1, 64, 0, original, 1, 6));
        assertNull(PathStitcher.tryLocalStitch(world, 8, 64, 0, original, 8, 6));
    }
}
