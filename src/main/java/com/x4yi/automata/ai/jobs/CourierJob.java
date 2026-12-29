package com.x4yi.automata.ai.jobs;

import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.AutomatonTaskConfig;
import com.x4yi.automata.ai.IAutomatonJob;
import com.x4yi.automata.ai.LogisticsService;
import com.x4yi.automata.ai.TaskCompletionService;
import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.IAutomatonContext;
import com.x4yi.automata.entity.EntityAutomaton;

public class CourierJob implements IAutomatonJob {

    private static final double CHEST_REACH_SQ = 12.25D;
    private long idleBackoffUntilTick;

    @Override
    public ResourceLocation getJobId() {
        return AutomatonBuiltInJobs.COURIER;
    }

    @Override
    public boolean hasCommittedWork(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        AutomatonTaskConfig cfg = ctx.getTaskConfig();
        return cfg.getSourceChest() != null && cfg.getSavingChest() != null && ctx.getWorldTime() >= idleBackoffUntilTick;
    }

    @Override
    public void tick(IAutomatonContext publicCtx) {
        AutomatonAIContext ctx = AutomataAPI.requireInternalContext(publicCtx);
        EntityAutomaton bot = ctx.getAutomaton();
        AutomatonTaskConfig cfg = ctx.getTaskConfig();
        BlockPos sourcePos = cfg.getSourceChest();
        BlockPos destPos = cfg.getSavingChest();
        long now = ctx.getWorldTime();
        if (sourcePos == null
                || destPos == null
                || LogisticsService.areSameLogicalChest(ctx.getWorld(), sourcePos, destPos)) {
            ctx.stopNavigation();
            return;
        }
        if (now < idleBackoffUntilTick) {
            ctx.stopNavigation();
            return;
        }
        IItemHandlerModifiable botInv = bot.getInventory().getCombinedInventory();
        boolean carrying = hasTransferableItems(botInv, cfg, bot);
        BlockPos targetChest = carrying ? destPos : sourcePos;
        if (!com.x4yi.automata.compat.ClaimProtectionCompat.canModifyBlock(ctx.getWorld(), bot, targetChest)) {
            idleBackoffUntilTick = now + 100L;
            ctx.stopNavigation();
            return;
        }
        BlockPos stand = JobBlockSupport.findNearestStandingSpot(ctx.getWorld(), targetChest);
        BlockPos navTarget = stand != null ? stand : targetChest;
        if (ctx.isGoalOnCooldown(navTarget, now) || ctx.isGoalOnCooldown(targetChest, now)) {
            idleBackoffUntilTick = now + 80L;
            ctx.stopNavigation();
            return;
        }
        bot.getChunkLoader().setExtraWorkChunk(targetChest);
        if (bot.getDistanceSqToCenter(targetChest) > CHEST_REACH_SQ) {
            if (!ctx.getMovement().hasActivePath()) {
                ctx.requestPathTo(navTarget, false);
            }
            return;
        }
        ctx.stopNavigation();
        ctx.getMovement().lookAtBlockFace(targetChest);
        if (carrying) {
            int moved = pushToContainer(ctx, destPos, botInv, cfg, bot);
            if (moved <= 0) {
                idleBackoffUntilTick = now + 100L;
            }
        } else {
            int pulled = pullFromContainer(ctx, sourcePos, botInv);
            if (pulled <= 0) {
                idleBackoffUntilTick = now + 80L;
            }
        }
    }

    public static boolean hasTransferableItems(IItemHandler inv, AutomatonTaskConfig cfg, @javax.annotation.Nullable EntityAutomaton bot) {
        int reservedFood = 0;
        boolean keptWaterBucket = bot != null
                && (bot.getHeldItemMainhand().getItem() == net.minecraft.init.Items.WATER_BUCKET
                        || bot.getHeldItemOffhand().getItem() == net.minecraft.init.Items.WATER_BUCKET);
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (stack.isEmpty()) {
                continue;
            }
            boolean isFood = com.x4yi.automata.inventory.AutomatonInventory.scoreFood(stack) > 0.0F;
            boolean isWater = stack.getItem() == net.minecraft.init.Items.WATER_BUCKET;
            boolean keep = com.x4yi.automata.ai.BotInventoryPolicy.shouldKeepItem(
                    stack,
                    cfg.getJobId(),
                    false,
                    isFood && reservedFood < 16,
                    false,
                    isWater && !keptWaterBucket);
            if (isFood) {
                reservedFood += stack.getCount();
            }
            if (isWater && !keptWaterBucket) {
                keptWaterBucket = true;
            }
            if (!keep) {
                return true;
            }
        }
        return false;
    }

    private static int pullFromContainer(AutomatonAIContext ctx, BlockPos pos, IItemHandler botInv) {
        IItemHandler source = LogisticsService.resolveItemHandler(ctx.getWorld(), pos, false);
        if (source == null) {
            return 0;
        }
        int totalPulled = 0;
        for (int i = 0; i < source.getSlots(); i++) {
            ItemStack simulated = source.extractItem(i, 64, true);
            if (simulated.isEmpty()) {
                continue;
            }
            ItemStack remainder = ItemHandlerHelper.insertItemStacked(botInv, simulated, true);
            int fit = simulated.getCount() - remainder.getCount();
            if (fit > 0) {
                ItemStack extracted = source.extractItem(i, fit, false);
                ItemStack left = ItemHandlerHelper.insertItemStacked(botInv, extracted, false);
                if (!left.isEmpty()) {
                    ItemStack unreturned = ItemHandlerHelper.insertItemStacked(source, left, false);
                    if (!unreturned.isEmpty()) {
                        ctx.getAutomaton().entityDropItem(unreturned, 0.0F);
                    }
                }
                totalPulled += extracted.getCount() - left.getCount();
            }
        }
        return totalPulled;
    }

    private static int pushToContainer(
            AutomatonAIContext ctx,
            BlockPos pos,
            IItemHandlerModifiable botInv,
            AutomatonTaskConfig cfg,
            EntityAutomaton bot) {
        IItemHandler dest = LogisticsService.resolveItemHandler(ctx.getWorld(), pos, true);
        if (dest == null) {
            return 0;
        }
        int totalMoved = 0;
        int reservedFood = 0;
        boolean keptWaterBucket = bot.getHeldItemMainhand().getItem() == net.minecraft.init.Items.WATER_BUCKET
                || bot.getHeldItemOffhand().getItem() == net.minecraft.init.Items.WATER_BUCKET;
        for (int i = 0; i < botInv.getSlots(); i++) {
            ItemStack stack = botInv.getStackInSlot(i);
            if (stack.isEmpty()) {
                continue;
            }
            boolean isFood = com.x4yi.automata.inventory.AutomatonInventory.scoreFood(stack) > 0.0F;
            boolean isWater = stack.getItem() == net.minecraft.init.Items.WATER_BUCKET;
            boolean keep = com.x4yi.automata.ai.BotInventoryPolicy.shouldKeepItem(
                    stack,
                    cfg.getJobId(),
                    false,
                    isFood && reservedFood < 16,
                    false,
                    isWater && !keptWaterBucket);
            if (isFood) {
                reservedFood += stack.getCount();
            }
            if (isWater && !keptWaterBucket) {
                keptWaterBucket = true;
            }
            if (keep) {
                continue;
            }
            ItemStack remainder = ItemHandlerHelper.insertItemStacked(dest, stack.copy(), false);
            int moved = stack.getCount() - remainder.getCount();
            if (moved > 0) {
                botInv.extractItem(i, moved, false);
                totalMoved += moved;
            }
        }
        return totalMoved;
    }
}
