package com.x4yi.automata.coordination;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;

class SquadSectorAllocatorTest {

    @Test
    void partitionsZonesWithoutGapsOrOverlapsAcrossPrimeAndCompositeSquads() {
        int[][] zones = {
            {0, 19, 0, 19},
            {-12, 23, 5, 16},
            {100, 131, -50, -35}
        };
        int[] counts = {1, 2, 3, 4, 5, 6, 7, 8};

        for (int[] z : zones) {
            int minX = z[0];
            int maxX = z[1];
            int minZ = z[2];
            int maxZ = z[3];
            int spanX = maxX - minX + 1;
            int spanZ = maxZ - minZ + 1;
            for (int n : counts) {
                int[][] hits = new int[spanX][spanZ];
                for (int i = 0; i < n; i++) {
                    SquadSectorAllocator.SectorBounds sec =
                            SquadSectorAllocator.allocate(minX, maxX, minZ, maxZ, i, n, 4);
                    assertTrue(sec.minX() >= minX && sec.maxX() <= maxX);
                    assertTrue(sec.minZ() >= minZ && sec.maxZ() <= maxZ);
                    assertTrue(sec.minX() <= sec.maxX() && sec.minZ() <= sec.maxZ());
                    for (int x = sec.minX(); x <= sec.maxX(); x++) {
                        for (int zz = sec.minZ(); zz <= sec.maxZ(); zz++) {
                            hits[x - minX][zz - minZ]++;
                        }
                    }
                }
                for (int x = 0; x < spanX; x++) {
                    for (int zz = 0; zz < spanZ; zz++) {
                        assertEquals(1, hits[x][zz], "Expected exact single coverage for n=" + n);
                    }
                }
            }
        }
    }

    @Test
    void handlesNarrowTinyReversedAndExtremeCoordinateZonesWithoutOverflow() {
        SquadSectorAllocator.SectorBounds tiny = SquadSectorAllocator.allocate(5, 5, 9, 9, 2, 4, 4);
        assertTrue(tiny.isFullZone(5, 5, 9, 9));
        assertTrue(tiny.contains(5, 9));

        SquadSectorAllocator.SectorBounds narrow = SquadSectorAllocator.allocate(19, 0, 2, 0, 1, 3, 4);
        assertTrue(narrow.minX() >= 0 && narrow.maxX() <= 19);
        assertEquals(0, narrow.minZ());
        assertEquals(2, narrow.maxZ());

        SquadSectorAllocator.SectorBounds huge =
                SquadSectorAllocator.allocate(-1_000_000, 1_000_000, -1_000_000, 1_000_000, 3, 7, 4);
        assertTrue(huge.minX() >= -1_000_000 && huge.maxX() <= 1_000_000);
        assertTrue(huge.minZ() >= -1_000_000 && huge.maxZ() <= 1_000_000);
        assertTrue(huge.minX() <= huge.maxX() && huge.minZ() <= huge.maxZ());
    }

    @Test
    void stickySectorStoreAssignsNearestWithoutFlipFlopOrDistanceAsymmetry() {
        SquadBlackboard board = new SquadBlackboard();
        ResourceLocation job = new ResourceLocation("automata", "excavation");

        SquadSectorAllocator.SectorBounds s1Initial =
                board.resolveSector(job, 0, 199, 0, 199, 10, 10.0D, 10.0D, 100L, 120L, 4);
        SquadSectorAllocator.SectorBounds s2Initial =
                board.resolveSector(job, 0, 199, 0, 199, 20, 190.0D, 190.0D, 100L, 120L, 4);
        assertEquals(2, s2Initial.workerCount());
        SquadSectorAllocator.SectorBounds s1Stable =
                board.resolveSector(job, 0, 199, 0, 199, 10, 10.0D, 10.0D, 101L, 120L, 4);
        assertFalse(s1Stable.workerIndex() == s2Initial.workerIndex());
        assertTrue(s1Stable.contains(10, 10));
        assertTrue(s2Initial.contains(190, 190));

        SquadSectorAllocator.SectorBounds s1MovedNearBorder =
                board.resolveSector(job, 0, 199, 0, 199, 10, 120.0D, 120.0D, 105L, 120L, 4);
        assertEquals(s1Stable.workerIndex(), s1MovedNearBorder.workerIndex());

        board.purgeBot(20);
        SquadSectorAllocator.SectorBounds s1Solo =
                board.resolveSector(job, 0, 199, 0, 199, 10, 120.0D, 120.0D, 106L, 120L, 4);
        assertTrue(s1Solo.isFullZone(0, 199, 0, 199));

        SquadSectorAllocator.SectorBounds b1 = board.resolveSector(job, 0, 7, 0, 3, 10, 1.0D, 1.0D, 200L, 120L, 4);
        SquadSectorAllocator.SectorBounds b2 = board.resolveSector(job, 0, 7, 0, 3, 20, 6.0D, 1.0D, 200L, 120L, 4);
        SquadSectorAllocator.SectorBounds b3First = board.resolveSector(job, 0, 7, 0, 3, 30, 1.5D, 1.5D, 200L, 120L, 4);
        SquadSectorAllocator.SectorBounds b3Second = board.resolveSector(job, 0, 7, 0, 3, 30, 6.5D, 1.5D, 201L, 120L, 4);
        assertEquals(2, b2.workerCount());
        assertEquals(b3First.workerIndex(), b3Second.workerIndex());
    }

    @Test
    void blackboardStoresRespectExpirationAndBotPurge() {
        SquadBlackboard board = new SquadBlackboard();
        BlockPos pos = new BlockPos(10, 64, 20);

        assertTrue(board.tryReserveBlock(1, pos, 9.0D, false, false, 100L, 10L));
        assertTrue(board.isReservedByOther(2, pos, 9.0D, false, 105L));
        assertFalse(board.tryReserveBlock(2, pos, 9.0D, false, false, 105L, 10L));
        assertFalse(board.isReservedByOther(2, pos, 9.0D, false, 110L));

        assertTrue(board.tryClaimBuildSpace(1, pos, 9.0D, 100L, 15L));
        assertTrue(board.isBuilderClaiming(1, 110L));
        assertFalse(board.isBuilderClaiming(1, 115L));

        board.claimBuildSpace(1, pos, 200L, 20L);
        board.tryReserveBlock(1, pos, 9.0D, false, false, 200L, 20L);
        board.purgeBot(1);
        assertFalse(board.isBuilderClaiming(1, 205L));
        assertFalse(board.isReservedByOther(2, pos, 9.0D, false, 205L));
    }
}
