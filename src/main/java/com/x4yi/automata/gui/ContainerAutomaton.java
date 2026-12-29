
package com.x4yi.automata.gui;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.x4yi.x4ui.common.network.IServerActionHandler;
import com.x4yi.x4ui.common.network.UINetwork;
import com.x4yi.x4ui.common.sync.NetworkSyncHelper;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.inventory.IContainerListener;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.SlotItemHandler;
import net.minecraftforge.items.wrapper.EntityArmorInvWrapper;
import net.minecraftforge.items.wrapper.EntityHandsInvWrapper;

import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.JobDescriptor;
import com.x4yi.automata.ai.AutomatonTaskConfig;
import com.x4yi.automata.ai.LogisticsService;
import com.x4yi.automata.ai.TaskCompletionBehavior;
import com.x4yi.automata.entity.EntityAutomaton;

public class ContainerAutomaton extends Container implements IServerActionHandler {

    public static final int PROP_HEALTH_LOW = 0;
    public static final int PROP_HEALTH_HIGH = 1;
    public static final int PROP_MAX_HEALTH_LOW = 2;
    public static final int PROP_MAX_HEALTH_HIGH = 3;
    public static final int PROP_HUNGER_LOW = 4;
    public static final int PROP_HUNGER_HIGH = 5;
    public static final int PROP_SATURATION_LOW = 6;
    public static final int PROP_SATURATION_HIGH = 7;
    public static final int PROP_LOAD_LOW = 8;
    public static final int PROP_LOAD_HIGH = 9;
    public static final int PROP_JOB_ORDINAL = 10;
    public static final int PROP_DOWNED = 11;
    public static final int PROP_WHITELIST = 12;
    public static final int PROP_SQUAD_COOP = 13;
    public static final int PROP_TERRAIN_MOD = 14;
    public static final int PROP_SLIM = 15;
    public static final int PROP_PARKOUR = 16;
    public static final int PROP_SCAFFOLDING = 17;
    public static final int PROP_FILL_DEPRESSIONS = 18;
    public static final int PROP_RADIUS_LOW = 19;
    public static final int PROP_RADIUS_HIGH = 20;
    public static final int PROP_COMPLETION_ORDINAL = 21;

    private static final EntityEquipmentSlot[] ARMOR_ORDER = {
            EntityEquipmentSlot.HEAD,
            EntityEquipmentSlot.CHEST,
            EntityEquipmentSlot.LEGS,
            EntityEquipmentSlot.FEET
    };
    private static final int[] ARMOR_INDICES = { 3, 2, 1, 0 };

    public static final int ARMOR_SLOT_START = 0;
    public static final int ARMOR_SLOT_COUNT = 4;
    public static final int HANDS_SLOT_START = 4;
    public static final int HANDS_SLOT_END = 6;
    public static final int BACKPACK_SLOT_INDEX = 6;
    public static final int BOT_HOTBAR_START = 7;
    public static final int BOT_HOTBAR_COUNT = 9;
    public static final int BOT_STORAGE_START = 16;
    public static final int BOT_STORAGE_ROWS = 2;
    public static final int BOT_STORAGE_COUNT = 18;
    public static final int PLAYER_INV_START = 34;
    public static final int PLAYER_INV_ROWS = 3;
    public static final int PLAYER_HOTBAR_START = 61;
    public static final int INVENTORY_GRID_COLS = 9;
    private static final int BOT_SLOT_COUNT = 34;
    private static final int TOTAL_SLOT_COUNT = 70;
    public static final int BAUBLE_SLOT_START = TOTAL_SLOT_COUNT;

    private final EntityAutomaton bot;
    private final EntityPlayer player;
    private final int baubleSlotCount;
    private final int backpackSlotStart;
    private final int maxBackpackSlots;

    public ContainerAutomaton(EntityAutomaton bot, EntityPlayer player) {
        this.bot = bot;
        this.player = player;
        this.baubleSlotCount = bot.getInventory().getBaubleSlotCount();
        this.backpackSlotStart = BAUBLE_SLOT_START + this.baubleSlotCount;

        IItemHandlerModifiable armor = new EntityArmorInvWrapper(bot);
        for (int i = 0; i < 4; i++) {
            final EntityEquipmentSlot eqSlot = ARMOR_ORDER[i];
            addSlotToContainer(new SlotItemHandler(armor, ARMOR_INDICES[i], -9999, -9999) {
                @Override
                public boolean isItemValid(@Nonnull ItemStack stack) {
                    return !stack.isEmpty() && stack.getItem().isValidArmor(stack, eqSlot, bot);
                }

                @Override
                public int getSlotStackLimit() {
                    return 1;
                }
            });
        }

        IItemHandlerModifiable hands = new EntityHandsInvWrapper(bot);
        addSlotToContainer(new SlotItemHandler(hands, 0, -9999, -9999) {
            @Override
            public boolean isItemValid(@Nonnull ItemStack stack) {
                return !bot.isEating() && super.isItemValid(stack);
            }

            @Override
            public boolean canTakeStack(EntityPlayer playerIn) {
                return !bot.isEating() && super.canTakeStack(playerIn);
            }

            @Nonnull
            @Override
            public ItemStack decrStackSize(int amount) {
                return bot.isEating() ? ItemStack.EMPTY : super.decrStackSize(amount);
            }
        });
        addSlotToContainer(new SlotItemHandler(hands, 1, -9999, -9999));

        addSlotToContainer(new SlotItemHandler(bot.getInventory().getBackpackSlot(), 0, -9999, -9999));

        IItemHandler mainInv = bot.getInventory().getMainInventory();
        for (int i = 0; i < 27; i++) {
            addSlotToContainer(new SlotItemHandler(mainInv, i, -9999, -9999));
        }

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlotToContainer(new Slot(player.inventory, col + row * 9 + 9, -9999, -9999));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlotToContainer(new Slot(player.inventory, col, -9999, -9999));
        }

        IItemHandlerModifiable baublesInv = bot.getInventory().getBaublesInventory();
        for (int i = 0; i < baubleSlotCount; i++) {
            final int baubleIdx = i;
            addSlotToContainer(new SlotItemHandler(baublesInv, baubleIdx, -9999, -9999) {
                @Override
                public boolean isItemValid(@Nonnull ItemStack stack) {
                    return com.x4yi.automata.compat.BaublesCompat.canEquipInSlot(stack, baubleIdx, bot);
                }

                @Override
                public boolean canTakeStack(EntityPlayer playerIn) {
                    return super.canTakeStack(playerIn)
                            && com.x4yi.automata.compat.BaublesCompat.canUnequipFromSlot(getStack(), baubleIdx, bot);
                }

                @Override
                public int getSlotStackLimit() {
                    return 1;
                }
            });
        }

        this.maxBackpackSlots = Math.max(0, com.x4yi.automata.compat.UsefulBackpacksCompat.getMaxConfiguredBackpackSlots());
        IItemHandlerModifiable activeBackpack = new ActiveBackpackSlotDelegate(bot);
        for (int i = 0; i < maxBackpackSlots; i++) {
            final int backpackIdx = i;
            addSlotToContainer(new SlotItemHandler(activeBackpack, i, -9999, -9999) {
                @Override
                public boolean isItemValid(@Nonnull ItemStack stack) {
                    IItemHandlerModifiable live = bot.getInventory().getBackpackHandler();
                    if (live == null || backpackIdx >= live.getSlots()) {
                        return false;
                    }
                    if (stack == bot.getInventory().getEquippedBackpack()) {
                        return false;
                    }
                    return live.isItemValid(backpackIdx, stack);
                }

                @Override
                public boolean canTakeStack(EntityPlayer playerIn) {
                    IItemHandlerModifiable live = bot.getInventory().getBackpackHandler();
                    return live != null && backpackIdx < live.getSlots() && super.canTakeStack(playerIn);
                }

                @Override
                public void onSlotChanged() {
                    super.onSlotChanged();
                    IItemHandlerModifiable live = bot.getInventory().getBackpackHandler();
                    if (live instanceof com.x4yi.automata.inventory.UsefulBackpackItemHandler ubHandler) {
                        ubHandler.writeToStack();
                    }
                }
            });
        }
    }

    public int getBaubleSlotStart() {
        return BAUBLE_SLOT_START;
    }

    public int getBaubleSlotCount() {
        return baubleSlotCount;
    }

    public String getBaubleSlotTypeName(int baubleIndex) {
        return com.x4yi.automata.compat.BaublesCompat.getSlotTypeName(baubleIndex);
    }

    public int getBackpackSlotStart() {
        return backpackSlotStart;
    }

    public int getMaxBackpackSlots() {
        return maxBackpackSlots;
    }

    private static final class ActiveBackpackSlotDelegate implements IItemHandlerModifiable {
        private final EntityAutomaton bot;

        ActiveBackpackSlotDelegate(EntityAutomaton bot) {
            this.bot = bot;
        }

        @Override
        public int getSlots() {
            IItemHandlerModifiable live = bot.getInventory().getBackpackHandler();
            return live == null ? 0 : live.getSlots();
        }

        @Nonnull
        @Override
        public ItemStack getStackInSlot(int slot) {
            IItemHandlerModifiable live = bot.getInventory().getBackpackHandler();
            if (live == null || slot < 0 || slot >= live.getSlots()) {
                return ItemStack.EMPTY;
            }
            return live.getStackInSlot(slot);
        }

        @Override
        public void setStackInSlot(int slot, @Nonnull ItemStack stack) {
            IItemHandlerModifiable live = bot.getInventory().getBackpackHandler();
            if (live != null && slot >= 0 && slot < live.getSlots()) {
                live.setStackInSlot(slot, stack);
            }
        }

        @Nonnull
        @Override
        public ItemStack insertItem(int slot, @Nonnull ItemStack stack, boolean simulate) {
            IItemHandlerModifiable live = bot.getInventory().getBackpackHandler();
            if (live == null || slot < 0 || slot >= live.getSlots()) {
                return stack;
            }
            return live.insertItem(slot, stack, simulate);
        }

        @Nonnull
        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            IItemHandlerModifiable live = bot.getInventory().getBackpackHandler();
            if (live == null || slot < 0 || slot >= live.getSlots()) {
                return ItemStack.EMPTY;
            }
            return live.extractItem(slot, amount, simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            IItemHandlerModifiable live = bot.getInventory().getBackpackHandler();
            return live == null || slot < 0 || slot >= live.getSlots() ? 0 : live.getSlotLimit(slot);
        }

        @Override
        public boolean isItemValid(int slot, @Nonnull ItemStack stack) {
            IItemHandlerModifiable live = bot.getInventory().getBackpackHandler();
            return live != null && slot >= 0 && slot < live.getSlots() && live.isItemValid(slot, stack);
        }
    }

    public EntityAutomaton getBot() {
        return bot;
    }

    public EntityPlayer getPlayer() {
        return player;
    }

    @Nonnull
    @Override
    public ItemStack slotClick(int slotId, int dragType, net.minecraft.inventory.ClickType clickTypeIn, EntityPlayer playerIn) {
        if (slotId == 4 && bot.isEating()) {
            return ItemStack.EMPTY;
        }
        return super.slotClick(slotId, dragType, clickTypeIn, playerIn);
    }

    @Override
    public boolean canInteractWith(@Nonnull EntityPlayer playerIn) {
        return !bot.isDead
                && bot.world == playerIn.world
                && playerIn.getDistanceSq(bot) <= 144.0D
                && (bot.isOwnedBy(playerIn) || playerIn.canUseCommand(2, ""));
    }

    private float cachedLoadRatio;
    private int syncTickCounter;
    private final int[] lastSentProperties = new int[22];
    private boolean propertiesInitialized;

    @Override
    public void addListener(@Nonnull IContainerListener listener) {
        super.addListener(listener);
        this.propertiesInitialized = false;
    }

    private void syncIntProperty(int propId, int value) {
        if (propertiesInitialized && lastSentProperties[propId] == value) {
            return;
        }
        lastSentProperties[propId] = value;
        for (IContainerListener listener : listeners) {
            listener.sendWindowProperty(this, propId, value);
        }
    }

    private void syncFloatProperty(int lowId, int highId, float value) {
        int bits = Float.floatToRawIntBits(value);
        int low = bits & 0xFFFF;
        int high = (bits >>> 16) & 0xFFFF;
        if (propertiesInitialized && lastSentProperties[lowId] == low && lastSentProperties[highId] == high) {
            return;
        }
        lastSentProperties[lowId] = low;
        lastSentProperties[highId] = high;
        for (IContainerListener listener : listeners) {
            NetworkSyncHelper.sendFloat32Property(listener, this, lowId, highId, value);
        }
    }

    @Override
    public void detectAndSendChanges() {
        super.detectAndSendChanges();
        AutomatonTaskConfig cfg = bot.getTaskConfig();
        if (syncTickCounter++ % 5 == 0) {
            cachedLoadRatio = LogisticsService.getInventoryOccupancyRatio(bot.getInventory().getMainInventory());
        }
        syncFloatProperty(PROP_HEALTH_LOW, PROP_HEALTH_HIGH, bot.getHealth());
        syncFloatProperty(PROP_MAX_HEALTH_LOW, PROP_MAX_HEALTH_HIGH, bot.getMaxHealth());
        syncFloatProperty(PROP_HUNGER_LOW, PROP_HUNGER_HIGH, bot.getHunger());
        syncFloatProperty(PROP_SATURATION_LOW, PROP_SATURATION_HIGH, bot.getSaturation());
        syncFloatProperty(PROP_LOAD_LOW, PROP_LOAD_HIGH, cachedLoadRatio);
        syncIntProperty(PROP_JOB_ORDINAL, Math.max(0, AutomataAPI.getJobRegistry().indexOf(cfg.getJobId())));
        syncIntProperty(PROP_DOWNED, bot.isDowned() ? 1 : 0);
        syncIntProperty(PROP_WHITELIST, cfg.isWhitelistMode() ? 1 : 0);
        syncIntProperty(PROP_SQUAD_COOP, cfg.isSquadCooperation() ? 1 : 0);
        syncIntProperty(PROP_TERRAIN_MOD, cfg.isAllowBreakThrough() ? 1 : 0);
        syncIntProperty(PROP_SLIM, bot.isSlimModel() ? 1 : 0);
        syncIntProperty(PROP_PARKOUR, cfg.isAllowParkour() ? 1 : 0);
        syncIntProperty(PROP_SCAFFOLDING, cfg.isAllowScaffolding() ? 1 : 0);
        syncIntProperty(PROP_FILL_DEPRESSIONS, cfg.isFillDepressions() ? 1 : 0);
        syncFloatProperty(PROP_RADIUS_LOW, PROP_RADIUS_HIGH, (float) cfg.getCombatRadius());
        syncIntProperty(PROP_COMPLETION_ORDINAL, cfg.getCompletionBehavior().ordinal());
        propertiesInitialized = true;
    }

    @Nonnull
    @Override
    public ItemStack transferStackInSlot(@Nonnull EntityPlayer playerIn, int index) {
        Slot slot = inventorySlots.get(index);
        if (slot == null || !slot.getHasStack()) {
            return ItemStack.EMPTY;
        }
        ItemStack current = slot.getStack();
        ItemStack copy = current.copy();
        if (maxBackpackSlots > 0 && index >= backpackSlotStart) {
            if (!mergeItemStack(current, BOT_SLOT_COUNT, TOTAL_SLOT_COUNT, true)) {
                return ItemStack.EMPTY;
            }
        } else if (baubleSlotCount > 0 && index >= BAUBLE_SLOT_START) {
            if (!slot.canTakeStack(playerIn) || !mergeItemStack(current, BOT_SLOT_COUNT, TOTAL_SLOT_COUNT, true)) {
                return ItemStack.EMPTY;
            }
        } else if (index < BOT_SLOT_COUNT) {
            if (index == 4 && bot.isEating()) {
                return ItemStack.EMPTY;
            }
            if (!mergeItemStack(current, BOT_SLOT_COUNT, TOTAL_SLOT_COUNT, true)) {
                return ItemStack.EMPTY;
            }
        } else {
            IItemHandlerModifiable live = bot.getInventory().getBackpackHandler();
            int activeBpSlots = live == null ? 0 : Math.min(maxBackpackSlots, live.getSlots());
            boolean merged = mergeItemStack(current, 0, 4, false)
                    || mergeItemStack(current, 6, 7, false)
                    || (baubleSlotCount > 0
                            && mergeItemStack(current, BAUBLE_SLOT_START, BAUBLE_SLOT_START + baubleSlotCount, false))
                    || mergeItemStack(current, 7, BOT_SLOT_COUNT, false)
                    || (activeBpSlots > 0
                            && mergeItemStack(current, backpackSlotStart, backpackSlotStart + activeBpSlots, false))
                    || mergeItemStack(current, 5, 6, false)
                    || (!bot.isEating() && mergeItemStack(current, 4, 5, false));
            if (!merged) {
                return ItemStack.EMPTY;
            }
        }
        if (current.isEmpty()) {
            slot.putStack(ItemStack.EMPTY);
        } else {
            slot.onSlotChanged();
        }
        return copy;
    }

    @Override
    public void onAction(EntityPlayerMP sender, String actionId, @Nullable NBTTagCompound data) {
        if (!canInteractWith(sender)) {
            return;
        }
        AutomatonTaskConfig cfg = bot.getTaskConfig();
        NBTTagCompound payload = data != null ? data : new NBTTagCompound();
        switch (actionId) {
            case "automata:set_job":
                JobDescriptor selectedJob = null;
                if (payload.hasKey("jobId")) {
                    selectedJob = AutomataAPI.getJob(new net.minecraft.util.ResourceLocation(payload.getString("jobId")));
                } else {
                    selectedJob = AutomataAPI.getJobRegistry().getByIndex(payload.getInteger("ordinal"));
                }
                if (selectedJob != null) {
                    cfg.setJobId(selectedJob.getId());
                    UINetwork.sendToast(
                            sender,
                            "Automata",
                            "Job: " + net.minecraft.util.text.translation.I18n.translateToLocal(selectedJob.getTitleKey()),
                            2.0F);
                }
                break;
            case "automata:set_pos1_here":
                if (!com.x4yi.automata.ai.jobs.MineJob.rejectAreaIfMiner(sender, bot)) {
                    cfg.setPos1(sender.getPosition());
                }
                break;
            case "automata:set_pos2_here":
                if (!com.x4yi.automata.ai.jobs.MineJob.rejectAreaIfMiner(sender, bot)) {
                    cfg.setPos2(sender.getPosition());
                }
                break;
            case "automata:clear_zone":
                cfg.setPos1(null);
                cfg.setPos2(null);
                break;
            case "automata:set_chest":
                BlockPos targetChest = resolveTargetBlock(sender);
                if (com.x4yi.automata.ai.LogisticsService.resolveItemHandler(sender.world, targetChest) == null) {
                    UINetwork.sendToast(
                            sender,
                            "Automata",
                            net.minecraft.util.text.translation.I18n.translateToLocal("message.automata.not_a_chest"),
                            2.0F);
                    break;
                }
                applyChestTarget(cfg, payload.getString("chest"), targetChest);
                UINetwork.sendToast(
                        sender,
                        "Automata",
                        net.minecraft.util.text.translation.I18n.translateToLocalFormatted(
                                "message.automata.toast.chest_updated",
                                payload.getString("chest")),
                        1.8F);
                break;
            case "automata:clear_chest":
                applyChestTarget(cfg, payload.getString("chest"), null);
                break;
            case "automata:set_deposit_here":
                BlockPos depositTarget = resolveTargetBlock(sender);
                if (com.x4yi.automata.ai.LogisticsService.resolveItemHandler(sender.world, depositTarget) != null) {
                    cfg.setDepositChest(depositTarget);
                } else {
                    UINetwork.sendToast(
                            sender,
                            "Automata",
                            net.minecraft.util.text.translation.I18n.translateToLocal("message.automata.not_a_chest"),
                            2.0F);
                }
                break;
            case "automata:clear_deposit":
                cfg.setDepositChest(null);
                break;
            case "automata:set_source_here":
                BlockPos sourceTarget = resolveTargetBlock(sender);
                if (com.x4yi.automata.ai.LogisticsService.resolveItemHandler(sender.world, sourceTarget) != null) {
                    cfg.setSourceChest(sourceTarget);
                } else {
                    UINetwork.sendToast(
                            sender,
                            "Automata",
                            net.minecraft.util.text.translation.I18n.translateToLocal("message.automata.not_a_chest"),
                            2.0F);
                }
                break;
            case "automata:clear_source":
                cfg.setSourceChest(null);
                break;
            case "automata:toggle_whitelist":
                cfg.setWhitelistMode(!cfg.isWhitelistMode());
                break;
            case "automata:toggle_filter_entity":
                cfg.toggleEntityFilterId(payload.getString("entityId"));
                break;
            case "automata:clear_filters":
                cfg.getEntityFilterIds().clear();
                UINetwork.sendToast(
                        sender,
                        "Automata",
                        net.minecraft.util.text.translation.I18n.translateToLocal("message.automata.toast.filters_cleared"),
                        1.8F);
                break;
            case "automata:toggle_squad":
                cfg.setSquadCooperation(!cfg.isSquadCooperation());
                break;
            case "automata:set_squad_channel":
                cfg.setSquadChannel(payload.getString("channel"));
                UINetwork.sendToast(
                        sender,
                        "Automata",
                        net.minecraft.util.text.translation.I18n.translateToLocal("message.automata.toast.squad_updated"),
                        1.8F);
                break;
            case "automata:toggle_terrain":
                cfg.setAllowBreakThrough(!cfg.isAllowBreakThrough());
                break;
            case "automata:toggle_parkour":
                cfg.setAllowParkour(!cfg.isAllowParkour());
                break;
            case "automata:toggle_scaffolding":
                cfg.setAllowScaffolding(!cfg.isAllowScaffolding());
                break;
            case "automata:toggle_fill_depressions":
                cfg.setFillDepressions(!cfg.isFillDepressions());
                break;
            case "automata:set_skin":
                String rawSkin = payload.getString("skin").trim();
                bot.setSkinName(rawSkin.length() > 64 ? rawSkin.substring(0, 64) : rawSkin);
                UINetwork.sendToast(
                        sender,
                        "Automata",
                        net.minecraft.util.text.translation.I18n.translateToLocal("message.automata.toast.skin_updated"),
                        1.8F);
                break;
            case "automata:set_name":
                bot.setAutomatonName(payload.getString("name"));
                String updatedName = bot.getCustomNameTag();
                UINetwork.sendToast(
                        sender,
                        "Automata",
                        updatedName.isEmpty()
                                ? net.minecraft.util.text.translation.I18n.translateToLocal("message.automata.toast.name_cleared")
                                : net.minecraft.util.text.translation.I18n.translateToLocalFormatted(
                                        "message.automata.toast.name_updated",
                                        updatedName),
                        1.8F);
                break;
            case "automata:toggle_slim":
                bot.setSlimModel(!bot.isSlimModel());
                break;
            case "automata:set_radius":
                cfg.setCombatRadius(payload.getDouble("radius"));
                break;
            case "automata:cycle_completion":
                TaskCompletionBehavior[] behaviors = TaskCompletionBehavior.values();
                int nextIdx = (cfg.getCompletionBehavior().ordinal() + 1) % behaviors.length;
                cfg.setCompletionBehavior(behaviors[nextIdx]);
                UINetwork.sendToast(
                        sender,
                        "Automata",
                        net.minecraft.util.text.translation.I18n.translateToLocalFormatted(
                                "message.automata.toast.on_finish",
                                behaviors[nextIdx].getDisplayName()),
                        1.8F);
                break;
            case "automata:backpack_extract":
                IItemHandlerModifiable bp = bot.getInventory().getBackpackHandler();
                int slotIdx = payload.getInteger("slot");
                if (bp != null && slotIdx >= 0 && slotIdx < bp.getSlots()) {
                    ItemStack extracted = bp.extractItem(slotIdx, 64, false);
                    if (!extracted.isEmpty() && !sender.inventory.addItemStackToInventory(extracted)) {
                        sender.dropItem(extracted, false);
                    }
                }
                break;
            default:
                return;
        }
        detectAndSendChanges();
    }

    private static BlockPos resolveTargetBlock(EntityPlayerMP sender) {
        Vec3d eyes = sender.getPositionEyes(1.0F);
        Vec3d look = sender.getLookVec();
        Vec3d end = eyes.add(look.x * 6.0D, look.y * 6.0D, look.z * 6.0D);
        RayTraceResult hit = sender.world.rayTraceBlocks(eyes, end, false, true, false);
        if (hit != null && hit.typeOfHit == RayTraceResult.Type.BLOCK && hit.getBlockPos() != null) {
            return hit.getBlockPos();
        }
        return sender.getPosition().down();
    }

    private static void applyChestTarget(AutomatonTaskConfig cfg, String chestType, @Nullable BlockPos pos) {
        switch (chestType) {
            case "source":
                cfg.setSourceChest(pos);
                break;
            case "deposit":
            case "saving":
                cfg.setSavingChest(pos);
                break;
            default:
                break;
        }
    }

    public static NBTTagCompound buildSnapshot(EntityAutomaton bot) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag("TaskConfig", bot.getTaskConfig().serializeNBT());
        tag.setString("SkinName", bot.getSkinName());
        tag.setString("AutomatonName", bot.getCustomNameTag());
        tag.setBoolean("SlimModel", bot.isSlimModel());
        tag.setBoolean("Downed", bot.isDowned());
        tag.setFloat("Health", bot.getHealth());
        tag.setFloat("MaxHealth", bot.getMaxHealth());
        tag.setFloat("Hunger", bot.getHunger());
        tag.setFloat("Saturation", bot.getSaturation());
        tag.setFloat("LoadRatio", LogisticsService.getInventoryOccupancyRatio(bot.getInventory().getMainInventory()));
        tag.setInteger("ChunkTickets", bot.getBrain().getContext().getWorld().getPersistentChunks().size());
        tag.setInteger("MaxPathfindingThreads", com.x4yi.automata.config.AutomataConfig.maxPathfindingThreads);
        tag.setBoolean("HasPath", !bot.getNavigator().noPath());
        bot.getBrain().getContext().getDecisionTrace().writeToNbt(tag, "DecisionTrace", 12);

        ItemStack backpackStack = bot.getInventory().getBackpackSlot().getStackInSlot(0);
        if (!backpackStack.isEmpty()) {
            tag.setString("BackpackName", backpackStack.getDisplayName());
            IItemHandlerModifiable backpackHandler = bot.getInventory().getBackpackHandler();
            if (backpackHandler != null) {
                int used = 0;
                int total = backpackHandler.getSlots();
                NBTTagList bpItems = new NBTTagList();
                for (int i = 0; i < total; i++) {
                    ItemStack bpStack = backpackHandler.getStackInSlot(i);
                    if (!bpStack.isEmpty()) {
                        used++;
                        NBTTagCompound itemTag = new NBTTagCompound();
                        itemTag.setInteger("Slot", i);
                        itemTag.setString("Name", bpStack.getDisplayName());
                        itemTag.setInteger("Count", bpStack.getCount());
                        bpItems.appendTag(itemTag);
                    }
                }
                tag.setInteger("BackpackUsed", used);
                tag.setInteger("BackpackTotal", total);
                tag.setTag("BackpackItems", bpItems);
            }
        }

        NBTTagList squadList = new NBTTagList();
        UUID owner = bot.getOwnerUuid();
        String channel = bot.getTaskConfig().getSquadChannel();
        List<EntityAutomaton> nearby = bot.world.getEntitiesWithinAABB(
                EntityAutomaton.class,
                bot.getEntityBoundingBox().grow(96.0D));
        for (EntityAutomaton other : nearby) {
            if (other == bot || other.isDead) {
                continue;
            }
            boolean sameOwner = owner != null && owner.equals(other.getOwnerUuid());
            boolean sameChannel = !channel.isEmpty() && channel.equals(other.getTaskConfig().getSquadChannel());
            if (!sameOwner && !sameChannel) {
                continue;
            }
            NBTTagCompound mate = new NBTTagCompound();
            mate.setInteger("EntityId", other.getEntityId());
            mate.setString("Name", other.getName());
            mate.setString("Job", other.getTaskConfig().getJobId().toString());
            mate.setFloat("Health", other.getHealth());
            mate.setFloat("MaxHealth", other.getMaxHealth());
            mate.setBoolean("Downed", other.isDowned());
            mate.setDouble("Distance", bot.getDistance(other));
            squadList.appendTag(mate);
        }
        tag.setTag("Squadmates", squadList);
        return tag;
    }
}
