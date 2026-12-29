package com.x4yi.automata.ai;

import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

import com.x4yi.automata.compat.ModCompatBridge;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.world.OwnerCapabilityRegistry;

public final class OffhandPolicy {

    public enum DesiredOffhand {
        EMPTY_TWO_HANDED,
        TOTEM,
        SHIELD,
        TORCH,
        KEEP_CURRENT
    }

    public static final long COMBAT_TO_TORCH_HYSTERESIS_TICKS = 60L;
    public static final int MIN_OFFHAND_TORCH_LIGHT_VALUE = 8;
    public static final float LOW_HP_TOTEM_RATIO = 0.40F;

    private OffhandPolicy() {}

    public static DesiredOffhand evaluateDesired(
            boolean twoHandedMainhand,
            boolean inCombatOrHysteresis,
            boolean hasShield,
            boolean hasTotemInOffhand,
            boolean torchEnabledForOwner,
            boolean hasTorch) {
        return evaluateDesired(
                twoHandedMainhand,
                inCombatOrHysteresis,
                false,
                hasShield,
                hasTotemInOffhand,
                false,
                false,
                torchEnabledForOwner,
                hasTorch);
    }

    public static DesiredOffhand evaluateDesired(
            boolean twoHandedMainhand,
            boolean inCombatOrHysteresis,
            boolean lowHealthForTotem,
            boolean hasShield,
            boolean hasTotemInOffhand,
            boolean hasTotemInInventory,
            boolean offhandEmpty,
            boolean torchEnabledForOwner,
            boolean hasTorch) {
        if (twoHandedMainhand) {
            return DesiredOffhand.EMPTY_TWO_HANDED;
        }
        if (lowHealthForTotem && hasTotemInInventory && !hasTotemInOffhand) {
            return DesiredOffhand.TOTEM;
        }
        if (inCombatOrHysteresis) {
            if (hasTotemInOffhand && lowHealthForTotem) {
                return DesiredOffhand.KEEP_CURRENT;
            }
            if (hasShield) {
                return DesiredOffhand.SHIELD;
            }
            if (hasTotemInOffhand) {
                return DesiredOffhand.KEEP_CURRENT;
            }
            return offhandEmpty && hasTotemInInventory ? DesiredOffhand.TOTEM : DesiredOffhand.KEEP_CURRENT;
        }
        if (hasTotemInOffhand) {
            return DesiredOffhand.KEEP_CURRENT;
        }
        if (torchEnabledForOwner && hasTorch) {
            return DesiredOffhand.TORCH;
        }
        if (offhandEmpty) {
            if (hasTotemInInventory) {
                return DesiredOffhand.TOTEM;
            }
            if (hasShield) {
                return DesiredOffhand.SHIELD;
            }
        }
        return DesiredOffhand.KEEP_CURRENT;
    }

    public static void noteCombatThreat(EntityAutomaton bot, long worldTime) {
        bot.setLastOffhandThreatTick(worldTime);
    }

    public static boolean isInCombatOrHysteresis(EntityAutomaton bot, boolean activeThreat, long worldTime) {
        if (activeThreat) {
            bot.setLastOffhandThreatTick(worldTime);
            return true;
        }
        long last = bot.getLastOffhandThreatTick();
        if (last == Long.MIN_VALUE) {
            return false;
        }
        if (worldTime < last) {
            bot.resetLastOffhandThreatTick();
            return false;
        }
        return (worldTime - last) < COMBAT_TO_TORCH_HYSTERESIS_TICKS;
    }

    public static void clearBotState(EntityAutomaton bot) {
        bot.resetLastOffhandThreatTick();
    }

    public static void applyOffhand(EntityAutomaton bot, boolean activeThreat, long worldTime) {
        boolean twoHanded = ModCompatBridge.isTwoHandedWeapon(bot.getHeldItemMainhand());
        boolean inCombat = isInCombatOrHysteresis(bot, activeThreat, worldTime);
        boolean lowHp = bot.getHealthRatio() <= LOW_HP_TOTEM_RATIO;
        if (bot.isHandActive() && bot.getActiveHand() == EnumHand.OFF_HAND && !lowHp && !twoHanded) {
            return;
        }
        ItemStack currentOff = bot.getHeldItemOffhand();
        boolean hasTotemOff = !currentOff.isEmpty() && currentOff.getItem() == Items.TOTEM_OF_UNDYING;
        boolean torchForOwner = AutomataConfig.preferTorchOffhandForDynamicLightOwners
                && OwnerCapabilityRegistry.hasDynamicLights(bot.getOwnerUuid());

        boolean holdingSafeShield = EquipmentSelector.isShieldItem(currentOff)
                && EquipmentSelector.hasSafeDurability(currentOff);
        int shieldSlot = holdingSafeShield ? -2 : findShieldSlot(bot);
        int totemSlot = hasTotemOff ? -2 : findTotemSlot(bot);
        int torchSlot = isTorchItem(currentOff) ? -2 : (torchForOwner ? findTorchSlot(bot) : -1);

        DesiredOffhand desired = evaluateDesired(
                twoHanded,
                inCombat,
                lowHp,
                shieldSlot != -1,
                hasTotemOff,
                totemSlot >= 0,
                currentOff.isEmpty(),
                torchForOwner,
                torchSlot != -1);

        switch (desired) {
            case EMPTY_TWO_HANDED:
                unequipOffhand(bot);
                break;
            case TOTEM:
                if (totemSlot >= 0) {
                    swapOffhandWithSlot(bot, totemSlot);
                }
                break;
            case SHIELD:
                if (shieldSlot >= 0) {
                    swapOffhandWithSlot(bot, shieldSlot);
                }
                break;
            case TORCH:
                if (torchSlot >= 0) {
                    swapOffhandWithSlot(bot, torchSlot);
                }
                break;
            case KEEP_CURRENT:
            default:
                break;
        }
    }

    public static boolean unequipOffhand(EntityAutomaton bot) {
        ItemStack off = bot.getHeldItemOffhand();
        if (off.isEmpty()) {
            return true;
        }
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        ItemStack simRem = ItemHandlerHelper.insertItemStacked(inv, off.copy(), true);
        if (!simRem.isEmpty()) {
            return false;
        }
        if (bot.isHandActive() && bot.getActiveHand() == EnumHand.OFF_HAND) {
            bot.resetActiveHand();
        }
        ItemStack remainder = ItemHandlerHelper.insertItemStacked(inv, off.copy(), false);
        bot.setHeldItem(EnumHand.OFF_HAND, remainder);
        return remainder.isEmpty();
    }

    public static boolean isTorchItem(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        if (item == Item.getItemFromBlock(Blocks.TORCH)) {
            return true;
        }
        ResourceLocation id = item.getRegistryName();
        if (id != null && AutomataConfig.offhandTorchItems != null) {
            String idStr = id.toString();
            for (String extra : AutomataConfig.offhandTorchItems) {
                if (extra != null && extra.equalsIgnoreCase(idStr)) {
                    return true;
                }
            }
        }
        if (item instanceof ItemBlock itemBlock) {
            Block block = itemBlock.getBlock();
            if (block instanceof BlockContainer || AutomataConfig.isBlockBlacklisted(block)) {
                return false;
            }
            return block.getDefaultState().getLightValue() >= MIN_OFFHAND_TORCH_LIGHT_VALUE
                    && !block.getDefaultState().isFullCube();
        }
        return false;
    }

    private static int findShieldSlot(EntityAutomaton bot) {
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (EquipmentSelector.isShieldItem(candidate) && EquipmentSelector.hasSafeDurability(candidate)) {
                return i;
            }
        }
        return -1;
    }

    private static int findTotemSlot(EntityAutomaton bot) {
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (!candidate.isEmpty() && candidate.getItem() == Items.TOTEM_OF_UNDYING) {
                return i;
            }
        }
        return -1;
    }

    private static int findTorchSlot(EntityAutomaton bot) {
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            if (isTorchItem(inv.getStackInSlot(i))) {
                return i;
            }
        }
        return -1;
    }

    private static boolean canStoreOffhandSafely(IItemHandlerModifiable inv, ItemStack prevOff, int sourceSlot) {
        if (prevOff.isEmpty()) {
            return true;
        }
        ItemStack slotStack = inv.getStackInSlot(sourceSlot);
        if (slotStack.getCount() <= 1 && inv.isItemValid(sourceSlot, prevOff)) {
            return true;
        }
        return ItemHandlerHelper.insertItemStacked(inv, prevOff.copy(), true).isEmpty();
    }

    private static void swapOffhandWithSlot(EntityAutomaton bot, int slot) {
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        ItemStack prevOff = bot.getHeldItemOffhand().copy();
        if (!canStoreOffhandSafely(inv, prevOff, slot)) {
            return;
        }
        ItemStack extracted = inv.extractItem(slot, 1, false);
        if (extracted.isEmpty()) {
            return;
        }
        if (!prevOff.isEmpty()) {
            ItemStack rem = inv.insertItem(slot, prevOff, false);
            if (!rem.isEmpty()) {
                rem = ItemHandlerHelper.insertItemStacked(inv, rem, false);
            }
            if (!rem.isEmpty()) {
                ItemStack putBack = inv.insertItem(slot, extracted, false);
                if (!putBack.isEmpty()) {
                    putBack = ItemHandlerHelper.insertItemStacked(inv, putBack, false);
                    if (!putBack.isEmpty()) {
                        bot.entityDropItem(putBack, 0.0F);
                    }
                }
                bot.setHeldItem(EnumHand.OFF_HAND, rem);
                return;
            }
        }
        if (bot.isHandActive() && bot.getActiveHand() == EnumHand.OFF_HAND) {
            bot.resetActiveHand();
        }
        bot.setHeldItem(EnumHand.OFF_HAND, extracted);
    }
}
