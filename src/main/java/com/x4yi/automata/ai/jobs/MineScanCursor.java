package com.x4yi.automata.ai.jobs;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.TerrainBreaker;

final class MineScanCursor {

    private static final int TOP_K = 3;
    private static final double IMMEDIATE_SCORE_THRESHOLD = 20.25D;

    private final List<BlockPos> topPositions = new ArrayList<>(TOP_K);
    private final double[] topScores = new double[TOP_K];
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    @Nullable
    private JobBlockSupport.AreaBounds bounds;
    private int curX;
    private int curY;
    private int curZ;
    private boolean scanning;

    void reset() {
        scanning = false;
        bounds = null;
        topPositions.clear();
    }

    boolean isScanning() {
        return scanning;
    }

    @Nullable
    List<BlockPos> stepScan(
            AutomatonAIContext ctx,
            WorldServer world,
            EntityAutomaton bot,
            @Nullable EntityPlayer owner,
            AreaBlacklistTracker blacklist,
            long now) {
        if (!scanning || bounds == null) {
            beginScan(bot.getPosition());
        }
        int budget = Math.max(256, AutomataConfig.workScanBudgetPerTick);
        int maxDigDepth = Math.max(0, AutomataConfig.minerMaxDigDepth);
        boolean allowScaffold = ctx.getTaskConfig().isAllowScaffolding();
        double ownerLeashSq = owner == null
                ? Double.MAX_VALUE
                : (double) AutomataConfig.mineOwnerLeash * (double) AutomataConfig.mineOwnerLeash;

        int scanned = 0;
        while (scanned < budget && curY >= bounds.minY()) {
            cursor.setPos(curX, curY, curZ);
            scanned++;
            if (world.isBlockLoaded(cursor)
                    && (owner == null || owner.getDistanceSqToCenter(cursor) <= ownerLeashSq)) {
                IBlockState state = world.getBlockState(cursor);
                if (ModdedOreCatalog.isOreBlock(world, cursor, state)
                        && !TerrainBreaker.hasUnsafeBreakNeighbor(world, cursor)
                        && !blacklist.isBlacklisted(cursor, now)
                        && !ctx.isGoalOnCooldown(cursor, now)
                        && !JobReservationHelper.isBlockedByOther(ctx, cursor, now, false)
                        && ClaimProtectionCompat.canModifyBlock(world, bot, cursor)
                        && JobBlockSupport.canHarvestBlockWithAvailableTool(bot, world, cursor, state)
                        && TargetScorer.hasExposedOrShallowAccess(world, bot, cursor, maxDigDepth)
                        && MineJob.hasReachableApproach(world, bot, allowScaffold, cursor)) {
                    double score = TargetScorer.score(world, bot, cursor);
                    insertCandidate(cursor.toImmutable(), score);
                    if (score <= IMMEDIATE_SCORE_THRESHOLD) {
                        return finishScan();
                    }
                }
            }
            advanceCursor();
        }
        if (curY < bounds.minY()) {
            return finishScan();
        }
        return null;
    }

    private void beginScan(BlockPos center) {
        bounds = MineJob.resolveMineBounds(center, AutomataConfig.mineSearchRadius);
        curY = bounds.maxY();
        curX = bounds.minX();
        curZ = bounds.minZ();
        topPositions.clear();
        scanning = true;
    }

    private void advanceCursor() {
        curZ++;
        if (curZ > bounds.maxZ()) {
            curZ = bounds.minZ();
            curX++;
            if (curX > bounds.maxX()) {
                curX = bounds.minX();
                curY--;
            }
        }
    }

    private void insertCandidate(BlockPos pos, double score) {
        int size = topPositions.size();
        if (size == TOP_K && score >= topScores[TOP_K - 1]) {
            return;
        }
        int insertAt = size;
        while (insertAt > 0 && score < topScores[insertAt - 1]) {
            if (insertAt < TOP_K) {
                topScores[insertAt] = topScores[insertAt - 1];
            }
            insertAt--;
        }
        if (size < TOP_K) {
            topPositions.add(insertAt, pos);
        } else {
            topPositions.remove(TOP_K - 1);
            topPositions.add(insertAt, pos);
        }
        topScores[insertAt] = score;
    }

    private List<BlockPos> finishScan() {
        List<BlockPos> result = new ArrayList<>(topPositions);
        scanning = false;
        bounds = null;
        topPositions.clear();
        return result;
    }
}
