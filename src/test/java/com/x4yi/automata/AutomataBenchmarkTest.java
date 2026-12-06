package com.x4yi.automata;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Locale;

import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import org.junit.jupiter.api.Test;

import com.x4yi.automata.ai.ExplosiveHazardDetector;
import com.x4yi.automata.ai.jobs.CombatJobSupport;
import com.x4yi.automata.ai.jobs.ProjectileDodgeController;
import com.x4yi.automata.ai.jobs.WavePredictionDodgeController;
import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.movement.CameraController;
import com.x4yi.automata.movement.MotorController;
import com.x4yi.automata.navigation.AutomatonPathfinder;
import com.x4yi.automata.navigation.BlockCellType;
import com.x4yi.automata.navigation.INavigationWorldView;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathResult;
import com.x4yi.automata.navigation.PathfindingSettings;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AutomataBenchmarkTest {

    private static final int WARMUP_RUNS = 15;
    private static final int PATH_SAMPLES = 40;
    private static final int BOT_COUNT = 200;
    private static final int TICK_SAMPLES = 60;

    @Test
    void runsHeadlessBenchmarksAndWritesReportToBenchDirectory() throws IOException {
        INavigationWorldView world = createObstacleBenchmarkWorld();
        Long2FloatOpenHashMap penalties = createStaticCloudPenalties(16, 64, 0, 2.5D);
        PathfindingSettings settings = PathfindingSettings.defaults(false, true);

        for (int i = 0; i < WARMUP_RUNS; i++) {
            AutomatonPathfinder.findPath(world, 0, 64, 0, 32, 64, 0, settings, null, penalties);
        }

        double[] path32Ms = new double[PATH_SAMPLES];
        double[] path64Ms = new double[PATH_SAMPLES];
        for (int i = 0; i < PATH_SAMPLES; i++) {
            long t0 = System.nanoTime();
            PathResult r32 = AutomatonPathfinder.findPath(world, 0, 64, 0, 32, 64, 0, settings, null, penalties);
            long t1 = System.nanoTime();
            assertTrue(r32.isComplete());
            path32Ms[i] = (t1 - t0) / 1_000_000.0D;

            long t2 = System.nanoTime();
            PathResult r64 = AutomatonPathfinder.findPath(world, 0, 64, 0, 64, 64, 0, settings, null, penalties);
            long t3 = System.nanoTime();
            assertTrue(r64.isComplete());
            path64Ms[i] = (t3 - t2) / 1_000_000.0D;
        }

        SquadBlackboard[] boards = new SquadBlackboard[25];
        for (int s = 0; s < boards.length; s++) {
            boards[s] = new SquadBlackboard();
        }
        for (int w = 0; w < WARMUP_RUNS; w++) {
            runSquadTick(boards, 100L + w);
        }
        double[] squad200Ms = new double[TICK_SAMPLES];
        for (int i = 0; i < TICK_SAMPLES; i++) {
            long t0 = System.nanoTime();
            runSquadTick(boards, 200L + i);
            long t1 = System.nanoTime();
            squad200Ms[i] = (t1 - t0) / 1_000_000.0D;
        }

        double[] pushScratch = new double[2];
        double sink = 0.0D;
        for (int w = 0; w < WARMUP_RUNS; w++) {
            sink += runHotPath200Bots(pushScratch);
        }
        double[] hotPath200Ms = new double[TICK_SAMPLES];
        for (int i = 0; i < TICK_SAMPLES; i++) {
            long t0 = System.nanoTime();
            sink += runHotPath200Bots(pushScratch);
            long t1 = System.nanoTime();
            hotPath200Ms[i] = (t1 - t0) / 1_000_000.0D;
        }
        assertTrue(Double.isFinite(sink));

        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
        Path benchDir = Paths.get("minecraft", "automata", "bench");
        Files.createDirectories(benchDir);
        Path logFile = benchDir.resolve(timestamp + ".log");

        StringBuilder report = new StringBuilder();
        report.append("=== Automata Performance Benchmark (").append(timestamp).append(") ===\n");
        report.append(formatStats("Pathfinding A* 32m (obstacles + cloud penalties)", path32Ms, 1));
        report.append(formatStats("Pathfinding A* 64m (obstacles + cloud penalties)", path64Ms, 1));
        report.append(formatStats("SquadBlackboard 200 bots (25 squads x 8 bots)", squad200Ms, BOT_COUNT));
        report.append(formatStats("20Hz Hot-Path 200 bots (Cam/Motor/Dodge/1mCloud/Hitbox)", hotPath200Ms, BOT_COUNT));

        Files.write(logFile, report.toString().getBytes(StandardCharsets.UTF_8));
        assertTrue(Files.exists(logFile));
    }

    private static void runSquadTick(SquadBlackboard[] boards, long now) {
        for (int bot = 0; bot < BOT_COUNT; bot++) {
            SquadBlackboard board = boards[bot % boards.length];
            int targetId = 1000 + (bot / 25);
            board.tryClaimTarget(bot, targetId, (bot & 3) == 0, 16.0D, 3, now, 25L);
            board.getAssignedFlankAngleRad(bot, targetId, now);
            board.getOrComputeThreatProfile(targetId, now, 10L, () -> "STANDARD");
            board.tryClaimAttackTurn(bot, targetId, now, 12L, false);
            board.getPriorityMultiplier(targetId, now);
        }
    }

    private static double runHotPath200Bots(double[] pushScratch) {
        double acc = 0.0D;
        for (int i = 0; i < BOT_COUNT; i++) {
            acc += CameraController.interpolateAngleCapped(i * 1.5F, 90.0F, 0.40F, 32.0F);
            acc += MotorController.blendMoveInput(-0.5F, 1.0F, 0.65F);
            if (MotorController.shouldTriggerBunnyhop(true, true, false, false, false, false, 12.0F, true, true, 6.0F, true, true)) {
                acc += 1.0D;
            }
            double[] dodge = ProjectileDodgeController.computeLateralDodgeVector3D(
                    5.0D, 0.0D, 0.25D, 0.3D, 1.8D, 0.0D, 1.0D, 0.0D, 1.0D, 0.0D, 0.0D);
            if (dodge != null) {
                acc += dodge[0];
            }
            double[] wave = WavePredictionDodgeController.computeWaveEscapeVector(
                    3.0D, 0.4D, 0.0D, 0.0D, 1.0D, 0.0D, 2.2D, i);
            if (wave != null) {
                acc += wave[1];
            }
            pushScratch[0] = 0.0D;
            pushScratch[1] = 0.0D;
            ExplosiveHazardDetector.accumulateStaticHazardRepulsion(1.8D, 0.2D, 0.0D, 0.0D, 2.8D, pushScratch);
            acc += pushScratch[0];
            acc += CombatJobSupport.computeDistanceSqToHitbox(6.5D, 1.6D, 0.0D, 8.5D, 0.0D, -1.5D, 11.5D, 3.0D, 1.5D);
        }
        return acc;
    }

    private static String formatStats(String label, double[] samplesMs, int unitCount) {
        double[] sorted = Arrays.copyOf(samplesMs, samplesMs.length);
        Arrays.sort(sorted);
        double sum = 0.0D;
        for (double v : sorted) {
            sum += v;
        }
        double avg = sum / sorted.length;
        double p95 = sorted[Math.min(sorted.length - 1, (int) Math.floor(sorted.length * 0.95D))];
        double perUnitUs = (avg * 1000.0D) / unitCount;
        return String.format(
                Locale.US,
                "%-56s | avg: %6.3f ms | p95: %6.3f ms | per-unit: %6.2f us%n",
                label, avg, p95, perUnitUs);
    }

    private static INavigationWorldView createObstacleBenchmarkWorld() {
        return (x, y, z) -> {
            if (y == 63) {
                if ((x == 10 || x == 22 || x == 40) && Math.abs(z) <= 1) {
                    return BlockCellType.AIR;
                }
                return BlockCellType.SOLID;
            }
            if ((y == 64 || y == 65) && (x == 16 || x == 48) && Math.abs(z) <= 2) {
                return BlockCellType.SOLID;
            }
            return BlockCellType.AIR;
        };
    }

    private static Long2FloatOpenHashMap createStaticCloudPenalties(int cx, int cy, int cz, double radius) {
        Long2FloatOpenHashMap map = new Long2FloatOpenHashMap();
        int r = (int) Math.ceil(radius);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz <= radius * radius) {
                    map.put(PackedPos.pack(cx + dx, cy, cz + dz), 90.0F);
                }
            }
        }
        return map;
    }
}
