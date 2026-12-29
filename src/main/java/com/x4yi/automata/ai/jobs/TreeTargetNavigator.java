package com.x4yi.automata.ai.jobs;

import javax.annotation.Nullable;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.AutomatonTaskConfig;
import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PathfindingSettings;

final class TreeTargetNavigator {

    private static final int VERTICAL_CLIMB_DELTA_Y = 3;

    private TreeTargetNavigator() {}

    static void navigateOrClimbToLog(
            AutomatonAIContext ctx,
            WorldServer world,
            EntityAutomaton bot,
            AutomatonTaskConfig cfg,
            @Nullable TreePlan activePlan,
            LumberjackJob job,
            BlockPos target,
            long now) {
        if (ctx.getMovement().hasActivePath()) {
            return;
        }
        boolean needsVerticalClimb = target.getY() >= (int) Math.floor(bot.posY) + VERTICAL_CLIMB_DELTA_Y;
        if (needsVerticalClimb && activePlan != null) {
            TreeClimb.ClimbResult climb = TreeClimb.stepClimbTowardLog(ctx, world, bot, activePlan, target, now);
            if (climb == TreeClimb.ClimbResult.MADE_PROGRESS) {
                job.markProgress(now);
            } else if (climb == TreeClimb.ClimbResult.CANNOT_CLIMB) {
                job.abandonCurrentTree(ctx, now);
            }
            return;
        }
        BlockPos stand = JobBlockSupport.findNearestStandingSpot(world, target);
        if (stand != null && stand.equals(target.up())) {
            stand = null;
        }
        if (stand == null && activePlan != null) {
            TreeClimb.ClimbResult climb = TreeClimb.stepClimbTowardLog(ctx, world, bot, activePlan, target, now);
            if (climb == TreeClimb.ClimbResult.MADE_PROGRESS) {
                job.markProgress(now);
                return;
            }
            if (climb == TreeClimb.ClimbResult.IN_PROGRESS) {
                return;
            }
        }
        if (stand == null || ctx.isGoalOnCooldown(stand, now)) {
            BlockPos leaf = TreeScanner.findObstructingLeaf3D(world, bot, target);
            if (leaf != null && JobBlockSupport.isWithinReachDistance(bot, leaf)) {
                job.markProgress(now);
                JobBlockSupport.breakBlockWithBestTool(ctx, leaf);
                return;
            }
            job.blacklistLogOrAbandonTree(ctx, target, now);
            return;
        }
        boolean allowGlobal = AutomataConfig.allowTerrainModificationInPathing;
        boolean allowScaffold = allowGlobal && cfg.isAllowScaffolding() && EquipmentSelector.hasBuildingBlocks(bot);
        int scaffolds = allowScaffold ? EquipmentSelector.countScaffoldBlocks(bot) : 0;
        ctx.requestPathTo(stand, true, new PathfindingSettings(
                false, cfg.isAllowParkour(), allowScaffold,
                PathfindingSettings.DEFAULT_MAX_NODES, PathfindingSettings.DEFAULT_MAX_FALL,
                scaffolds, PathfindingSettings.DEFAULT_MAX_DURATION_NANOS, false));
    }

    static boolean handleSightBlocker(
            AutomatonAIContext ctx,
            WorldServer world,
            EntityAutomaton bot,
            @Nullable TreePlan activePlan,
            AreaBlacklistTracker blacklist,
            LumberjackJob job,
            BlockPos target,
            long now) {
        BlockPos blocker = JobBlockSupport.findBlockingBlockOnSight(bot, world, target);
        if (blocker == null) {
            return false;
        }
        IBlockState state = world.getBlockState(blocker);
        if (!ClaimProtectionCompat.canModifyBlock(world, bot, blocker)) {
            job.blacklistLogOrAbandonTree(ctx, target, now);
            return true;
        }
        if (TreeScanner.isLeafBlock(world, blocker, state)) {
            ctx.stopNavigation();
            job.markProgress(now);
            JobBlockSupport.breakBlockWithBestTool(ctx, blocker);
            return true;
        }
        if (job.trySwapToBlockerLog(ctx, bot, activePlan, blacklist, target, blocker, state, now)) {
            return true;
        }
        job.blacklistLogOrAbandonTree(ctx, target, now);
        return true;
    }
}
