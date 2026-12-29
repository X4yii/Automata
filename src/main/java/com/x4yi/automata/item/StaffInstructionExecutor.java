package com.x4yi.automata.item;

import java.util.List;
import java.util.UUID;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.WorldServer;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

import com.x4yi.automata.ai.AutomatonRecallController;
import com.x4yi.automata.ai.AutomatonTaskConfig;
import com.x4yi.automata.ai.BotInventoryPolicy;
import com.x4yi.automata.ai.jobs.MineJob;
import com.x4yi.automata.ai.jobs.TunnelJob;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.entity.EntityAutomaton;

public final class StaffInstructionExecutor {

    private StaffInstructionExecutor() {}

    public static boolean executeOnBot(
            EntityPlayer player,
            ItemStack staffStack,
            EntityAutomaton bot,
            StaffInstruction instruction) {
        if (player == null || bot == null || instruction == null || player.world.isRemote) {
            return false;
        }
        if (!bot.isOwnedBy(player) && !player.canUseCommand(2, "")) {
            return false;
        }
        return switch (instruction.getType()) {
            case DELIVER_ITEM -> executeDeliverItem(player, bot, instruction);
            case DROP_LOOT -> executeDropLoot(player, bot, instruction);
            case CALL_NEARBY -> executeCallNearby(player, instruction, player.isSneaking());
            case MINE_VEIN, STRIP_MINE -> bindMinerForVein(player, staffStack, bot);
        };
    }

    public static boolean executeOnBlock(
            EntityPlayer player,
            ItemStack staffStack,
            WorldServer world,
            BlockPos pos,
            StaffInstruction instruction) {
        return executeOnBlock(player, staffStack, world, pos, null, instruction);
    }

    public static boolean executeOnBlock(
            EntityPlayer player,
            ItemStack staffStack,
            WorldServer world,
            BlockPos pos,
            @javax.annotation.Nullable EnumFacing clickedFace,
            StaffInstruction instruction) {
        if (instruction == null || player == null || world == null || pos == null) {
            return false;
        }
        if (instruction.getType() == StaffInstruction.Type.CALL_NEARBY) {
            return executeCallNearby(player, instruction, player.isSneaking());
        }
        if (instruction.getType() == StaffInstruction.Type.STRIP_MINE) {
            EntityAutomaton bound = ItemAutomaStaff.resolveBoundAutomaton(world, staffStack);
            if (bound == null || bound.isDead || bound.isDowned()
                    || (!bound.isOwnedBy(player) && !player.canUseCommand(2, ""))) {
                player.sendStatusMessage(new TextComponentTranslation("message.automata.staff_miner_bind_first"), true);
                return false;
            }
            EnumFacing direction = clickedFace != null && clickedFace.getAxis().isHorizontal()
                    ? clickedFace.getOpposite()
                    : player.getHorizontalFacing();
            int requested = instruction.getAmount() > 0
                    ? instruction.getAmount()
                    : com.x4yi.automata.ai.jobs.TunnelPlan.DEFAULT_LENGTH;
            int actualLength = TunnelJob.commandTunnel(bound, pos, direction, requested);
            if (actualLength > 0) {
                bound.getTaskConfig().setJobId(AutomatonBuiltInJobs.TUNNEL);
                player.sendStatusMessage(
                        new TextComponentTranslation("message.automata.staff_tunnel_started", actualLength, direction.getName()),
                        true);
                return true;
            }
            return false;
        }
        if (instruction.getType() == StaffInstruction.Type.MINE_VEIN) {
            EntityAutomaton bound = ItemAutomaStaff.resolveBoundAutomaton(world, staffStack);
            if (bound == null || bound.isDead || bound.isDowned()
                    || (!bound.isOwnedBy(player) && !player.canUseCommand(2, ""))) {
                player.sendStatusMessage(new TextComponentTranslation("message.automata.staff_miner_bind_first"), true);
                return false;
            }
            int veinSize = MineJob.commandVein(bound, world, pos);
            if (veinSize > 0) {
                if (!AutomatonBuiltInJobs.MINE.equals(bound.getTaskConfig().getJobId())) {
                    bound.getTaskConfig().setJobId(AutomatonBuiltInJobs.MINE);
                }
                player.sendStatusMessage(new TextComponentTranslation("message.automata.staff_miner_vein", veinSize), true);
                return true;
            }
            player.sendStatusMessage(new TextComponentTranslation("message.automata.staff_miner_not_ore"), true);
            return false;
        }
        return false;
    }

    public static boolean executeDeliverItem(
            EntityPlayer player,
            EntityAutomaton bot,
            StaffInstruction instruction) {
        ItemStack template = instruction.getTemplateItem();
        if (template.isEmpty()) {
            player.sendStatusMessage(new TextComponentTranslation("message.automata.staff_deliver_no_item"), true);
            return false;
        }
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        int remaining = instruction.getAmount() <= StaffInstruction.AMOUNT_ALL
                ? Integer.MAX_VALUE
                : instruction.getAmount();
        int delivered = 0;
        for (int i = 0; i < inv.getSlots() && remaining > 0; i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (!instruction.matchesItemStack(stack)) {
                continue;
            }
            int take = Math.min(stack.getCount(), remaining);
            ItemStack extracted = inv.extractItem(i, take, false);
            if (!extracted.isEmpty()) {
                delivered += extracted.getCount();
                remaining -= extracted.getCount();
                ItemHandlerHelper.giveItemToPlayer(player, extracted);
            }
        }
        if (delivered > 0) {
            player.sendStatusMessage(
                    new TextComponentTranslation(
                            "message.automata.staff_delivered_items",
                            bot.getDisplayName(),
                            delivered,
                            template.getDisplayName()),
                    true);
            return true;
        }
        player.sendStatusMessage(
                new TextComponentTranslation(
                        "message.automata.staff_deliver_none",
                        bot.getDisplayName(),
                        template.getDisplayName()),
                true);
        return false;
    }

    public static boolean executeDropLoot(
            EntityPlayer player,
            EntityAutomaton bot,
            StaffInstruction instruction) {
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        AutomatonTaskConfig cfg = bot.getTaskConfig();
        boolean dropAll = instruction.isDropAllExceptEquipped();
        int totalDropped = 0;
        int reservedFood = 0;
        boolean keptWater = bot.getHeldItemMainhand().getItem() == net.minecraft.init.Items.WATER_BUCKET
                || bot.getHeldItemOffhand().getItem() == net.minecraft.init.Items.WATER_BUCKET;
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (stack.isEmpty()) {
                continue;
            }
            if (!dropAll) {
                boolean isFood = com.x4yi.automata.inventory.AutomatonInventory.scoreFood(stack) > 0.0F;
                boolean isWater = stack.getItem() == net.minecraft.init.Items.WATER_BUCKET;
                boolean keep = BotInventoryPolicy.shouldKeepItem(
                        stack,
                        cfg.getJobId(),
                        cfg.isAllowScaffolding(),
                        isFood && reservedFood < 16,
                        false,
                        isWater && !keptWater);
                if (isFood) {
                    reservedFood += stack.getCount();
                }
                if (isWater && !keptWater) {
                    keptWater = true;
                }
                if (keep) {
                    continue;
                }
            }
            ItemStack extracted = inv.extractItem(i, stack.getCount(), false);
            if (!extracted.isEmpty()) {
                totalDropped += extracted.getCount();
                ItemHandlerHelper.giveItemToPlayer(player, extracted);
            }
        }
        player.sendStatusMessage(
                new TextComponentTranslation(
                        totalDropped > 0 ? "message.automata.staff_dropped_loot" : "message.automata.staff_drop_empty",
                        bot.getDisplayName(),
                        totalDropped),
                true);
        return totalDropped > 0;
    }

    public static boolean executeCallNearby(
            EntityPlayer player,
            StaffInstruction instruction,
            boolean releaseOnly) {
        if (!(player instanceof EntityPlayerMP) || player.world.isRemote) {
            return false;
        }
        UUID playerUuid = player.getUniqueID();
        String squadFilter = instruction.getSquadFilter();
        double maxDistSqXZ = AutomatonRecallController.CALL_RADIUS_XZ * AutomatonRecallController.CALL_RADIUS_XZ;
        long now = player.world.getTotalWorldTime();
        int affected = 0;
        List<Entity> loaded = player.world.loadedEntityList;
        for (int i = 0; i < loaded.size(); i++) {
            Entity entity = loaded.get(i);
            if (!(entity instanceof EntityAutomaton bot)
                    || bot.isDead
                    || bot.isDowned()
                    || !playerUuid.equals(bot.getOwnerUuid())) {
                continue;
            }
            if (!squadFilter.isEmpty()) {
                String botChannel = bot.getTaskConfig().getSquadChannel();
                if (botChannel == null || !squadFilter.equalsIgnoreCase(botChannel.trim())) {
                    continue;
                }
            }
            double dx = bot.posX - player.posX;
            double dz = bot.posZ - player.posZ;
            if ((dx * dx + dz * dz) > maxDistSqXZ) {
                continue;
            }
            if (releaseOnly) {
                if (bot.getBrain().getRecallController().isActive()) {
                    bot.getBrain().getRecallController().cancel();
                    affected++;
                }
            } else {
                bot.getBrain().getRecallController().startRecall(playerUuid, now);
                affected++;
            }
        }
        String key = releaseOnly
                ? "message.automata.staff_call_released"
                : (affected > 0 ? "message.automata.staff_call_sent" : "message.automata.staff_call_none");
        player.sendStatusMessage(new TextComponentTranslation(key, affected), true);
        return affected > 0;
    }

    private static boolean bindMinerForVein(EntityPlayer player, ItemStack staffStack, EntityAutomaton bot) {
        ItemAutomaStaff.bindAutomaton(staffStack, bot);
        player.sendStatusMessage(new TextComponentTranslation("message.automata.staff_miner_bound"), true);
        return true;
    }
}
