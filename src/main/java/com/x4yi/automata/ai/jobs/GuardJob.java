package com.x4yi.automata.ai.jobs;

import javax.annotation.Nullable;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.IAutomatonJob;
import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.IAutomatonContext;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.entity.EntityAutomaton;

public class GuardJob implements IAutomatonJob {

    private static final long RECENT_ENGAGED_WINDOW_TICKS = 40L;
    private static final double OWNER_ATTACKER_PRIORITY_WEIGHT = 0.25D;
    private static final long OWNER_ATTACKER_PRIORITY_TTL_TICKS = 40L;
    private static final double REVIVE_ALERT_MAX_DIST_SQ = 2304.0D;

    @Nullable
    private BlockPos fallbackAnchor;

    protected boolean isAggressive() {
        return false;
    }

    @Override
    public ResourceLocation getJobId() {
        return AutomatonBuiltInJobs.GUARD;
    }

    @Override
    public void onStop(IAutomatonContext publicCtx) {
        fallbackAnchor = null;
    }

    @Override
    public boolean hasCommittedWork(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        EntityAutomaton bot = ctx.getAutomaton();
        long now = ctx.getWorldTime();
        long lastEngaged = ctx.getCombatTacticsState().lastEngagedTick;
        boolean recentlyEngaged = lastEngaged >= 0L && now >= lastEngaged && (now - lastEngaged) <= RECENT_ENGAGED_WINDOW_TICKS;
        if (ctx.getCombatTacticsState().activeTargetId >= 0
                || recentlyEngaged
                || bot.getRevengeTarget() != null) {
            return true;
        }
        double commitDistSq = AutomataConfig.guardOwnerCommitDistBlocks * AutomataConfig.guardOwnerCommitDistBlocks;
        EntityPlayer owner = resolveOwnerInSameDimension(ctx, bot);
        if (owner != null) {
            return bot.getDistanceSq(owner) > commitDistSq;
        }
        return fallbackAnchor != null && bot.getDistanceSqToCenter(fallbackAnchor) > commitDistSq;
    }

    @Override
    public void tick(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        EntityAutomaton bot = ctx.getAutomaton();
        EntityPlayer owner = resolveOwnerInSameDimension(ctx, bot);

        BlockPos anchor;
        if (owner != null) {
            fallbackAnchor = null;
            anchor = owner.getPosition();
        } else {
            if (fallbackAnchor == null) {
                fallbackAnchor = bot.getPosition().toImmutable();
            }
            anchor = fallbackAnchor;
        }

        double radius = ctx.getTaskConfig().getCombatRadius();
        CombatJobSupport.setCombatLeash(ctx, anchor, radius);

        boolean aggressive = isAggressive();
        EntityLivingBase ownerAttacker = owner != null ? owner.getRevengeTarget() : null;
        if (ownerAttacker != null
                && CombatJobSupport.isValidCombatCandidate(ctx, ownerAttacker)
                && ownerAttacker.getDistanceSqToCenter(anchor) <= radius * radius) {
            if (ctx.getTaskConfig().isSquadCooperation()) {
                ctx.getBlackboard().reportPriorityTarget(
                        bot.getEntityId(), ownerAttacker.getEntityId(), OWNER_ATTACKER_PRIORITY_WEIGHT, ctx.getWorldTime(), OWNER_ATTACKER_PRIORITY_TTL_TICKS);
            }
            CombatJobSupport.engageTarget(ctx, ownerAttacker, aggressive);
            return;
        }

        EntityLivingBase target = aggressive
                ? CombatJobSupport.findNearestTarget(ctx, anchor, radius, null)
                : CombatJobSupport.findNearestHostileTarget(ctx, anchor, radius);
        if (target != null) {
            CombatJobSupport.engageTarget(ctx, target, aggressive);
        } else {
            CombatJobSupport.clearActiveTarget(ctx, bot);
            SquadBlackboard.ReviveAlert reviveAlert = ctx.getTaskConfig().isSquadCooperation()
                    ? ctx.getBlackboard().findNearestActiveReviveAlert(
                            bot.getEntityId(), bot.getPosition(), REVIVE_ALERT_MAX_DIST_SQ, ctx.getWorldTime())
                    : null;
            if (reviveAlert != null) {
                CombatJobSupport.escortOwnerOrAnchor(ctx, null, reviveAlert.pos(), aggressive);
            } else {
                CombatJobSupport.escortOwnerOrAnchor(ctx, owner, owner == null ? anchor : null, aggressive);
            }
        }
    }

    @Nullable
    private static EntityPlayer resolveOwnerInSameDimension(AutomatonAIContext ctx, EntityAutomaton bot) {
        if (bot.getOwnerUuid() == null) {
            return null;
        }
        EntityPlayer owner = ctx.getWorld().getPlayerEntityByUUID(bot.getOwnerUuid());
        if (owner == null || !owner.isEntityAlive() || owner.dimension != bot.dimension) {
            return null;
        }
        return owner;
    }
}
