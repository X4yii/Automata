package com.x4yi.automata.ai;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.text.TextComponentTranslation;

import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.entity.EntityAutomaton;

public final class TaskCompletionService {

    private TaskCompletionService() {}

    public static void completeTask(AutomatonAIContext ctx, String taskDisplayName) {
        AutomatonTaskConfig cfg = ctx.getTaskConfig();
        if (cfg.getCompletionBehavior() == TaskCompletionBehavior.RETURN_AND_STAY
                && LogisticsService.tryDepositSurplus(ctx)) {
            return;
        }
        net.minecraft.util.ResourceLocation finishedJobId = cfg.getJobId();
        EntityAutomaton bot = ctx.getAutomaton();
        ctx.stopNavigation();
        ctx.resetMining();
        bot.getChunkLoader().setExtraWorkChunk(null);
        cfg.setJobId(AutomatonBuiltInJobs.IDLE);

        if (bot.getOwnerUuid() != null) {
            net.minecraft.server.MinecraftServer server = ctx.getWorld().getMinecraftServer();
            EntityPlayer owner = server != null
                    ? server.getPlayerList().getPlayerByUUID(bot.getOwnerUuid())
                    : ctx.getWorld().getPlayerEntityByUUID(bot.getOwnerUuid());
            if (owner != null) {
                com.x4yi.automata.api.JobDescriptor descriptor = com.x4yi.automata.api.AutomataAPI.getJob(finishedJobId);
                Object displayArg = descriptor != null
                        ? new TextComponentTranslation(descriptor.getTitleKey())
                        : taskDisplayName;
                owner.sendStatusMessage(
                        new TextComponentTranslation(
                                "message.automata.task_completed",
                                bot.getEntityId(),
                                displayArg),
                        true);
            }
        }
    }
}

