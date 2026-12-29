package com.x4yi.automata.ai.jobs;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.util.math.BlockPos;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LumberjackJobTest {

    @Test
    void detectsTwoByTwoTrunkAndRejectsThinOrSingleLayerTrunks() {
        Set<BlockPos> twoByTwo = new HashSet<>(Arrays.asList(
                new BlockPos(0, 64, 0), new BlockPos(1, 64, 0),
                new BlockPos(0, 64, 1), new BlockPos(1, 64, 1),
                new BlockPos(0, 65, 0), new BlockPos(1, 65, 0),
                new BlockPos(0, 65, 1), new BlockPos(1, 65, 1)));
        assertTrue(NaturalTreeClassifier.detectTwoByTwoTrunk(twoByTwo, new BlockPos(0, 64, 0), 64));

        Set<BlockPos> singleColumn = new HashSet<>(Arrays.asList(
                new BlockPos(0, 64, 0), new BlockPos(0, 65, 0), new BlockPos(0, 66, 0)));
        assertFalse(NaturalTreeClassifier.detectTwoByTwoTrunk(singleColumn, new BlockPos(0, 64, 0), 64));

        Set<BlockPos> flatFour = new HashSet<>(Arrays.asList(
                new BlockPos(0, 64, 0), new BlockPos(1, 64, 0),
                new BlockPos(0, 64, 1), new BlockPos(1, 64, 1)));
        assertFalse(NaturalTreeClassifier.detectTwoByTwoTrunk(flatFour, new BlockPos(0, 64, 0), 64));
    }

    @Test
    void treePlanOrdersBottomToTopWithClimbCornerFirstAndIsolatesCluster() {
        BlockPos anchor = new BlockPos(10, 64, 10);
        List<BlockPos> logs = Arrays.asList(
                new BlockPos(11, 65, 11),
                new BlockPos(11, 64, 10),
                new BlockPos(10, 65, 10),
                new BlockPos(10, 64, 10));
        TreePlan plan = new TreePlan(logs, new HashSet<>(logs), anchor, 64, 65, true);

        assertEquals(new BlockPos(10, 64, 10), plan.pollNext());
        assertEquals(new BlockPos(11, 64, 10), plan.pollNext());
        assertEquals(new BlockPos(10, 65, 10), plan.pollNext());
        assertEquals(new BlockPos(11, 65, 11), plan.pollNext());
        assertTrue(plan.isEmpty());

        BlockPos foreignLog = new BlockPos(20, 64, 20);
        assertFalse(plan.contains(foreignLog));
        plan.pushFront(foreignLog);
        assertTrue(plan.isEmpty());
    }
}
