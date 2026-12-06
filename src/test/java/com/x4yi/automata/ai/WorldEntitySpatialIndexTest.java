package com.x4yi.automata.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;

import org.junit.jupiter.api.Test;

import com.x4yi.automata.navigation.AutomatonPathfinder;
import com.x4yi.automata.navigation.BlockCellType;
import com.x4yi.automata.navigation.INavigationWorldView;
import com.x4yi.automata.navigation.PathResult;
import com.x4yi.automata.navigation.PathfindingSettings;

class WorldEntitySpatialIndexTest {

    @Test
    void dimensionIndexRebuildsCleanlyAndPacksChunkCoordsWithoutCollision() {
        long c1 = WorldEntitySpatialIndex.packChunk(-1, -1);
        long c2 = WorldEntitySpatialIndex.packChunk(-1, 0);
        long c3 = WorldEntitySpatialIndex.packChunk(0, -1);
        assertTrue(c1 != c2 && c1 != c3 && c2 != c3);

        WorldEntitySpatialIndex.DimensionIndex index = new WorldEntitySpatialIndex.DimensionIndex();
        index.rebuild(Collections.emptyList(), 100L);
        assertEquals(100L, index.lastBuiltTick);
        assertEquals(0, index.totalLiving);
        assertEquals(0, index.totalHazards);
    }

    @Test
    void pathfinderHonorsHardDurationCapAndReturnsPartialOrEmptyQuickly() {
        INavigationWorldView openWorld = (x, y, z) -> y < 64 ? BlockCellType.SOLID : BlockCellType.AIR;
        PathfindingSettings tightCap = new PathfindingSettings(
                false, true, false, 32768, 4, 0, 1_000_000L);
        long t0 = System.nanoTime();
        PathResult result = AutomatonPathfinder.findPath(
                openWorld,
                0, 64, 0,
                500, 64, 500,
                tightCap,
                null,
                null);
        long elapsed = System.nanoTime() - t0;
        assertTrue(elapsed < 100_000_000L);
        assertTrue(result.getExpandedNodes() < 32768);
    }
}
