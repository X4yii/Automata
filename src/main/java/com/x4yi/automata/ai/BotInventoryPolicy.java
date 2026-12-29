package com.x4yi.automata.ai;

import net.minecraft.init.Items;
import net.minecraft.item.ItemArrow;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemHoe;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemTool;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.IPlantable;

import com.x4yi.automata.ai.jobs.JobBlockSupport;
import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.JobDescriptor;
import com.x4yi.automata.compat.ModdedWeaponCompat;
import com.x4yi.automata.compat.SpartanWeaponryCompat;
import com.x4yi.automata.compat.flight.FlightProviderRegistry;
import com.x4yi.automata.movement.construction.ScaffoldPolicy;

public final class BotInventoryPolicy {

    private BotInventoryPolicy() {}

    public static boolean shouldKeepItem(
            ItemStack stack,
            ResourceLocation jobId,
            boolean allowScaffolding,
            boolean isFirstFoodStack,
            boolean isFirstScaffoldStack,
            boolean isFirstWaterBucket) {
        if (stack.isEmpty()) {
            return false;
        }
        if (isFirstFoodStack && com.x4yi.automata.inventory.AutomatonInventory.scoreFood(stack) > 0.0F) {
            return true;
        }
        if (isFirstWaterBucket && com.x4yi.automata.compat.ModdedCapabilityHelper.isWaterContainer(stack)) {
            return true;
        }
        if (stack.getItem() instanceof ItemTool || EquipmentSelector.isCombatWeapon(stack)) {
            return EquipmentSelector.hasSafeDurability(stack);
        }
        if (EquipmentSelector.isShieldItem(stack)
                || FlightProviderRegistry.isFlightItem(stack)
                || stack.getItem() instanceof ItemArrow
                || SpartanWeaponryCompat.isBoltItem(stack)
                || ModdedWeaponCompat.isNoCubesFuelAmmo(stack)
                || stack.getItem() == Items.ENDER_PEARL
                || stack.getItem() == Items.TOTEM_OF_UNDYING
                || EquipmentSelector.isHealingOrCureConsumable(stack, true, true)
                || OffhandPolicy.isTorchItem(stack)) {
            return true;
        }
        JobDescriptor descriptor = AutomataAPI.getJob(jobId);
        if (descriptor != null && descriptor.matchesTool(stack)) {
            return EquipmentSelector.hasSafeDurability(stack);
        }
        if (AutomatonBuiltInJobs.FARMER.equals(jobId)) {
            if (stack.getItem() instanceof ItemHoe
                    || stack.getItem() instanceof IPlantable
                    || stack.getItem() == Items.REEDS
                    || (stack.getItem() instanceof net.minecraft.item.ItemBlock ib
                            && ib.getBlock() instanceof IPlantable)) {
                return true;
            }
        }
        if (AutomatonBuiltInJobs.LUMBERJACK.equals(jobId)
                && (JobBlockSupport.matchesOreDict(stack, "treeSapling")
                        || (stack.getItem() instanceof net.minecraft.item.ItemBlock ib
                                && ib.getBlock() instanceof IPlantable))) {
            return true;
        }
        return allowScaffolding
                && isFirstScaffoldStack
                && ScaffoldPolicy.isValidScaffoldBlock(stack);
    }
}
