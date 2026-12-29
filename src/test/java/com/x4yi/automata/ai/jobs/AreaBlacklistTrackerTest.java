package com.x4yi.automata.ai.jobs;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AreaBlacklistTrackerTest {

    @Test
    void escalatesBackoffOnRepeatedFailuresAndCapsAtMax() {
        AreaBlacklistTracker tracker = new AreaBlacklistTracker(80L, 400L);
        BlockPos pos = new BlockPos(10, 64, -5);

        tracker.blacklist(pos, 100L);
        assertTrue(tracker.isBlacklisted(pos, 179L));
        assertFalse(tracker.isBlacklisted(pos, 180L));

        tracker.blacklist(pos, 180L);
        assertEquals(160L, tracker.getRemainingTicks(pos, 180L));

        tracker.blacklist(pos, 340L);
        assertEquals(400L, tracker.getRemainingTicks(pos, 340L));

        tracker.blacklist(pos, 740L);
        assertEquals(400L, tracker.getRemainingTicks(pos, 740L));
    }

    @Test
    void escalatesRegionFailuresForNeighboringUnreachableCells() {
        AreaBlacklistTracker tracker = new AreaBlacklistTracker(100L, 1600L);
        tracker.blacklist(new BlockPos(0, 64, 0), 10L);
        tracker.blacklist(new BlockPos(1, 64, 0), 10L);
        BlockPos thirdInRegion = new BlockPos(2, 64, 1);
        tracker.blacklist(thirdInRegion, 10L);
        assertEquals(200L, tracker.getRemainingTicks(thirdInRegion, 10L));
    }

    @Test
    void targetScorerPrefersNearbySameLevelOverDistantOrBlockedTarget() {
        double nearSameLevel = TargetScorer.scoreComponents(3.0D, 0.0D, 1.0D, 0);
        double farOrVertical = TargetScorer.scoreComponents(3.0D, 5.0D, 1.0D, 0);
        double behindWall = TargetScorer.scoreComponents(3.0D, 0.0D, 1.0D, 3);
        assertTrue(nearSameLevel < farOrVertical);
        assertTrue(nearSameLevel < behindWall);
    }

    @Test
    void tunnelPlanClampsExtremeLengthsAndVerticalDirection() {
        TunnelPlan vertical = new TunnelPlan(new BlockPos(0, 40, 0), EnumFacing.UP, -50);
        assertEquals(EnumFacing.NORTH, vertical.getDirection());
        assertEquals(4, vertical.getTargetLength());

        TunnelPlan huge = new TunnelPlan(new BlockPos(5, 40, 5), EnumFacing.EAST, 9999);
        assertEquals(EnumFacing.EAST, huge.getDirection());
        assertTrue(huge.getTargetLength() <= 64);
        assertEquals(new BlockPos(4, 40, 5), huge.getStandPos());
        huge.advanceStep();
        assertEquals(new BlockPos(5, 40, 5), huge.getStandPos());
        assertEquals(new BlockPos(6, 40, 5), huge.getStepFeetPos());
    }
}
