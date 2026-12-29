package com.x4yi.automata.ai.jobs;

import net.minecraft.util.math.BlockPos;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;

final class JobReservationHelper {

    private JobReservationHelper() {}

    static boolean tryReserveApproaching(AutomatonAIContext ctx, BlockPos pos) {
        if (!ctx.getTaskConfig().isSquadCooperation()) {
            return true;
        }
        EntityAutomaton bot = ctx.getAutomaton();
        double distSq = bot.getDistanceSqToCenter(pos);
        boolean canInteractNow = distSq <= JobBlockSupport.INTERACT_REACH_SQ && JobBlockSupport.isWithinReach(bot, pos);
        return ctx.getBlackboard().tryReserveBlock(
                bot.getEntityId(),
                pos,
                distSq,
                false,
                canInteractNow,
                ctx.getWorldTime(),
                AutomataConfig.approachReservationTtlTicks);
    }

    static boolean tryReserveBreaking(AutomatonAIContext ctx, BlockPos pos) {
        if (!ctx.getTaskConfig().isSquadCooperation()) {
            return true;
        }
        EntityAutomaton bot = ctx.getAutomaton();
        if (!JobBlockSupport.isWithinReach(bot, pos)) {
            return false;
        }
        double distSq = bot.getDistanceSqToCenter(pos);
        return ctx.getBlackboard().tryReserveBlock(
                bot.getEntityId(),
                pos,
                distSq,
                true,
                true,
                ctx.getWorldTime(),
                AutomataConfig.activeBreakReservationTtlTicks);
    }

    static boolean isBlockedByOther(AutomatonAIContext ctx, BlockPos pos, long now, boolean checkLosIfWithinReach) {
        if (!ctx.getTaskConfig().isSquadCooperation()) {
            return false;
        }
        EntityAutomaton bot = ctx.getAutomaton();
        double distSq = bot.getDistanceSqToCenter(pos);
        boolean canInteractNow = checkLosIfWithinReach
                && distSq <= JobBlockSupport.INTERACT_REACH_SQ
                && JobBlockSupport.isWithinReach(bot, pos);
        return ctx.getBlackboard().isReservedByOther(
                bot.getEntityId(), pos, distSq, canInteractNow, now);
    }

    static void release(AutomatonAIContext ctx, BlockPos pos) {
        ctx.getBlackboard().releaseBlock(ctx.getAutomaton().getEntityId(), pos);
    }
}
