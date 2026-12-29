package com.x4yi.automata.ai;

import java.util.Locale;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.init.Items;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemArrow;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemTool;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.IPlantable;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.JobDescriptor;
import com.x4yi.automata.compat.BaublesCompat;
import com.x4yi.automata.compat.ModCompatBridge;
import com.x4yi.automata.compat.SpartanWeaponryCompat;
import com.x4yi.automata.compat.SrpCompat;
import com.x4yi.automata.compat.flight.FlightProviderRegistry;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.inventory.AutomatonInventory;
import com.x4yi.automata.movement.construction.ScaffoldPolicy;
import com.x4yi.automata.world.OwnerCapabilityRegistry;

final class LogisticsEquipmentRestock {

    static final int FOOD_RESTOCK_TARGET = 16;
    static final int ARROW_RESTOCK_TARGET = 3 * 64;
    static final int MIN_FOOD_COUNT = 4;
    static final int MIN_AMMO_COUNT = 16;

    private static final EntityEquipmentSlot[] ARMOR_SLOTS = {
        EntityEquipmentSlot.FEET, EntityEquipmentSlot.LEGS, EntityEquipmentSlot.CHEST, EntityEquipmentSlot.HEAD
    };

    private LogisticsEquipmentRestock() {}

    static boolean upgradeArmorAndOffhandFromChest(EntityAutomaton bot, IItemHandler chest) {
        boolean changed = upgradeArmorSlots(bot, chest);
        changed |= restockOffhandUtilities(bot, chest);
        if (BaublesCompat.isLoaded()) {
            IItemHandlerModifiable baubles = bot.getInventory().getBaublesInventory();
            for (int bSlot = 0; bSlot < baubles.getSlots(); bSlot++) {
                if (!baubles.getStackInSlot(bSlot).isEmpty()) {
                    continue;
                }
                for (int i = 0; i < chest.getSlots(); i++) {
                    ItemStack candidate = chest.getStackInSlot(i);
                    if (!candidate.isEmpty() && BaublesCompat.canEquipInSlot(candidate, bSlot, bot)) {
                        ItemStack extracted = chest.extractItem(i, 1, false);
                        if (!extracted.isEmpty()) {
                            baubles.setStackInSlot(bSlot, extracted);
                            changed = true;
                            break;
                        }
                    }
                }
            }
        }
        return changed;
    }

    private static boolean upgradeArmorSlots(EntityAutomaton bot, IItemHandler chest) {
        boolean changed = false;
        for (EntityEquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack current = bot.getItemStackFromSlot(slot);
            if (FlightProviderRegistry.isFlightItem(current)) {
                continue;
            }
            float bestScore = getEffectiveArmorScore(current, slot) + 0.01F;
            int bestIdx = -1;
            for (int i = 0; i < chest.getSlots(); i++) {
                ItemStack candidate = chest.getStackInSlot(i);
                if (!candidate.isEmpty() && isArmorForSlot(candidate, slot, null)) {
                    float score = getEffectiveArmorScore(candidate, slot);
                    if (score > bestScore) {
                        bestScore = score;
                        bestIdx = i;
                    }
                }
            }
            if (bestIdx >= 0) {
                ItemStack extracted = chest.extractItem(bestIdx, 1, false);
                if (!extracted.isEmpty()) {
                    bot.setItemStackToSlot(slot, extracted);
                    if (!current.isEmpty()) {
                        ItemStack rem = ItemHandlerHelper.insertItemStacked(chest, current.copy(), false);
                        if (!rem.isEmpty()) {
                            ItemStack invRem = ItemHandlerHelper.insertItemStacked(
                                    bot.getInventory().getCombinedInventory(), rem, false);
                            if (!invRem.isEmpty()) {
                                bot.entityDropItem(invRem, 0.0F);
                            }
                        }
                    }
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static boolean restockOffhandUtilities(EntityAutomaton bot, IItemHandler chest) {
        if (ModCompatBridge.isTwoHandedWeapon(bot.getHeldItemMainhand())) {
            return false;
        }
        IItemHandlerModifiable botInv = bot.getInventory().getCombinedInventory();
        boolean hasTotem = bot.getHeldItemOffhand().getItem() == Items.TOTEM_OF_UNDYING
                || hasItemMatching(botInv, s -> s.getItem() == Items.TOTEM_OF_UNDYING);
        boolean hasShield = (EquipmentSelector.isShieldItem(bot.getHeldItemOffhand())
                        && EquipmentSelector.hasSafeDurability(bot.getHeldItemOffhand()))
                || hasItemMatching(botInv, s -> EquipmentSelector.isShieldItem(s) && EquipmentSelector.hasSafeDurability(s));
        boolean allowTorch = AutomataConfig.preferTorchOffhandForDynamicLightOwners
                && OwnerCapabilityRegistry.hasDynamicLights(bot.getOwnerUuid());
        boolean hasTorch = OffhandPolicy.isTorchItem(bot.getHeldItemOffhand())
                || hasItemMatching(botInv, OffhandPolicy::isTorchItem);
        if (hasTotem && hasShield && (!allowTorch || hasTorch)) {
            return false;
        }
        boolean pulledUtility = false;
        for (int i = 0; i < chest.getSlots(); i++) {
            ItemStack candidate = chest.getStackInSlot(i);
            if (candidate.isEmpty()) continue;
            boolean want = (!hasTotem && candidate.getItem() == Items.TOTEM_OF_UNDYING)
                    || (!hasShield && EquipmentSelector.isShieldItem(candidate) && EquipmentSelector.hasSafeDurability(candidate))
                    || (allowTorch && !hasTorch && OffhandPolicy.isTorchItem(candidate));
            if (!want || !ItemHandlerHelper.insertItemStacked(botInv, candidate.copy().splitStack(1), true).isEmpty()) {
                continue;
            }
            ItemStack extracted = chest.extractItem(i, 1, false);
            if (!extracted.isEmpty()) {
                ItemStack rem = ItemHandlerHelper.insertItemStacked(botInv, extracted, false);
                if (!rem.isEmpty()) bot.entityDropItem(rem, 0.0F);
                if (extracted.getItem() == Items.TOTEM_OF_UNDYING) hasTotem = true;
                else if (EquipmentSelector.isShieldItem(extracted)) hasShield = true;
                else if (OffhandPolicy.isTorchItem(extracted)) hasTorch = true;
                pulledUtility = true;
            }
        }
        if (pulledUtility) {
            OffhandPolicy.applyOffhand(bot, false, bot.world != null ? bot.world.getTotalWorldTime() : 0L);
        }
        return pulledUtility;
    }

    static boolean upgradeTaskEquipmentFromChest(
            EntityAutomaton bot, IItemHandler chest, @Nullable JobDescriptor descriptor, ResourceLocation jobId) {
        boolean combatTask = AutomatonBuiltInJobs.GUARD.equals(jobId)
                || AutomatonBuiltInJobs.AGGRESSIVE_GUARD.equals(jobId)
                || AutomatonBuiltInJobs.ROAM.equals(jobId);
        if (combatTask) {
            double bestOwned = Math.max(0.0D, EquipmentSelector.scoreMeleeWeapon(bot.getHeldItemMainhand()));
            IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
            for (int i = 0; i < inv.getSlots(); i++) {
                ItemStack owned = inv.getStackInSlot(i);
                if (!owned.isEmpty() && EquipmentSelector.isCombatWeapon(owned) && EquipmentSelector.hasSafeDurability(owned)) {
                    bestOwned = Math.max(bestOwned, EquipmentSelector.scoreMeleeWeapon(owned));
                }
            }
            int bestChestIdx = -1;
            double bestChestScore = bestOwned <= 1.0D ? 1.0D : bestOwned + 0.5D;
            for (int i = 0; i < chest.getSlots(); i++) {
                ItemStack candidate = chest.getStackInSlot(i);
                if (!candidate.isEmpty() && EquipmentSelector.isCombatWeapon(candidate)
                        && EquipmentSelector.hasSafeDurability(candidate) && !SrpCompat.isBookOfVengeance(candidate)) {
                    double score = EquipmentSelector.scoreMeleeWeapon(candidate);
                    if (score > bestChestScore) {
                        bestChestScore = score;
                        bestChestIdx = i;
                    }
                }
            }
            if (bestChestIdx >= 0) {
                ItemStack extracted = chest.extractItem(bestChestIdx, 1, false);
                if (!extracted.isEmpty()) {
                    ItemStack prevMain = bot.getHeldItemMainhand().copy();
                    bot.setHeldItem(EnumHand.MAIN_HAND, extracted);
                    if (!prevMain.isEmpty()) {
                        boolean weakerMelee = EquipmentSelector.isCombatWeapon(prevMain)
                                && !SrpCompat.isBookOfVengeance(prevMain)
                                && !EquipmentSelector.isBowItem(prevMain)
                                && EquipmentSelector.scoreMeleeWeapon(prevMain) < EquipmentSelector.scoreMeleeWeapon(extracted);
                        ItemStack rem = weakerMelee
                                ? ItemHandlerHelper.insertItemStacked(chest, prevMain, false)
                                : ItemHandlerHelper.insertItemStacked(inv, prevMain, false);
                        if (!rem.isEmpty()) bot.entityDropItem(rem, 0.0F);
                    }
                    EquipmentSelector.equipBestWeapon(bot);
                    return true;
                }
            }
            return false;
        }
        if (needsToolForDescriptor(bot, descriptor, jobId)) {
            return LogisticsChestHelper.pullMatchingFromChest(
                    bot, chest, s -> isToolForDescriptor(s, descriptor, jobId) && EquipmentSelector.hasSafeDurability(s), 1) > 0;
        }
        return false;
    }

    static boolean restockConsumablesFromChest(EntityAutomaton bot, IItemHandler chest, AutomatonTaskConfig cfg) {
        boolean changed = false;
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        int foodCount = countMatching(inv, s -> AutomatonInventory.scoreFood(s) > 0.0F);
        if (foodCount < MIN_FOOD_COUNT) {
            changed |= LogisticsChestHelper.pullMatchingFromChest(
                    bot, chest, s -> AutomatonInventory.scoreFood(s) > 0.0F, FOOD_RESTOCK_TARGET - foodCount) > 0;
        }
        if (hasBowOrCrossbow(bot)) {
            int ammoCount = countMatching(inv, LogisticsEquipmentRestock::isSafeAmmo);
            if (ammoCount < MIN_AMMO_COUNT) {
                changed |= LogisticsChestHelper.pullMatchingFromChest(
                        bot, chest, LogisticsEquipmentRestock::isSafeAmmo, ARROW_RESTOCK_TARGET - ammoCount) > 0;
            }
        }
        if (!hasItemMatching(inv, s -> s.getItem() == Items.WATER_BUCKET)
                && bot.getHeldItemMainhand().getItem() != Items.WATER_BUCKET
                && bot.getHeldItemOffhand().getItem() != Items.WATER_BUCKET) {
            changed |= LogisticsChestHelper.pullMatchingFromChest(bot, chest, s -> s.getItem() == Items.WATER_BUCKET, 1) > 0;
        }
        if (cfg.isAllowScaffolding()) {
            int blocks = EquipmentSelector.countScaffoldBlocks(bot);
            int minReserve = AutomataConfig.scaffoldMinReserve;
            int target = Math.max(minReserve, AutomataConfig.scaffoldRestockTarget);
            if (blocks < minReserve) {
                changed |= LogisticsChestHelper.pullMatchingFromChest(
                        bot, chest, ScaffoldPolicy::isValidScaffoldBlock, target - blocks) > 0;
            }
        }
        if (AutomatonBuiltInJobs.FARMER.equals(cfg.getJobId())) {
            int seeds = countMatching(inv, s -> s.getItem() instanceof IPlantable);
            if (seeds < 16) {
                changed |= LogisticsChestHelper.pullMatchingFromChest(
                        bot, chest, s -> s.getItem() instanceof IPlantable, 32 - seeds) > 0;
            }
        }
        return changed;
    }

    static boolean isArmorForSlot(ItemStack stack, EntityEquipmentSlot slot, @Nullable EntityAutomaton bot) {
        if (stack.isEmpty()) return false;
        if (stack.getItem() instanceof ItemArmor armor) return armor.armorType == slot;
        return stack.getItem().isValidArmor(stack, slot, bot);
    }

    private static float getEffectiveArmorScore(ItemStack stack, EntityEquipmentSlot slot) {
        if (stack.isEmpty()) return 0.0F;
        float score = EquipmentSelector.getArmorScore(stack);
        if (score > 0.0F) return score;
        double armor = 0.0D;
        double toughness = 0.0D;
        for (AttributeModifier mod : stack.getAttributeModifiers(slot).get(SharedMonsterAttributes.ARMOR.getName())) {
            armor += mod.getAmount();
        }
        for (AttributeModifier mod : stack.getAttributeModifiers(slot).get(SharedMonsterAttributes.ARMOR_TOUGHNESS.getName())) {
            toughness += mod.getAmount();
        }
        return (float) (armor * 10.0D + toughness * 4.0D);
    }

    static boolean hasBowOrCrossbow(EntityAutomaton bot) {
        ItemStack main = bot.getHeldItemMainhand();
        if (EquipmentSelector.isBowItem(main) || SpartanWeaponryCompat.isCrossbow(main)) return true;
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (EquipmentSelector.isBowItem(s) || SpartanWeaponryCompat.isCrossbow(s)) return true;
        }
        return false;
    }

    static boolean isSafeAmmo(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (!(stack.getItem() instanceof ItemArrow) && !SpartanWeaponryCompat.isBoltItem(stack)) return false;
        return stack.getItem().getRegistryName() == null
                || !stack.getItem().getRegistryName().getPath().toLowerCase(Locale.ROOT).contains("explosive");
    }

    static boolean hasItemMatching(IItemHandler handler, Predicate<ItemStack> predicate) {
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (!stack.isEmpty() && predicate.test(stack)) return true;
        }
        return false;
    }

    static int countMatching(IItemHandler handler, Predicate<ItemStack> predicate) {
        int count = 0;
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (!stack.isEmpty() && predicate.test(stack)) count += stack.getCount();
        }
        return count;
    }

    static boolean needsToolForDescriptor(EntityAutomaton bot, @Nullable JobDescriptor descriptor, ResourceLocation fallbackJobId) {
        if (descriptor != null) {
            if (!descriptor.needsTool(bot) || !descriptor.hasToolMatcher()) return false;
            ItemStack main = bot.getHeldItemMainhand();
            if (!main.isEmpty() && EquipmentSelector.hasSafeDurability(main) && descriptor.matchesTool(main)) return false;
            return !hasItemMatching(bot.getInventory().getCombinedInventory(),
                    s -> EquipmentSelector.hasSafeDurability(s) && descriptor.matchesTool(s));
        }
        if (AutomatonBuiltInJobs.IDLE.equals(fallbackJobId) || AutomatonBuiltInJobs.COURIER.equals(fallbackJobId)) {
            return false;
        }
        ItemStack main = bot.getHeldItemMainhand();
        if (!main.isEmpty() && EquipmentSelector.hasSafeDurability(main) && isToolForJob(main, fallbackJobId)) return false;
        return !hasItemMatching(bot.getInventory().getCombinedInventory(),
                s -> EquipmentSelector.hasSafeDurability(s) && isToolForJob(s, fallbackJobId));
    }

    private static boolean isToolForDescriptor(ItemStack stack, @Nullable JobDescriptor descriptor, ResourceLocation fallbackJobId) {
        return (descriptor != null && descriptor.hasToolMatcher())
                ? descriptor.matchesTool(stack)
                : isToolForJob(stack, fallbackJobId);
    }

    private static boolean isToolForJob(ItemStack stack, ResourceLocation jobId) {
        if (AutomatonBuiltInJobs.GUARD.equals(jobId) || AutomatonBuiltInJobs.AGGRESSIVE_GUARD.equals(jobId)) {
            return EquipmentSelector.isCombatWeapon(stack);
        }
        if (AutomatonBuiltInJobs.FARMER.equals(jobId)) {
            return EquipmentSelector.isHoe(stack);
        }
        if (AutomatonBuiltInJobs.EXCAVATION.equals(jobId) || AutomatonBuiltInJobs.MINE.equals(jobId)
                || AutomatonBuiltInJobs.LUMBERJACK.equals(jobId)) {
            return stack.getItem() instanceof ItemTool || EquipmentSelector.isAxe(stack);
        }
        return false;
    }
}
