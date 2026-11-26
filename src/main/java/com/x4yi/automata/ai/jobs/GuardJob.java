package com.x4yi.automata.ai.jobs;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.IAutomatonJob;
import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.IAutomatonContext;
import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.entity.EntityAutomaton;

public class GuardJob implements IAutomatonJob {

    @Override
    public ResourceLocation getJobId() {
        return AutomatonBuiltInJobs.GUARD;
    }

    @Override
    public boolean hasCommittedWork(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        EntityAutomaton bot = ctx.getAutomaton();
        long now = ctx.getWorldTime();
        long lastEngaged = ctx.getCombatTacticsState().lastEngagedTick;
        boolean recentlyEngaged = lastEngaged >= 0L && now >= lastEngaged && (now - lastEngaged) <= 40L;
        if (ctx.getCombatTacticsState().activeTargetId >= 0
                || recentlyEngaged
                || bot.getRevengeTarget() != null) {
            return true;
        }
        BlockPos pos1 = ctx.getTaskConfig().getPos1();
        if (pos1 != null) {
            return bot.getDistanceSqToCenter(pos1) > 144.0D;
        }
        if (bot.getOwnerUuid() != null) {
            EntityPlayer owner = ctx.getWorld().getPlayerEntityByUUID(bot.getOwnerUuid());
            if (owner != null && bot.getDistanceSq(owner) > 144.0D) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void tick(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        EntityAutomaton bot = ctx.getAutomaton();
        EntityPlayer owner = bot.getOwnerUuid() != null
                ? ctx.getWorld().getPlayerEntityByUUID(bot.getOwnerUuid())
                : null;

        BlockPos pos1 = ctx.getTaskConfig().getPos1();
        BlockPos anchor = pos1 != null ? pos1 : (owner != null ? owner.getPosition() : bot.getPosition());
        EntityPlayer escortOwner = pos1 != null ? null : owner;
        double radius = ctx.getTaskConfig().getCombatRadius();
        CombatJobSupport.setCombatLeash(ctx, anchor, radius);

        EntityLivingBase ownerAttacker = owner != null ? owner.getRevengeTarget() : null;
        if (ownerAttacker != null
                && CombatJobSupport.isValidCombatCandidate(ctx, ownerAttacker)
                && ownerAttacker.getDistanceSqToCenter(anchor) <= radius * radius) {
            if (ctx.getTaskConfig().isSquadCooperation()) {
                ctx.getBlackboard().reportPriorityTarget(
                        bot.getEntityId(), ownerAttacker.getEntityId(), 0.25D, ctx.getWorldTime(), 40L);
            }
            CombatJobSupport.engageTarget(ctx, ownerAttacker, false);
            return;
        }

        EntityLivingBase target = CombatJobSupport.findNearestTarget(
                ctx, anchor, radius, candidate -> EntityRelationClassifier.isHostileCandidate(candidate, bot));
        if (target != null) {
            CombatJobSupport.engageTarget(ctx, target, false);
        } else {
            CombatJobSupport.clearActiveTarget(ctx, bot);
            SquadBlackboard.ReviveAlert reviveAlert = ctx.getTaskConfig().isSquadCooperation()
                    ? ctx.getBlackboard().findNearestActiveReviveAlert(
                            bot.getEntityId(), bot.getPosition(), 2304.0D, ctx.getWorldTime())
                    : null;
            if (reviveAlert != null) {
                CombatJobSupport.escortOwnerOrAnchor(ctx, null, reviveAlert.pos(), false);
            } else {
                CombatJobSupport.escortOwnerOrAnchor(ctx, escortOwner, pos1, false);
            }
        }
    }
}
