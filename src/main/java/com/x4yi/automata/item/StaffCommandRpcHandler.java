package com.x4yi.automata.item;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.x4yi.x4ui.common.network.ActionGuard;
import com.x4yi.x4ui.common.network.RpcResult;
import com.x4yi.x4ui.common.network.UINetwork;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.ai.AutomatonRecallController;
import com.x4yi.automata.ai.TaskCompletionBehavior;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.gui.AutomatonGuiHandler;
import com.x4yi.automata.gui.ContainerAutomaStaff;

public final class StaffCommandRpcHandler {

    private static final int MAX_PLAYER_INV_SLOT = 35;
    private static final double DIRECT_OPEN_MAX_DIST_SQ = 16384.0D;

    private StaffCommandRpcHandler() {}

    public static void register() {
        UINetwork.registerActionHandler(
                "automata:set_staff_mode",
                ActionGuard.require(player -> player != null),
                (player, actionId, data) -> {
                    if (data == null || !data.hasKey("staffMode")) {
                        return;
                    }
                    ItemStack held = player.getHeldItemMainhand();
                    if (!held.isEmpty() && held.getItem() instanceof ItemAutomaStaff) {
                        StaffInstruction.clearActiveInstruction(held);
                        AutomaStaffMode mode = AutomaStaffMode.fromName(data.getString("staffMode"));
                        if (mode != null) {
                            ItemAutomaStaff.setActiveMode(held, mode);
                        }
                    }
                });

        ActionGuard staffContainerGuard = ActionGuard.require(player -> player != null
                && player.openContainer instanceof ContainerAutomaStaff
                && !player.getHeldItemMainhand().isEmpty()
                && player.getHeldItemMainhand().getItem() instanceof ItemAutomaStaff);

        UINetwork.onRpc(
                "automata:staff_get_state",
                staffContainerGuard,
                (player, params) -> RpcResult.ok(buildStaffStateNbt(player, player.getHeldItemMainhand())));

        UINetwork.onRpc(
                "automata:staff_save_instruction",
                staffContainerGuard,
                (player, data) -> handleSaveInstruction(player, data));

        UINetwork.onRpc(
                "automata:staff_save_instructions_from_slots",
                staffContainerGuard,
                (player, data) -> handleSaveFromSlots(player, data));

        UINetwork.onRpc(
                "automata:staff_select_instruction",
                staffContainerGuard,
                (player, data) -> handleSelectInstruction(player, data));

        UINetwork.onRpc(
                "automata:staff_delete_instruction",
                staffContainerGuard,
                (player, data) -> handleDeleteInstruction(player, data));

        UINetwork.onRpc(
                "automata:staff_set_mode",
                staffContainerGuard,
                (player, data) -> handleSetMode(player, data));

        UINetwork.onRpc(
                "automata:staff_quick_action",
                staffContainerGuard,
                (player, data) -> handleQuickAction(player, data));

        UINetwork.onRpc(
                "automata:staff_direct_command",
                staffContainerGuard,
                (player, data) -> handleDirectCommand(player, data));

        UINetwork.registerActionHandler(
                "automata:staff_call_nearby",
                ActionGuard.require(player -> player != null),
                (player, actionId, data) -> {
                    ItemStack held = player.getHeldItemMainhand();
                    if (held.isEmpty() || !(held.getItem() instanceof ItemAutomaStaff)) {
                        return;
                    }
                    boolean releaseOnly = data != null && data.getBoolean("releaseOnly");
                    String squad = data != null ? data.getString("squad") : "";
                    StaffInstruction callInstr = new StaffInstruction(
                            1, StaffInstruction.Type.CALL_NEARBY, ItemStack.EMPTY, 0, true, false, squad);
                    StaffInstructionExecutor.executeCallNearby(player, callInstr, releaseOnly);
                });
    }

    private static RpcResult handleSaveInstruction(EntityPlayerMP player, NBTTagCompound data) {
        if (data == null || !data.hasKey("type")) {
            return RpcResult.error("invalid_type", "Missing instruction type");
        }
        ItemStack held = player.getHeldItemMainhand();
        StaffInstruction.Type type = StaffInstruction.Type.fromId(data.getString("type"));
        ItemStack template = ItemStack.EMPTY;
        if (type == StaffInstruction.Type.DELIVER_ITEM) {
            ContainerAutomaStaff staffContainer = (ContainerAutomaStaff) player.openContainer;
            template = staffContainer.getTemplateStack();
            if (template.isEmpty()) {
                return RpcResult.error("no_template", "message.automata.staff_deliver_no_item");
            }
        }
        StaffInstruction.addAndActivate(
                held,
                type,
                template,
                data.getInteger("amount"),
                !data.hasKey("matchMeta") || data.getBoolean("matchMeta"),
                data.getBoolean("dropAll"),
                data.getString("squad"));
        syncHeld(player);
        return RpcResult.ok(buildStaffStateNbt(player, held));
    }

    private static RpcResult handleSaveFromSlots(EntityPlayerMP player, NBTTagCompound data) {
        if (data == null || !data.hasKey("slots")) {
            return RpcResult.error("no_template", "message.automata.staff_deliver_no_item");
        }
        int[] slots = data.getIntArray("slots");
        if (slots.length == 0) {
            return RpcResult.error("no_template", "message.automata.staff_deliver_no_item");
        }
        ItemStack held = player.getHeldItemMainhand();
        int amount = data.getInteger("amount");
        boolean matchMeta = !data.hasKey("matchMeta") || data.getBoolean("matchMeta");
        String squad = data.getString("squad");
        Set<String> seenKeys = new LinkedHashSet<>();
        int added = 0;
        for (int slotIdx : slots) {
            if (slotIdx < 0 || slotIdx > MAX_PLAYER_INV_SLOT) {
                continue;
            }
            ItemStack real = player.inventory.getStackInSlot(slotIdx);
            if (real.isEmpty()) {
                continue;
            }
            Item item = real.getItem();
            String dedupeKey = String.valueOf(Item.getIdFromItem(item)) + ":" + (matchMeta ? real.getMetadata() : "*");
            if (!seenKeys.add(dedupeKey)) {
                continue;
            }
            ItemStack template = real.copy();
            template.setCount(1);
            StaffInstruction.addAndActivate(held, StaffInstruction.Type.DELIVER_ITEM, template, amount, matchMeta, false, squad);
            added++;
            if (added >= StaffInstruction.MAX_INSTRUCTIONS) {
                break;
            }
        }
        if (added == 0) {
            return RpcResult.error("no_template", "message.automata.staff_deliver_no_item");
        }
        syncHeld(player);
        return RpcResult.ok(buildStaffStateNbt(player, held));
    }

    private static RpcResult handleSelectInstruction(EntityPlayerMP player, NBTTagCompound data) {
        if (data == null || !data.hasKey("id")) {
            return RpcResult.error("missing_id", "Missing instruction id");
        }
        ItemStack held = player.getHeldItemMainhand();
        int requestedId = data.getInteger("id");
        boolean exists = false;
        for (StaffInstruction instr : StaffInstruction.loadList(held)) {
            if (instr.getId() == requestedId) {
                exists = true;
                break;
            }
        }
        if (!exists) {
            return RpcResult.error("not_found", "Instruction not found");
        }
        StaffInstruction.setActiveInstructionId(held, requestedId);
        syncHeld(player);
        return RpcResult.ok(buildStaffStateNbt(player, held));
    }

    private static RpcResult handleDeleteInstruction(EntityPlayerMP player, NBTTagCompound data) {
        if (data == null || !data.hasKey("id")) {
            return RpcResult.error("missing_id", "Missing instruction id");
        }
        ItemStack held = player.getHeldItemMainhand();
        StaffInstruction.deleteInstruction(held, data.getInteger("id"));
        syncHeld(player);
        return RpcResult.ok(buildStaffStateNbt(player, held));
    }

    private static RpcResult handleSetMode(EntityPlayerMP player, NBTTagCompound data) {
        if (data == null || !data.hasKey("staffMode")) {
            return RpcResult.error("missing_mode", "Missing staff mode");
        }
        ItemStack held = player.getHeldItemMainhand();
        AutomaStaffMode mode = AutomaStaffMode.fromName(data.getString("staffMode"));
        if (mode == null) {
            return RpcResult.error("invalid_mode", "Unknown staff mode");
        }
        StaffInstruction.clearActiveInstruction(held);
        ItemAutomaStaff.setActiveMode(held, mode);
        syncHeld(player);
        return RpcResult.ok(buildStaffStateNbt(player, held));
    }

    private static RpcResult handleQuickAction(EntityPlayerMP player, NBTTagCompound data) {
        if (data == null || !data.hasKey("op")) {
            return RpcResult.error("missing_op", "Missing op");
        }
        ItemStack held = player.getHeldItemMainhand();
        String op = data.getString("op");
        if ("clear_zone".equals(op)) {
            ItemAutomaStaff.clearZone(held);
        } else if ("unbind_bot".equals(op)) {
            ItemAutomaStaff.unbindAutomaton(held);
        } else {
            return RpcResult.error("invalid_op", "Unknown quick action");
        }
        syncHeld(player);
        return RpcResult.ok(buildStaffStateNbt(player, held));
    }

    private static RpcResult handleDirectCommand(EntityPlayerMP player, NBTTagCompound data) {
        if (data == null || !data.hasKey("op")) {
            return RpcResult.error("missing_op", "Missing op");
        }
        ItemStack held = player.getHeldItemMainhand();
        String op = data.getString("op");
        int entityId = data.getInteger("entityId");
        String squad = data.getString("squad");
        switch (op) {
            case "bind_bot" -> {
                EntityAutomaton bot = findControllableBot(player, entityId);
                if (bot == null) return RpcResult.error("not_found", "Bot not found");
                ItemAutomaStaff.bindAutomaton(held, bot);
            }
            case "open_bot_gui" -> {
                EntityAutomaton bot = findControllableBot(player, entityId);
                if (bot == null || player.getDistanceSq(bot) > DIRECT_OPEN_MAX_DIST_SQ) {
                    return RpcResult.error("not_found", "Bot not reachable");
                }
                player.openGui(AutomataMod.instance, AutomatonGuiHandler.GUI_AUTOMATON, player.world, bot.getEntityId(), 0, 0);
                return RpcResult.ok(new NBTTagCompound());
            }
            case "toggle_follow" -> {
                EntityAutomaton bot = findControllableBot(player, entityId);
                if (bot == null) return RpcResult.error("not_found", "Bot not found");
                TaskCompletionBehavior next = bot.getTaskConfig().getCompletionBehavior() == TaskCompletionBehavior.FOLLOW_OWNER
                        ? TaskCompletionBehavior.STAY_PUT
                        : TaskCompletionBehavior.FOLLOW_OWNER;
                bot.getTaskConfig().setCompletionBehavior(next);
            }
            case "follow_all" -> applyBehaviorToOwned(player, squad, TaskCompletionBehavior.FOLLOW_OWNER);
            case "stay_all" -> applyBehaviorToOwned(player, squad, TaskCompletionBehavior.STAY_PUT);
            case "call_here" -> {
                StaffInstruction callInstr = new StaffInstruction(
                        1, StaffInstruction.Type.CALL_NEARBY, ItemStack.EMPTY, 0, true, false, squad);
                StaffInstructionExecutor.executeCallNearby(player, callInstr, false);
            }
            case "recall" -> {
                EntityAutomaton bot = findControllableBot(player, entityId);
                if (bot != null && player.world instanceof WorldServer ws) {
                    bot.getBrain().getRecallController().startRecall(player.getUniqueID(), ws.getTotalWorldTime());
                } else {
                    StaffInstruction callInstr = new StaffInstruction(
                            1, StaffInstruction.Type.CALL_NEARBY, ItemStack.EMPTY, 0, true, false, squad);
                    StaffInstructionExecutor.executeCallNearby(player, callInstr, false);
                }
            }
            case "drop_loot" -> {
                EntityAutomaton bot = findControllableBot(player, entityId);
                if (bot == null) return RpcResult.error("not_found", "Bot not found");
                StaffInstruction dropInstr = new StaffInstruction(
                        1, StaffInstruction.Type.DROP_LOOT, ItemStack.EMPTY, 0, true, data.getBoolean("dropAll"), squad);
                StaffInstructionExecutor.executeOnBot(player, held, bot, dropInstr);
            }
            default -> {
                return RpcResult.error("invalid_op", "Unknown command");
            }
        }
        syncHeld(player);
        return RpcResult.ok(buildStaffStateNbt(player, held));
    }

    private static void applyBehaviorToOwned(EntityPlayerMP player, String squadFilter, TaskCompletionBehavior behavior) {
        String filter = squadFilter == null ? "" : squadFilter.trim();
        for (EntityAutomaton bot : collectOwnedBots(player)) {
            if (!filter.isEmpty() && !filter.equalsIgnoreCase(bot.getTaskConfig().getSquadChannel())) {
                continue;
            }
            bot.getTaskConfig().setCompletionBehavior(behavior);
        }
    }

    private static EntityAutomaton findControllableBot(EntityPlayerMP player, int entityId) {
        Entity entity = player.world.getEntityByID(entityId);
        if (entity instanceof EntityAutomaton bot && !bot.isDead && ItemAutomaStaff.canControl(player, bot)) {
            return bot;
        }
        return null;
    }

    private static List<EntityAutomaton> collectOwnedBots(EntityPlayerMP player) {
        List<EntityAutomaton> out = new ArrayList<>();
        for (Entity entity : player.world.loadedEntityList) {
            if (entity instanceof EntityAutomaton bot && !bot.isDead && ItemAutomaStaff.canControl(player, bot)) {
                out.add(bot);
            }
        }
        out.sort(Comparator.comparingDouble(player::getDistanceSq));
        return out;
    }

    private static void syncHeld(EntityPlayerMP player) {
        player.inventory.markDirty();
        player.openContainer.detectAndSendChanges();
    }

    public static NBTTagCompound buildStaffStateNbt(EntityPlayerMP player, ItemStack staffStack) {
        NBTTagCompound out = new NBTTagCompound();
        AutomaStaffMode mode = ItemAutomaStaff.getActiveMode(staffStack);
        out.setString("mode", mode != null ? mode.name() : AutomaStaffMode.SELECT_ZONE.name());
        out.setInteger("activeId", StaffInstruction.getActiveInstructionId(staffStack));
        NBTTagList list = new NBTTagList();
        for (StaffInstruction instr : StaffInstruction.loadList(staffStack)) {
            list.appendTag(instr.writeToNBT());
        }
        out.setTag("instructions", list);

        BlockPos p1 = ItemAutomaStaff.getPos1(staffStack);
        BlockPos p2 = ItemAutomaStaff.getPos2(staffStack);
        out.setString("zoneText", formatZone(p1, p2));
        out.setString("chestText", formatPos(ItemAutomaStaff.getSavingChestPos(staffStack))
                + " | " + formatPos(ItemAutomaStaff.getSourceChestPos(staffStack)));

        UUID boundUuid = ItemAutomaStaff.getBoundAutomatonUuid(staffStack);
        int boundId = -1;
        NBTTagList roster = new NBTTagList();
        for (EntityAutomaton bot : collectOwnedBots(player)) {
            boolean isBound = boundUuid != null && boundUuid.equals(bot.getUniqueID());
            if (isBound) {
                boundId = bot.getEntityId();
            }
            NBTTagCompound bt = new NBTTagCompound();
            bt.setInteger("id", bot.getEntityId());
            bt.setString("name", bot.getName());
            bt.setString("job", bot.getTaskConfig().getJobId() != null ? bot.getTaskConfig().getJobId().toString() : "");
            bt.setString("squad", bot.getTaskConfig().getSquadChannel());
            bt.setFloat("hp", bot.getHealth());
            bt.setFloat("maxHp", bot.getMaxHealth());
            bt.setBoolean("downed", bot.isDowned());
            bt.setInteger("dist", (int) Math.round(player.getDistance(bot)));
            bt.setBoolean("follow", bot.getTaskConfig().getCompletionBehavior() == TaskCompletionBehavior.FOLLOW_OWNER);
            bt.setBoolean("bound", isBound);
            roster.appendTag(bt);
        }
        out.setInteger("boundId", boundId);
        out.setTag("roster", roster);
        return out;
    }

    private static String formatZone(BlockPos p1, BlockPos p2) {
        return "A " + formatPos(p1) + " -> B " + formatPos(p2);
    }

    private static String formatPos(BlockPos pos) {
        return pos == null ? "--" : pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }
}
