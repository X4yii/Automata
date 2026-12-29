package com.x4yi.automata.navigation;

import javax.annotation.Nullable;

import net.minecraft.util.math.BlockPos;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.construction.ConstructionIntent;

public final class TerrainEditGate {

    private TerrainEditGate() {}

    public static boolean isTerrainEditAllowed(
            EntityAutomaton bot,
            ConstructionIntent intent,
            boolean isBreakAction,
            @Nullable BlockPos activeGoal,
            @Nullable RiskAssessor.RiskContext riskContext) {
        if (intent == ConstructionIntent.JOB_BUILD) {
            return true;
        }
        if (!AutomataConfig.allowTerrainModificationInPathing) {
            return false;
        }
        if (isBreakAction && !bot.getTaskConfig().isAllowBreakThrough()) {
            return false;
        }
        if (!isBreakAction && !bot.getTaskConfig().isAllowScaffolding()) {
            return false;
        }
        if (intent == ConstructionIntent.ESCAPE) {
            return true;
        }
        if (activeGoal != null && !bot.world.isRemote) {
            int dim = bot.world.provider.getDimension();
            long now = bot.world.getTotalWorldTime();
            RouteViabilityService.Verdict cached = RouteViabilityService.getCachedVerdict(
                    dim, bot.getPosition(), activeGoal, now);
            if (cached == RouteViabilityService.Verdict.NATURAL_AVAILABLE) {
                return false;
            }
        }
        return true;
    }

    public static boolean shouldCancelForNewNaturalRoute(
            EntityAutomaton bot,
            ConstructionIntent intent,
            @Nullable BlockPos activeGoal,
            long lastCheckTick,
            @Nullable RiskAssessor.RiskContext riskContext) {
        if (intent == ConstructionIntent.JOB_BUILD || intent == ConstructionIntent.ESCAPE) {
            return false;
        }
        if (activeGoal == null || bot.world.isRemote) {
            return false;
        }
        long now = bot.world.getTotalWorldTime();
        if (now - lastCheckTick < Math.max(10, AutomataConfig.routeViabilityRecheckTicks)) {
            return false;
        }
        int dim = bot.world.provider.getDimension();
        return RouteViabilityService.getCachedVerdict(dim, bot.getPosition(), activeGoal, now)
                == RouteViabilityService.Verdict.NATURAL_AVAILABLE;
    }
}
