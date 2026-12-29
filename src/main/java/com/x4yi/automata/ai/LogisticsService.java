package com.x4yi.automata.ai;

import javax.annotation.Nullable;

import net.minecraft.init.Items;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.IPlantable;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.JobDescriptor;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.inventory.AutomatonInventory;
import com.x4yi.automata.movement.construction.ScaffoldPolicy;

public final class LogisticsService {

    private static final double FULL_INVENTORY_THRESHOLD = 0.85D;
    private static final long CHEST_BACKOFF_TICKS = 100L;

    private LogisticsService() {}

    public static boolean needsLogistics(AutomatonAIContext ctx) {
        AutomatonTaskConfig cfg = ctx.getTaskConfig();
        long now = ctx.getWorldTime();
        EntityAutomaton bot = ctx.getAutomaton();
        JobDescriptor descriptor = AutomataAPI.getJob(cfg.getJobId());
        boolean logisticsEligible = descriptor == null
                ? !AutomatonBuiltInJobs.COURIER.equals(cfg.getJobId())
                : descriptor.isLogisticsEligible();
        if (!logisticsEligible) {
            return false;
        }
        IItemHandlerModifiable combined = bot.getInventory().getCombinedInventory();
        if (!ctx.isLogisticsOnBackoff(now)
                && cfg.getSavingChest() != null
                && (isMostlyFull(bot.getInventory().getMainInventory()) || isMostlyFull(combined))
                && hasDepositableItems(combined, cfg, bot)) {
            return true;
        }
        return cfg.getSourceChest() != null && !ctx.isSourceLogisticsOnBackoff(now) && needsUrgentRestock(ctx);
    }

    public static boolean needsUrgentRestock(AutomatonAIContext ctx) {
        if (ctx.isSourceLogisticsOnBackoff(ctx.getWorldTime())) {
            return false;
        }
        EntityAutomaton bot = ctx.getAutomaton();
        AutomatonTaskConfig cfg = ctx.getTaskConfig();
        if (cfg.getSourceChest() == null || AutomatonBuiltInJobs.COURIER.equals(cfg.getJobId())) {
            return false;
        }
        JobDescriptor descriptor = AutomataAPI.getJob(cfg.getJobId());
        if (countFoodItems(bot) < LogisticsEquipmentRestock.MIN_FOOD_COUNT) {
            return true;
        }
        if (LogisticsEquipmentRestock.needsToolForDescriptor(bot, descriptor, cfg.getJobId())) {
            return true;
        }
        if (LogisticsEquipmentRestock.hasBowOrCrossbow(bot)
                && LogisticsEquipmentRestock.countMatching(bot.getInventory().getCombinedInventory(), LogisticsEquipmentRestock::isSafeAmmo)
                        < LogisticsEquipmentRestock.MIN_AMMO_COUNT) {
            return true;
        }
        if (AutomatonBuiltInJobs.FARMER.equals(cfg.getJobId())
                && !LogisticsEquipmentRestock.hasItemMatching(
                        bot.getInventory().getCombinedInventory(), s -> s.getItem() instanceof IPlantable)) {
            return true;
        }
        return AutomataConfig.allowTerrainModificationInPathing
                && cfg.isAllowScaffolding()
                && EquipmentSelector.countScaffoldBlocks(bot) < AutomataConfig.scaffoldMinReserve;
    }

    public static boolean handleLogistics(AutomatonAIContext ctx) {
        long now = ctx.getWorldTime();
        EntityAutomaton bot = ctx.getAutomaton();
        AutomatonTaskConfig cfg = ctx.getTaskConfig();
        JobDescriptor descriptor = AutomataAPI.getJob(cfg.getJobId());
        boolean logisticsEligible = descriptor == null
                ? !AutomatonBuiltInJobs.COURIER.equals(cfg.getJobId())
                : descriptor.isLogisticsEligible();
        if (!logisticsEligible) {
            return false;
        }

        IItemHandlerModifiable combined = bot.getInventory().getCombinedInventory();
        if (!ctx.isLogisticsOnBackoff(now)
                && cfg.getSavingChest() != null
                && (isMostlyFull(bot.getInventory().getMainInventory()) || isMostlyFull(combined))
                && hasDepositableItems(combined, cfg, bot)) {
            boolean handled = visitAndDeposit(ctx, cfg.getSavingChest(), combined);
            if (!handled) {
                ctx.triggerLogisticsBackoff(now, CHEST_BACKOFF_TICKS);
            }
            return handled;
        }

        if (!ctx.isSourceLogisticsOnBackoff(now) && cfg.getSourceChest() != null && needsUrgentRestock(ctx)) {
            boolean handled = visitAndRestockFromSource(ctx, cfg.getSourceChest(), descriptor, cfg);
            if (!handled) {
                ctx.triggerSourceLogisticsBackoff(now, CHEST_BACKOFF_TICKS * 6L);
            }
            return handled;
        }
        return false;
    }

    public static int countFoodItems(EntityAutomaton bot) {
        return LogisticsEquipmentRestock.countMatching(
                bot.getInventory().getCombinedInventory(), s -> AutomatonInventory.scoreFood(s) > 0.0F);
    }

    public static double computeOccupancyRatio(int occupiedSlots, int totalSlots) {
        return totalSlots <= 0 ? 0.0D : (double) occupiedSlots / (double) totalSlots;
    }

    public static boolean isMostlyFull(IItemHandler handler) {
        return getInventoryOccupancyRatio(handler) >= FULL_INVENTORY_THRESHOLD;
    }

    public static float getInventoryOccupancyRatio(IItemHandler handler) {
        int total = handler.getSlots();
        int occupied = 0;
        for (int i = 0; i < total; i++) {
            if (!handler.getStackInSlot(i).isEmpty()) {
                occupied++;
            }
        }
        return (float) computeOccupancyRatio(occupied, total);
    }

    private static boolean visitAndRestockFromSource(
            AutomatonAIContext ctx, BlockPos chestPos, @Nullable JobDescriptor descriptor, AutomatonTaskConfig cfg) {
        EntityAutomaton bot = ctx.getAutomaton();
        if (ctx.isGoalOnCooldown(chestPos, ctx.getWorldTime())) {
            return false;
        }
        bot.getChunkLoader().setExtraWorkChunk(chestPos);
        if (!LogisticsChestHelper.moveWithinChestReach(ctx, bot, chestPos)) {
            return true;
        }
        ctx.stopNavigation();
        ctx.getMovement().lookAtBlockFace(chestPos);
        IItemHandler chest = resolveItemHandler(ctx.getWorld(), chestPos);
        if (chest == null || chest.getSlots() <= 0) {
            return false;
        }
        boolean anyChanged = LogisticsEquipmentRestock.upgradeArmorAndOffhandFromChest(bot, chest);
        anyChanged |= LogisticsEquipmentRestock.upgradeTaskEquipmentFromChest(bot, chest, descriptor, cfg.getJobId());
        anyChanged |= LogisticsEquipmentRestock.restockConsumablesFromChest(bot, chest, cfg);
        return anyChanged;
    }

    public static boolean tryDepositSurplus(AutomatonAIContext ctx) {
        BlockPos depositPos = ctx.getTaskConfig().getDepositChest();
        return depositPos != null && visitAndDeposit(ctx, depositPos, ctx.getAutomaton().getInventory().getCombinedInventory());
    }

    private static boolean visitAndDeposit(AutomatonAIContext ctx, BlockPos chestPos, IItemHandlerModifiable inv) {
        EntityAutomaton bot = ctx.getAutomaton();
        if (ctx.isGoalOnCooldown(chestPos, ctx.getWorldTime())) {
            return false;
        }
        bot.getChunkLoader().setExtraWorkChunk(chestPos);
        if (!LogisticsChestHelper.moveWithinChestReach(ctx, bot, chestPos)) {
            return true;
        }
        ctx.stopNavigation();
        ctx.getMovement().lookAtBlockFace(chestPos);
        IItemHandler dest = resolveItemHandler(ctx.getWorld(), chestPos, true);
        if (dest == null || dest.getSlots() <= 0) {
            return false;
        }
        AutomatonTaskConfig cfg = ctx.getTaskConfig();
        int reservedFoodCount = 0;
        int reservedScaffoldCount = 0;
        int scaffoldMinReserve = AutomataConfig.scaffoldMinReserve;
        boolean keptWaterBucket = bot.getHeldItemMainhand().getItem() == Items.WATER_BUCKET
                || bot.getHeldItemOffhand().getItem() == Items.WATER_BUCKET;
        boolean movedAny = false;
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            boolean isFood = AutomatonInventory.scoreFood(stack) > 0.0F;
            boolean isBlock = cfg.isAllowScaffolding() && ScaffoldPolicy.isValidScaffoldBlock(stack);
            boolean isWaterBucket = stack.getItem() == Items.WATER_BUCKET;
            boolean keep = BotInventoryPolicy.shouldKeepItem(
                    stack, cfg.getJobId(), cfg.isAllowScaffolding(),
                    isFood && reservedFoodCount < LogisticsEquipmentRestock.FOOD_RESTOCK_TARGET,
                    isBlock && reservedScaffoldCount < scaffoldMinReserve,
                    isWaterBucket && !keptWaterBucket);
            if (isFood) reservedFoodCount += stack.getCount();
            if (isBlock) reservedScaffoldCount += stack.getCount();
            if (isWaterBucket && !keptWaterBucket) keptWaterBucket = true;
            if (keep) continue;
            ItemStack simExtracted = inv.extractItem(i, stack.getCount(), true);
            if (simExtracted.isEmpty()) continue;
            int canMove = simExtracted.getCount() - ItemHandlerHelper.insertItemStacked(dest, simExtracted.copy(), true).getCount();
            if (canMove <= 0) continue;
            ItemStack extracted = inv.extractItem(i, canMove, false);
            if (extracted.isEmpty()) continue;
            ItemStack actualRemainder = ItemHandlerHelper.insertItemStacked(dest, extracted, false);
            if (extracted.getCount() - actualRemainder.getCount() > 0) movedAny = true;
            if (!actualRemainder.isEmpty()) {
                ItemStack unreturned = ItemHandlerHelper.insertItemStacked(inv, actualRemainder, false);
                if (!unreturned.isEmpty()) bot.entityDropItem(unreturned, 0.0F);
            }
        }
        return movedAny;
    }

    static boolean hasDepositableItems(IItemHandler inv, AutomatonTaskConfig cfg) {
        return hasDepositableItems(inv, cfg, null);
    }

    static boolean hasDepositableItems(IItemHandler inv, AutomatonTaskConfig cfg, @Nullable EntityAutomaton bot) {
        int reservedFoodCount = 0;
        int reservedScaffoldCount = 0;
        int scaffoldMinReserve = AutomataConfig.scaffoldMinReserve;
        boolean keptWaterBucket = bot != null
                && (bot.getHeldItemMainhand().getItem() == Items.WATER_BUCKET
                        || bot.getHeldItemOffhand().getItem() == Items.WATER_BUCKET);
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            boolean isFood = AutomatonInventory.scoreFood(stack) > 0.0F;
            boolean isBlock = cfg.isAllowScaffolding() && ScaffoldPolicy.isValidScaffoldBlock(stack);
            boolean isWaterBucket = stack.getItem() == Items.WATER_BUCKET;
            boolean keep = BotInventoryPolicy.shouldKeepItem(
                    stack, cfg.getJobId(), cfg.isAllowScaffolding(),
                    isFood && reservedFoodCount < LogisticsEquipmentRestock.FOOD_RESTOCK_TARGET,
                    isBlock && reservedScaffoldCount < scaffoldMinReserve,
                    isWaterBucket && !keptWaterBucket);
            if (isFood) reservedFoodCount += stack.getCount();
            if (isBlock) reservedScaffoldCount += stack.getCount();
            if (isWaterBucket && !keptWaterBucket) keptWaterBucket = true;
            if (!keep) return true;
        }
        return false;
    }

    static boolean upgradeArmorAndOffhandFromChest(EntityAutomaton bot, IItemHandler chest) {
        return LogisticsEquipmentRestock.upgradeArmorAndOffhandFromChest(bot, chest);
    }
    static boolean upgradeTaskEquipmentFromChest(
            EntityAutomaton bot, IItemHandler chest, @Nullable JobDescriptor descriptor, ResourceLocation jobId) {
        return LogisticsEquipmentRestock.upgradeTaskEquipmentFromChest(bot, chest, descriptor, jobId);
    }
    public static boolean areSameLogicalChest(World world, @Nullable BlockPos a, @Nullable BlockPos b) {
        return LogisticsChestHelper.areSameLogicalChest(world, a, b);
    }
    public static boolean isArmorForSlot(ItemStack stack, EntityEquipmentSlot slot, @Nullable EntityAutomaton bot) {
        return LogisticsEquipmentRestock.isArmorForSlot(stack, slot, bot);
    }
    static boolean isWithinChestReach(double botX, double botY, double botZ, @Nullable World world, BlockPos chestPos) {
        return LogisticsChestHelper.isWithinChestReach(botX, botY, botZ, world, chestPos);
    }
    static boolean isWithinOneBlockEdge(double botX, double botY, double botZ, BlockPos blockPos) {
        return LogisticsChestHelper.isWithinOneBlockEdge(botX, botY, botZ, blockPos);
    }
    @Nullable public static IItemHandler resolveItemHandler(World world, BlockPos pos) {
        return LogisticsChestHelper.resolveItemHandler(world, pos, true);
    }
    @Nullable public static IItemHandler resolveItemHandler(World world, BlockPos pos, boolean forInsert) {
        return LogisticsChestHelper.resolveItemHandler(world, pos, forInsert);
    }
    @Nullable public static IItemHandler resolveItemHandler(TileEntity te) {
        return LogisticsChestHelper.resolveItemHandler(te, true);
    }
    @Nullable public static IItemHandler resolveItemHandler(TileEntity te, boolean forInsert) {
        return LogisticsChestHelper.resolveItemHandler(te, forInsert);
    }
}
