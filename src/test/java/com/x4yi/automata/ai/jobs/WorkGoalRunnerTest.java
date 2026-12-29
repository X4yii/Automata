package com.x4yi.automata.ai.jobs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.util.math.BlockPos;

class WorkGoalRunnerTest {

    @Test
    void tracksNavigationProgressInteractAndBackoffWithBlacklist() {
        WorkGoalRunner runner = new WorkGoalRunner();
        AreaBlacklistTracker blacklist = new AreaBlacklistTracker();
        BlockPos target = new BlockPos(12, 64, 8);

        runner.beginGoal(target, 0.0D, 64.0D, 0.0D, 100L);
        assertEquals(WorkGoalRunner.GoalPhase.NAVIGATE, runner.getPhase());
        assertTrue(runner.checkNavigationProgress(0.1D, 64.0D, 0.0D, 110L, 40L, blacklist));
        assertTrue(runner.checkNavigationProgress(1.0D, 64.0D, 0.0D, 120L, 40L, blacklist));
        assertTrue(runner.checkNavigationProgress(1.0D, 64.0D, 0.0D, 150L, 40L, blacklist));
        assertFalse(runner.checkNavigationProgress(1.0D, 64.0D, 0.0D, 160L, 40L, blacklist));

        assertEquals(WorkGoalRunner.GoalPhase.BACKOFF, runner.getPhase());
        assertEquals(WorkGoalRunner.StallReason.BLOCKED, runner.getLastStallReason());
        assertNull(runner.getActiveTarget());
        assertTrue(blacklist.isBlacklisted(target, 165L));
        assertEquals(1, runner.getConsecutiveStalls());

        runner.beginGoal(new BlockPos(14, 64, 8), 1.0D, 64.0D, 0.0D, 170L);
        runner.markInteracting(175L);
        assertEquals(WorkGoalRunner.GoalPhase.INTERACT, runner.getPhase());
        assertEquals(0, runner.getConsecutiveStalls());
        runner.markCompleted();
        assertEquals(WorkGoalRunner.GoalPhase.IDLE, runner.getPhase());
    }

    @Test
    void matchesConfigFallbackHandlesMetaAndTrimming() {
        String[] prev = com.x4yi.automata.config.AutomataConfig.extraModdedOres;
        try {
            com.x4yi.automata.config.AutomataConfig.extraModdedOres = new String[] {
                "  custommod:mythril_ore ",
                "other:ore_block@3"
            };
            assertTrue(ModdedOreCatalog.matchesConfigFallback("custommod:mythril_ore", 0));
            assertTrue(ModdedOreCatalog.matchesConfigFallback("other:ore_block", 3));
            assertFalse(ModdedOreCatalog.matchesConfigFallback("other:ore_block", 2));
            assertFalse(ModdedOreCatalog.matchesConfigFallback("unknown:block", 0));
        } finally {
            com.x4yi.automata.config.AutomataConfig.extraModdedOres = prev;
        }
    }
}
