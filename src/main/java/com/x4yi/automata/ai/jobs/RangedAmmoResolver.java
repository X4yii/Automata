package com.x4yi.automata.ai.jobs;

import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumHand;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.compat.ModdedWeaponCompat;
import com.x4yi.automata.compat.SpartanWeaponryCompat;
import com.x4yi.automata.config.IntegrationOverrides;
import com.x4yi.automata.entity.EntityAutomaton;

public final class RangedAmmoResolver {

    public static final int AMMO_SELF_OR_NONE = -1;
    public static final int AMMO_MISSING = -2;

    private RangedAmmoResolver() {}

    public static boolean isBeamOverride(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        IntegrationOverrides.WeaponOverride ov =
                IntegrationOverrides.getWeaponOverride(stack.getItem().getRegistryName());
        return ov != null && !ov.ignore() && "beam".equalsIgnoreCase(ov.useMode());
    }

    public static boolean isReadyRangedItem(EntityAutomaton bot, ItemStack stack) {
        if (stack.isEmpty() || EquipmentSelector.isWeaponIgnored(stack)) {
            return false;
        }
        IntegrationOverrides.WeaponOverride ov =
                IntegrationOverrides.getWeaponOverride(stack.getItem().getRegistryName());
        if (ov != null) {
            if (ov.ignore() || "melee".equalsIgnoreCase(ov.useMode())) {
                return false;
            }
            if (ov.fuelItemId() != null && !ov.fuelItemId().isEmpty()) {
                return RangedCombatController.findFuelSlot(bot, ov.fuelItemId()) >= 0;
            }
            if ("beam".equalsIgnoreCase(ov.useMode()) || "throw".equalsIgnoreCase(ov.useMode())) {
                return true;
            }
            if ("ranged".equalsIgnoreCase(ov.useMode())) {
                return RangedCombatController.findArrowSlot(bot) >= 0;
            }
        }
        if (SpartanWeaponryCompat.isCrossbow(stack)) {
            return SpartanWeaponryCompat.isCrossbowLoaded(stack) || RangedCombatController.findBoltSlot(bot) >= 0;
        }
        if (SpartanWeaponryCompat.isBoomerang(stack)) {
            return SpartanWeaponryCompat.getRemainingThrowingAmmo(stack) > 0
                    || SpartanWeaponryCompat.hasBoomerangInFlight(bot);
        }
        if (SpartanWeaponryCompat.isThrowableWeapon(stack)) {
            return SpartanWeaponryCompat.getRemainingThrowingAmmo(stack) > 0;
        }
        if (ModdedWeaponCompat.isNoCubesRangedItem(stack)) {
            int slot = ModdedWeaponCompat.findNoCubesAmmoSlot(bot, stack);
            if (slot >= 0 || slot == AMMO_SELF_OR_NONE) {
                return true;
            }
            if (slot == AMMO_MISSING) {
                return false;
            }
            return RangedCombatController.findArrowSlot(bot) >= 0;
        }
        if (ModdedWeaponCompat.isNoCubesZeroAmmoWeapon(stack)) {
            return false;
        }
        return EquipmentSelector.isBowItem(stack) && RangedCombatController.findArrowSlot(bot) >= 0;
    }

    public static int resolveAmmoSlotForShot(EntityAutomaton bot, ItemStack held, WeaponCombatProfile profile) {
        IntegrationOverrides.WeaponOverride ov =
                IntegrationOverrides.getWeaponOverride(held.getItem().getRegistryName());
        if (ov != null && !ov.ignore()) {
            if (ov.fuelItemId() != null && !ov.fuelItemId().isEmpty()) {
                int fuel = RangedCombatController.findFuelSlot(bot, ov.fuelItemId());
                return fuel >= 0 ? fuel : AMMO_MISSING;
            }
            if ("beam".equalsIgnoreCase(ov.useMode()) || "throw".equalsIgnoreCase(ov.useMode())) {
                return AMMO_SELF_OR_NONE;
            }
            if ("ranged".equalsIgnoreCase(ov.useMode())) {
                int arrow = RangedCombatController.findArrowSlot(bot);
                return arrow >= 0 ? arrow : AMMO_MISSING;
            }
        }
        int ammoSlot = ModdedWeaponCompat.findNoCubesAmmoSlot(bot, held);
        if (ammoSlot == ModdedWeaponCompat.SELF_AMMO_SLOT || (ammoSlot == AMMO_SELF_OR_NONE
                && !ModdedWeaponCompat.isNoCubesSelfAmmo(held)
                && !ModdedWeaponCompat.isNoCubesZeroAmmoWeapon(held))) {
            if (profile.isRangedSkirmishStyle()) {
                return AMMO_SELF_OR_NONE;
            }
            int arrow = RangedCombatController.findArrowSlot(bot);
            return arrow >= 0 ? arrow : AMMO_MISSING;
        }
        return ammoSlot;
    }

    public static boolean equipRangedIfReady(EntityAutomaton bot) {
        ItemStack current = bot.getHeldItemMainhand();
        if (isReadyRangedItem(bot, current)) {
            return true;
        }
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            current = bot.getHeldItemMainhand();
            if (isReadyRangedItem(bot, current)) {
                return true;
            }
            ItemStack stack = inv.getStackInSlot(i);
            if (!isReadyRangedItem(bot, stack)) {
                continue;
            }
            ItemStack prev = current.copy();
            boolean extractFullStack = stack.getCount() > 1
                    && (SpartanWeaponryCompat.isThrowableWeapon(stack) || !prev.isEmpty());
            int extractCount = extractFullStack ? stack.getCount() : 1;
            boolean slotWillBeEmpty = extractCount >= stack.getCount();
            boolean canStorePrev = prev.isEmpty()
                    || (slotWillBeEmpty && inv.isItemValid(i, prev) && prev.getCount() <= inv.getSlotLimit(i))
                    || ItemHandlerHelper.insertItemStacked(inv, prev.copy(), true).isEmpty();
            if (!canStorePrev) {
                continue;
            }
            ItemStack ranged = inv.extractItem(i, extractCount, false);
            if (ranged.isEmpty()) {
                continue;
            }
            if (!prev.isEmpty()) {
                ItemStack rem = inv.insertItem(i, prev, false);
                if (!rem.isEmpty()) {
                    rem = ItemHandlerHelper.insertItemStacked(inv, rem, false);
                }
                if (!rem.isEmpty()) {
                    ItemStack putBack = inv.insertItem(i, ranged, false);
                    if (!putBack.isEmpty()) {
                        putBack = ItemHandlerHelper.insertItemStacked(inv, putBack, false);
                    }
                    if (!putBack.isEmpty()) {
                        bot.entityDropItem(putBack, 0.0F);
                    }
                    bot.setHeldItem(EnumHand.MAIN_HAND, rem);
                    return false;
                }
            }
            bot.setHeldItem(EnumHand.MAIN_HAND, ranged);
            if (com.x4yi.automata.compat.ModCompatBridge.isTwoHandedWeapon(ranged)) {
                com.x4yi.automata.ai.OffhandPolicy.unequipOffhand(bot);
            }
            return true;
        }
        return false;
    }
}
