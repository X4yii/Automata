package com.x4yi.automata.bench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InGameBenchmarkProfilerTest {

    @Test
    void recordsTicksAndPhasesAndWritesInGameReport(@TempDir Path tempDir) throws Exception {
        AtomicReference<String> callbackSummary = new AtomicReference<>();
        assertTrue(InGameBenchmarkProfiler.start(5, tempDir, callbackSummary::set));
        assertTrue(InGameBenchmarkProfiler.isActive());
        assertFalse(InGameBenchmarkProfiler.start(5, tempDir, null));

        for (int tick = 0; tick < 5; tick++) {
            InGameBenchmarkProfiler.record(InGameBenchmarkProfiler.Phase.LIVING_UPDATE, 420_000L);
            InGameBenchmarkProfiler.record(InGameBenchmarkProfiler.Phase.BRAIN_TOTAL, 210_000L);
            InGameBenchmarkProfiler.record(InGameBenchmarkProfiler.Phase.BRAIN_COMBAT_20HZ, 80_000L);
            InGameBenchmarkProfiler.record(InGameBenchmarkProfiler.Phase.PATHFINDER_ASYNC, 1_500_000L);
            InGameBenchmarkProfiler.recordCompletedTick(12_000_000L, 420_000L, 10, 2, 3, 140, 289);
        }

        assertFalse(InGameBenchmarkProfiler.isActive());
        assertEquals(5, InGameBenchmarkProfiler.getRecordedTicks());
        assertNotNull(callbackSummary.get());
        assertTrue(callbackSummary.get().contains("Bench done (0.3s / 5 ticks, 10.0 bots, 2.0 downed, 3.0 squads, 140 entities)"));

        Path[] logs = Files.list(tempDir)
                .filter(p -> p.getFileName().toString().endsWith("_ingame.log"))
                .toArray(Path[]::new);
        assertEquals(1, logs.length);

        String content = new String(Files.readAllBytes(logs[0]), StandardCharsets.UTF_8);
        assertTrue(content.contains("Automata In-Game Performance Benchmark"));
        assertTrue(content.contains("Duration: 0.3s (5 ticks) | Avg bots: 10.0 alive, 2.0 downed | Avg squads: 3.0 | Avg loaded entities: 140.0 | Avg loaded chunks: 289.0"));
        assertTrue(content.contains("Server Tick (MSPT, all mods + vanilla)"));
        assertTrue(content.contains("Automata Main-Thread Total"));
        assertTrue(content.contains("EntityAutomaton.onLivingUpdate (main)"));
        assertTrue(content.contains("AutomatonPathfinder.findPath (async pool)"));
    }

    @Test
    void manualModeRunsUntilStoppedManually(@TempDir Path tempDir) throws Exception {
        assertTrue(InGameBenchmarkProfiler.startSeconds(0, tempDir, null));
        assertTrue(InGameBenchmarkProfiler.isActive());
        assertTrue(InGameBenchmarkProfiler.isManualMode());

        InGameBenchmarkProfiler.recordCompletedTick(5_000_000L, 100_000L, 2, 50, 100);
        InGameBenchmarkProfiler.recordCompletedTick(6_000_000L, 120_000L, 2, 50, 100);
        assertTrue(InGameBenchmarkProfiler.isActive());

        Path written = InGameBenchmarkProfiler.stopAndWriteReport();
        assertNotNull(written);
        assertFalse(InGameBenchmarkProfiler.isActive());
        assertEquals(2, InGameBenchmarkProfiler.getRecordedTicks());
    }
}
