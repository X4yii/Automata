package com.x4yi.automata.ai.jobs;

import javax.annotation.Nullable;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.AutomatonTaskConfig;
import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.HazardBlockClassifier;
import com.x4yi.automata.navigation.PathfindingSettings;

final class TreeClimb {

    private static final int HEADROOM_BASE_OFFSET = 2;
    private static final int MAX_HEADROOM_BREAKS = 2;
    private static final int REACH_OFFSET_BELOW_LOG = 3;
    private static final int MAX_CLIMB_Y = 252;
    private static final int SPIRAL_DIRECTIONS = 4;

    enum ClimbResult {
        IN_PROGRESS,
        MADE_PROGRESS,
        CANNOT_CLIMB
    }

    private TreeClimb() {}

    static ClimbResult stepClimbTowardLog(
            AutomatonAIContext ctx,
            WorldServer world,
            EntityAutomaton bot,
            TreePlan plan,
            BlockPos targetLog,
            long now) {
        AutomatonTaskConfig cfg = ctx.getTaskConfig();
        int scaffolds = EquipmentSelector.countScaffoldBlocks(bot);
        boolean canScaffold = AutomataConfig.allowTerrainModificationInPathing
                && cfg.isAllowScaffolding()
                && scaffolds > 0;
        if (!canScaffold) {
            return ClimbResult.CANNOT_CLIMB;
        }

        BlockPos overheadBlocker = findOverheadClearanceBlocker(world, bot, plan);
        if (overheadBlocker != null && JobBlockSupport.isWithinReachDistance(bot, overheadBlocker)) {
            ctx.stopNavigation();
            JobBlockSupport.breakBlockWithBestTool(ctx, overheadBlocker);
            return ClimbResult.MADE_PROGRESS;
        }

        BlockPos climbStand = resolveClimbStand(world, bot, plan, targetLog, scaffolds, now, ctx);
        if (climbStand == null) {
            return ClimbResult.CANNOT_CLIMB;
        }

        BlockPos standOverhead = findColumnBlocker(world, bot, plan, climbStand);
        if (standOverhead != null && JobBlockSupport.isWithinReachDistance(bot, standOverhead)) {
            ctx.stopNavigation();
            JobBlockSupport.breakBlockWithBestTool(ctx, standOverhead);
            return ClimbResult.MADE_PROGRESS;
        }

        PathfindingSettings settings = new PathfindingSettings(
                false,
                cfg.isAllowParkour(),
                true,
                PathfindingSettings.DEFAULT_MAX_NODES,
                PathfindingSettings.DEFAULT_MAX_FALL,
                scaffolds,
                PathfindingSettings.DEFAULT_MAX_DURATION_NANOS,
                false);
        ctx.requestPathTo(climbStand, true, settings);
        return ClimbResult.IN_PROGRESS;
    }

    @Nullable
    private static BlockPos findOverheadClearanceBlocker(WorldServer world, EntityAutomaton bot, TreePlan plan) {
        BlockPos feet = bot.getPosition();
        for (int dy = HEADROOM_BASE_OFFSET; dy < HEADROOM_BASE_OFFSET + MAX_HEADROOM_BREAKS; dy++) {
            BlockPos above = feet.up(dy);
            if (isClearableTreeObstruction(world, bot, plan, above)) {
                return above;
            }
        }
        return null;
    }

    @Nullable
    private static BlockPos findColumnBlocker(WorldServer world, EntityAutomaton bot, TreePlan plan, BlockPos stand) {
        int startY = (int) Math.floor(bot.posY) + 1;
        int endY = Math.min(MAX_CLIMB_Y, stand.getY() + 1);
        for (int y = startY; y <= endY; y++) {
            BlockPos check = new BlockPos(stand.getX(), y, stand.getZ());
            if (isClearableTreeObstruction(world, bot, plan, check)) {
                return check;
            }
        }
        return null;
    }

    private static boolean isClearableTreeObstruction(
            WorldServer world, EntityAutomaton bot, TreePlan plan, BlockPos pos) {
        if (!world.isBlockLoaded(pos) || world.isAirBlock(pos)) {
            return false;
        }
        IBlockState state = world.getBlockState(pos);
        if (state.getCollisionBoundingBox(world, pos) == null) {
            return false;
        }
        return ClaimProtectionCompat.canModifyBlock(world, bot, pos)
                && (TreeScanner.isLeafBlock(world, pos, state)
                        || (TreeScanner.isLogBlock(world, pos, state) && plan.contains(pos)));
    }

    @Nullable
    private static BlockPos resolveClimbStand(
            WorldServer world,
            EntityAutomaton bot,
            TreePlan plan,
            BlockPos targetLog,
            int scaffolds,
            long now,
            AutomatonAIContext ctx) {
        int botY = (int) Math.floor(bot.posY);
        int desiredY = Math.max(botY + 1, targetLog.getY() - REACH_OFFSET_BELOW_LOG);
        desiredY = Math.min(desiredY, Math.min(MAX_CLIMB_Y, targetLog.getY()));
        if (desiredY - botY > scaffolds) {
            return null;
        }

        if (plan.isTwoByTwo()) {
            BlockPos insideCorner = new BlockPos(plan.getBaseAnchor().getX(), desiredY, plan.getBaseAnchor().getZ());
            if (isValidClimbCell(world, insideCorner, ctx, now)) {
                return insideCorner;
            }
            BlockPos spiralStep = findSpiralStairStand(world, plan, desiredY, ctx, now);
            if (spiralStep != null) {
                return spiralStep;
            }
        }

        BlockPos anchor = plan.getBaseAnchor();
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (EnumFacing face : EnumFacing.HORIZONTALS) {
            BlockPos side = new BlockPos(anchor.getX() + face.getXOffset(), desiredY, anchor.getZ() + face.getZOffset());
            if (isValidClimbCell(world, side, ctx, now)) {
                double d = bot.getDistanceSqToCenter(side);
                if (d < bestDistSq) {
                    bestDistSq = d;
                    best = side;
                }
            }
        }
        if (best != null) {
            return best;
        }
        BlockPos trunkColumn = new BlockPos(anchor.getX(), desiredY, anchor.getZ());
        if (isValidClimbCell(world, trunkColumn, ctx, now)) {
            return trunkColumn;
        }
        return JobBlockSupport.findScaffoldApproachSpot(world, bot, targetLog);
    }

    @Nullable
    private static BlockPos findSpiralStairStand(
            WorldServer world,
            TreePlan plan,
            int desiredY,
            AutomatonAIContext ctx,
            long now) {
        BlockPos anchor = plan.getBaseAnchor();
        int stepIndex = Math.floorMod(desiredY - plan.getMinY(), SPIRAL_DIRECTIONS);
        int[][] ringOffsets = {
                { -1, 0 }, { 0, -1 }, { 2, 0 }, { 1, 2 },
                { -1, 1 }, { 1, -1 }, { 2, 1 }, { 0, 2 }
        };
        for (int i = 0; i < ringOffsets.length; i++) {
            int[] offset = ringOffsets[(stepIndex + i) % ringOffsets.length];
            BlockPos cand = new BlockPos(anchor.getX() + offset[0], desiredY, anchor.getZ() + offset[1]);
            if (isValidClimbCell(world, cand, ctx, now)) {
                return cand;
            }
        }
        return null;
    }

    private static boolean isValidClimbCell(WorldServer world, BlockPos pos, AutomatonAIContext ctx, long now) {
        if (!world.isBlockLoaded(pos) || ctx.isGoalOnCooldown(pos, now)) {
            return false;
        }
        IBlockState feetState = world.getBlockState(pos);
        IBlockState headState = world.getBlockState(pos.up());
        if (isLiquidOrHazard(world, pos, feetState) || isLiquidOrHazard(world, pos.up(), headState)) {
            return false;
        }
        boolean feetClear = world.isAirBlock(pos) || feetState.getCollisionBoundingBox(world, pos) == null;
        boolean headClear = world.isAirBlock(pos.up()) || headState.getCollisionBoundingBox(world, pos.up()) == null;
        return feetClear && headClear;
    }

    private static boolean isLiquidOrHazard(WorldServer world, BlockPos pos, IBlockState state) {
        return state.getMaterial() == Material.WATER
                || HazardBlockClassifier.isDangerousFluid(state)
                || HazardBlockClassifier.isCustomFireBlock(world, pos, state)
                || HazardBlockClassifier.isDamagingContactBlock(world, pos, state);
    }
}
