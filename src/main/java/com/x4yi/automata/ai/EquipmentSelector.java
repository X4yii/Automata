package com.x4yi.automata.ai;

import java.util.Collection;
import java.util.Locale;

import javax.annotation.Nullable;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.init.MobEffects;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.EnumAction;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemBucketMilk;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemHoe;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemShield;
import net.minecraft.item.ItemSplashPotion;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.potion.PotionEffect;
import net.minecraft.potion.PotionUtils;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.items.IItemHandlerModifiable;

import com.x4yi.automata.entity.EntityAutomaton;

public final class EquipmentSelector {

    private static final int MIN_DURABILITY_RESERVE = 3;

    private EquipmentSelector() {}

    public static boolean hasSafeDurability(ItemStack stack) {
        if (stack.isEmpty()) {
            return true;
        }
        if (isTinkersBroken(stack)) {
            return false;
        }
        if (!stack.isItemStackDamageable()) {
            return true;
        }
        return (stack.getMaxDamage() - stack.getItemDamage()) > MIN_DURABILITY_RESERVE;
    }

    public static boolean isTinkersBroken(ItemStack stack) {
        net.minecraft.nbt.NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || !tag.hasKey("Stats", 10)) {
            return false;
        }
        return tag.getCompoundTag("Stats").getBoolean("Broken");
    }

    public static boolean isShieldItem(ItemStack stack) {
        return !stack.isEmpty()
                && (stack.getItem() instanceof ItemShield || stack.getItemUseAction() == EnumAction.BLOCK);
    }

    public static boolean isWeaponIgnored(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        com.x4yi.automata.config.IntegrationOverrides.WeaponOverride ov =
                com.x4yi.automata.config.IntegrationOverrides.getWeaponOverride(stack.getItem().getRegistryName());
        return ov != null && ov.ignore();
    }

    public static boolean isBowItem(ItemStack stack) {
        if (stack.isEmpty() || isWeaponIgnored(stack)) {
            return false;
        }
        com.x4yi.automata.config.IntegrationOverrides.WeaponOverride ov =
                com.x4yi.automata.config.IntegrationOverrides.getWeaponOverride(stack.getItem().getRegistryName());
        if (ov != null) {
            if ("melee".equalsIgnoreCase(ov.useMode())) {
                return false;
            }
            if ("ranged".equalsIgnoreCase(ov.useMode()) || "beam".equalsIgnoreCase(ov.useMode())) {
                return true;
            }
        }
        return stack.getItem() instanceof ItemBow
                || stack.getItemUseAction() == EnumAction.BOW
                || com.x4yi.automata.compat.ModdedWeaponCompat.isNoCubesRangedItem(stack);
    }

    public static boolean isCombatWeapon(ItemStack stack) {
        if (stack.isEmpty() || isWeaponIgnored(stack)) {
            return false;
        }
        Item item = stack.getItem();
        if (item instanceof ItemSword
                || isBowItem(stack)
                || com.x4yi.automata.compat.SpartanWeaponryCompat.isSpartanMeleeWeapon(stack)
                || com.x4yi.automata.compat.SpartanWeaponryCompat.isSpartanRangedItem(stack)
                || com.x4yi.automata.compat.SrpCompat.isSrpWeapon(stack)
                || com.x4yi.automata.compat.ModdedWeaponCompat.isBetterSurvivalWeapon(stack)
                || com.x4yi.automata.compat.ModdedWeaponCompat.isNoCubesSrpWeapon(stack)) {
            return true;
        }
        return getAttackDamage(stack) >= 4.0D;
    }

    public static void equipBestToolFor(EntityAutomaton automaton, IBlockState targetState) {
        equipBestToolFor(automaton, null, null, targetState);
    }

    public static void equipBestToolFor(
            EntityAutomaton automaton,
            @Nullable WorldServer world,
            @Nullable BlockPos pos,
            IBlockState targetState) {
        if (automaton.isEating()) {
            return;
        }
        IItemHandlerModifiable inv = automaton.getInventory().getCombinedInventory();
        ItemStack current = automaton.getHeldItemMainhand();
        float bestScore = scoreToolForBlock(current, world, pos, targetState);
        int bestSlot = -1;

        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (candidate.isEmpty()) {
                continue;
            }
            float score = scoreToolForBlock(candidate, world, pos, targetState);
            if (score > bestScore + 0.01F) {
                bestScore = score;
                bestSlot = i;
            }
        }

        if (bestSlot >= 0) {
            swapMainHandWithSlot(automaton, inv, bestSlot);
        }
        clearOffhandIfTwoHanded(automaton, inv);
    }

    public static float scoreToolForBlock(
            ItemStack stack,
            @Nullable WorldServer world,
            @Nullable BlockPos pos,
            IBlockState state) {
        if (stack.isEmpty()) {
            return 10.0F;
        }
        if (!hasSafeDurability(stack)) {
            return -1000.0F;
        }
        float speed = stack.getDestroySpeed(state);
        boolean effective = false;
        if (world != null && pos != null) {
            effective = ForgeHooks.isToolEffective(world, pos, stack);
        }
        String harvestTool = state.getBlock().getHarvestTool(state);
        int requiredLevel = state.getBlock().getHarvestLevel(state);
        boolean meetsHarvestLevel = state.getMaterial().isToolNotRequired()
                || harvestTool == null
                || requiredLevel < 0
                || stack.getItem().getHarvestLevel(stack, harvestTool, null, state) >= requiredLevel
                || stack.canHarvestBlock(state);
        if (!meetsHarvestLevel) {
            return -500.0F;
        }
        if (!effective && harvestTool != null && stack.getItem().getToolClasses(stack).contains(harvestTool)) {
            effective = true;
        }
        if (!effective && stack.canHarvestBlock(state) && speed > 1.0F) {
            effective = true;
        }

        float score = speed * 10.0F;
        if (effective) {
            score += 1000.0F;
        } else if (stack.getItem() instanceof ItemSword || isHoe(stack)) {
            score -= 50.0F;
        }
        return score;
    }

    public static float getArmorScore(ItemStack stack) {
        if (stack.isEmpty() || !hasSafeDurability(stack)) {
            return 0.0F;
        }
        float base = 0.0F;
        if (stack.getItem() instanceof ItemArmor armor) {
            base = armor.damageReduceAmount * 10.0F + armor.toughness * 4.0F;
        } else {
            for (EntityEquipmentSlot slot : new EntityEquipmentSlot[] {
                    EntityEquipmentSlot.HEAD, EntityEquipmentSlot.CHEST, EntityEquipmentSlot.LEGS, EntityEquipmentSlot.FEET}) {
                for (AttributeModifier mod : stack.getAttributeModifiers(slot)
                        .get(SharedMonsterAttributes.ARMOR.getName())) {
                    base += (float) mod.getAmount() * 10.0F;
                }
                for (AttributeModifier mod : stack.getAttributeModifiers(slot)
                        .get(SharedMonsterAttributes.ARMOR_TOUGHNESS.getName())) {
                    base += (float) mod.getAmount() * 4.0F;
                }
            }
        }
        if (base <= 0.0F) {
            return 0.0F;
        }
        float enchBonus = net.minecraft.enchantment.EnchantmentHelper.getEnchantmentLevel(
                net.minecraft.init.Enchantments.PROTECTION, stack) * 4.0F
                + net.minecraft.enchantment.EnchantmentHelper.getEnchantmentLevel(
                        net.minecraft.init.Enchantments.UNBREAKING, stack) * 1.5F
                + net.minecraft.enchantment.EnchantmentHelper.getEnchantmentLevel(
                        net.minecraft.init.Enchantments.MENDING, stack) * 6.0F;
        if (net.minecraft.enchantment.EnchantmentHelper.hasBindingCurse(stack)) {
            enchBonus -= 40.0F;
        }
        float durabilityFactor = 1.0F;
        if (stack.isItemStackDamageable() && stack.getMaxDamage() > 0) {
            float ratio = (float) (stack.getMaxDamage() - stack.getItemDamage()) / (float) stack.getMaxDamage();
            durabilityFactor = 0.75F + 0.25F * Math.max(0.0F, Math.min(1.0F, ratio));
        }
        return Math.max(0.01F, (base + enchBonus) * durabilityFactor);
    }

    public static void equipBestWeapon(EntityAutomaton automaton) {
        if (automaton.isEating()) {
            return;
        }
        IItemHandlerModifiable inv = automaton.getInventory().getCombinedInventory();
        ItemStack current = automaton.getHeldItemMainhand();
        boolean currentSafe = hasSafeDurability(current)
                && !isWeaponIgnored(current)
                && !com.x4yi.automata.compat.SrpCompat.isBookOfVengeance(current);
        double bestScore = currentSafe ? scoreMeleeWeapon(current) : -1.0D;
        int bestSlot = -1;

        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (candidate.isEmpty()
                    || !hasSafeDurability(candidate)
                    || isWeaponIgnored(candidate)
                    || com.x4yi.automata.compat.SrpCompat.isBookOfVengeance(candidate)) {
                continue;
            }
            double score = scoreMeleeWeapon(candidate);
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }

        if (bestSlot >= 0) {
            swapMainHandWithSlot(automaton, inv, bestSlot);
        }
        clearOffhandIfTwoHanded(automaton, inv);
    }

    public static boolean hasAlternativeCombatWeapon(EntityAutomaton automaton) {
        ItemStack main = automaton.getHeldItemMainhand();
        if (!main.isEmpty()
                && !com.x4yi.automata.compat.SrpCompat.isBookOfVengeance(main)
                && isCombatWeapon(main)
                && hasSafeDurability(main)) {
            return true;
        }
        IItemHandlerModifiable inv = automaton.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (!candidate.isEmpty()
                    && !com.x4yi.automata.compat.SrpCompat.isBookOfVengeance(candidate)
                    && isCombatWeapon(candidate)
                    && hasSafeDurability(candidate)) {
                return true;
            }
        }
        return false;
    }

    public static double estimateBestNonBookWeaponDamage(EntityAutomaton automaton) {
        double best = 2.0D;
        ItemStack main = automaton.getHeldItemMainhand();
        if (!main.isEmpty()
                && !com.x4yi.automata.compat.SrpCompat.isBookOfVengeance(main)
                && !isBowItem(main)
                && isCombatWeapon(main)
                && !isWeaponIgnored(main)
                && hasSafeDurability(main)) {
            best = Math.max(best, getAttackDamage(main));
        }
        IItemHandlerModifiable inv = automaton.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (!candidate.isEmpty()
                    && !com.x4yi.automata.compat.SrpCompat.isBookOfVengeance(candidate)
                    && !isBowItem(candidate)
                    && isCombatWeapon(candidate)
                    && !isWeaponIgnored(candidate)
                    && hasSafeDurability(candidate)) {
                best = Math.max(best, getAttackDamage(candidate));
            }
        }
        return best;
    }

    public static boolean equipBestNonBookWeapon(EntityAutomaton automaton) {
        if (automaton.isEating()) {
            return false;
        }
        IItemHandlerModifiable inv = automaton.getInventory().getCombinedInventory();
        ItemStack current = automaton.getHeldItemMainhand();
        boolean currentValid = !current.isEmpty()
                && !com.x4yi.automata.compat.SrpCompat.isBookOfVengeance(current)
                && !isBowItem(current)
                && isCombatWeapon(current)
                && !isWeaponIgnored(current)
                && hasSafeDurability(current);
        double bestScore = currentValid ? scoreMeleeWeapon(current) : -1.0D;
        int bestSlot = -1;
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (candidate.isEmpty()
                    || com.x4yi.automata.compat.SrpCompat.isBookOfVengeance(candidate)
                    || isBowItem(candidate)
                    || !isCombatWeapon(candidate)
                    || !hasSafeDurability(candidate)) {
                continue;
            }
            double score = scoreMeleeWeapon(candidate);
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }
        if (bestSlot >= 0) {
            swapMainHandWithSlot(automaton, inv, bestSlot);
            clearOffhandIfTwoHanded(automaton, inv);
            return true;
        }
        return currentValid;
    }

    public static boolean equipBookOfVengeance(EntityAutomaton automaton, boolean forceForEmergency) {
        if (com.x4yi.automata.compat.SrpCompat.isBookOfVengeance(automaton.getHeldItemMainhand())) {
            return true;
        }
        if (automaton.isEating()) {
            if (!forceForEmergency) {
                return false;
            }
            automaton.cancelEating();
        }
        IItemHandlerModifiable inv = automaton.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            if (com.x4yi.automata.compat.SrpCompat.isBookOfVengeance(inv.getStackInSlot(i))) {
                swapMainHandWithSlot(automaton, inv, i);
                return true;
            }
        }
        return false;
    }

    private static void clearOffhandIfTwoHanded(EntityAutomaton automaton, IItemHandlerModifiable inv) {
        if (com.x4yi.automata.compat.ModCompatBridge.isTwoHandedWeapon(automaton.getHeldItemMainhand())) {
            OffhandPolicy.unequipOffhand(automaton);
        }
    }

    public static double scoreMeleeWeapon(ItemStack stack) {
        if (isWeaponIgnored(stack)) {
            return -1.0D;
        }
        com.x4yi.automata.config.IntegrationOverrides.WeaponOverride ov =
                com.x4yi.automata.config.IntegrationOverrides.getWeaponOverride(stack.getItem().getRegistryName());
        boolean forcedMelee = ov != null && "melee".equalsIgnoreCase(ov.useMode());
        boolean forcedRanged = ov != null
                && ("ranged".equalsIgnoreCase(ov.useMode())
                        || "beam".equalsIgnoreCase(ov.useMode())
                        || "throw".equalsIgnoreCase(ov.useMode())
                        || ("auto".equalsIgnoreCase(ov.useMode())
                                && ov.fuelItemId() != null
                                && !ov.fuelItemId().isEmpty()));
        if (com.x4yi.automata.compat.SrpCompat.isBookOfVengeance(stack)) {
            return 0.5D;
        }
        if (forcedRanged || (!forcedMelee && (com.x4yi.automata.compat.SpartanWeaponryCompat.isBoomerang(stack)
                || com.x4yi.automata.compat.SpartanWeaponryCompat.isCrossbow(stack)
                || com.x4yi.automata.compat.SpartanWeaponryCompat.isThrowableWeapon(stack)
                || com.x4yi.automata.compat.ModdedWeaponCompat.isNoCubesRangedItem(stack)))) {
            return 1.0D;
        }
        double dmg = getAttackDamage(stack);
        if (dmg <= 1.0D && !forcedMelee && !isCombatWeapon(stack)) {
            return 1.0D;
        }
        double speedMod = com.x4yi.automata.compat.SpartanWeaponryCompat.getAttackSpeedModifier(stack);
        double attacksPerSec = Math.max(0.5D, 4.0D + speedMod);
        double dpsFactor = 0.55D + Math.min(2.4D, attacksPerSec * 0.30D);
        double quickBonus = com.x4yi.automata.compat.ModdedWeaponCompat.isRapidSpamWeapon(stack) ? 2.5D : 0.0D;
        double srpBonus = com.x4yi.automata.compat.SrpCompat.isSrpSentientOrLivingWeapon(stack) ? 1.5D : 0.0D;
        double reachBonus = Math.max(
                com.x4yi.automata.compat.SpartanWeaponryCompat.getReachBonus(stack),
                ov != null ? Math.max(0.0D, ov.reachBonus()) : 0.0D);
        return dmg * dpsFactor
                + reachBonus * 1.25D
                + quickBonus
                + srpBonus;
    }

    public static int findHealingOrCureConsumableSlot(
            EntityAutomaton automaton,
            boolean needsHeal,
            boolean hasNegativeEffect) {
        if (!needsHeal && !hasNegativeEffect) {
            return -1;
        }
        IItemHandlerModifiable inv = automaton.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (isHealingOrCureConsumable(candidate, needsHeal, hasNegativeEffect)) {
                return i;
            }
        }
        return -1;
    }

    public static boolean isHealingOrCureConsumable(
            ItemStack stack,
            boolean needsHeal,
            boolean hasNegativeEffect) {
        if (stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        if (hasNegativeEffect && item instanceof ItemBucketMilk) {
            return true;
        }
        if (item instanceof ItemPotion && !(item instanceof ItemSplashPotion)) {
            if (!needsHeal) {
                return false;
            }
            for (PotionEffect effect : PotionUtils.getEffectsFromStack(stack)) {
                if (effect.getPotion() == MobEffects.INSTANT_HEALTH
                        || effect.getPotion() == MobEffects.REGENERATION
                        || effect.getPotion() == MobEffects.ABSORPTION
                        || effect.getPotion() == MobEffects.RESISTANCE) {
                    return true;
                }
            }
            return false;
        }
        EnumAction action = stack.getItemUseAction();
        if (action == EnumAction.DRINK || action == EnumAction.EAT) {
            ResourceLocation key = item.getRegistryName();
            if (isModdedConsumableId(key, needsHeal, hasNegativeEffect)) {
                return true;
            }
            if (needsHeal && item instanceof ItemFood) {
                for (PotionEffect effect : PotionUtils.getEffectsFromStack(stack)) {
                    if (!effect.getPotion().isBadEffect()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static boolean isModdedConsumableId(
            ResourceLocation key,
            boolean needsHeal,
            boolean hasNegativeEffect) {
        if (key == null) {
            return false;
        }
        String path = key.getPath().toLowerCase(Locale.ROOT);
        if (hasNegativeEffect && (path.contains("milk") || path.contains("antidote") || path.contains("cure"))) {
            return true;
        }
        if (needsHeal
                && (path.contains("heal")
                        || path.contains("medkit")
                        || path.contains("bandage")
                        || path.contains("elixir"))) {
            return true;
        }
        return false;
    }

    public static boolean equipBuildingBlock(EntityAutomaton automaton) {
        if (automaton.isEating()) {
            automaton.cancelEating();
        }
        ItemStack current = automaton.getHeldItemMainhand();
        if (com.x4yi.automata.movement.construction.ScaffoldPolicy.isValidScaffoldBlock(current)) {
            return true;
        }
        IItemHandlerModifiable inv = automaton.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (com.x4yi.automata.movement.construction.ScaffoldPolicy.isValidScaffoldBlock(candidate)) {
                swapMainHandWithSlot(automaton, inv, i);
                return true;
            }
        }
        return false;
    }

    public static boolean hasBuildingBlocks(EntityAutomaton automaton) {
        return countScaffoldBlocks(automaton) > 0;
    }

    public static int countScaffoldBlocks(EntityAutomaton automaton) {
        int total = 0;
        ItemStack current = automaton.getHeldItemMainhand();
        if (com.x4yi.automata.movement.construction.ScaffoldPolicy.isValidScaffoldBlock(current)) {
            total += current.getCount();
        }
        IItemHandlerModifiable inv = automaton.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (com.x4yi.automata.movement.construction.ScaffoldPolicy.isValidScaffoldBlock(candidate)) {
                total += candidate.getCount();
            }
        }
        return total;
    }

    public static double getAttackDamage(ItemStack stack) {
        if (stack.isEmpty()) {
            return 1.0D;
        }
        double base = 1.0D;
        double addPercent = 0.0D;
        double mulTotal = 1.0D;
        Collection<AttributeModifier> modifiers =
                stack.getAttributeModifiers(EntityEquipmentSlot.MAINHAND)
                        .get(SharedMonsterAttributes.ATTACK_DAMAGE.getName());
        for (AttributeModifier mod : modifiers) {
            int op = mod.getOperation();
            if (op == 0) {
                base += mod.getAmount();
            } else if (op == 1) {
                addPercent += mod.getAmount();
            } else if (op == 2) {
                mulTotal *= (1.0D + mod.getAmount());
            }
        }
        double total = base * (1.0D + addPercent) * mulTotal;
        total += net.minecraft.enchantment.EnchantmentHelper.getModifierForCreature(
                stack, net.minecraft.entity.EnumCreatureAttribute.UNDEFINED);
        return total;
    }

    public static boolean isHoe(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return stack.getItem() instanceof ItemHoe
                || stack.getItem().getToolClasses(stack).contains("hoe");
    }

    public static boolean isAxe(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return stack.getItem() instanceof ItemAxe
                || stack.getItem().getToolClasses(stack).contains("axe");
    }

    public static boolean isPickaxe(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return stack.getItem() instanceof net.minecraft.item.ItemPickaxe
                || stack.getItem().getToolClasses(stack).contains("pickaxe")
                || stack.getItem().getHarvestLevel(stack, "pickaxe", null, null) >= 0;
    }

    public static boolean isExcavationTool(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return isPickaxe(stack)
                || stack.getItem() instanceof net.minecraft.item.ItemSpade
                || stack.getItem().getToolClasses(stack).contains("shovel")
                || stack.getItem().getHarvestLevel(stack, "shovel", null, null) >= 0;
    }

    public static boolean equipSlotInMainHand(EntityAutomaton automaton, int slot) {
        if (automaton.isEating() || slot < 0) {
            return false;
        }
        IItemHandlerModifiable inv = automaton.getInventory().getCombinedInventory();
        if (slot >= inv.getSlots() || inv.getStackInSlot(slot).isEmpty()) {
            return false;
        }
        if (!swapMainHandWithSlot(automaton, inv, slot)) {
            return false;
        }
        clearOffhandIfTwoHanded(automaton, inv);
        return true;
    }

    public static boolean canStoreStackAfterEmptyingSlot(IItemHandlerModifiable inv, int emptiedSlot, ItemStack toStore) {
        if (toStore.isEmpty()) {
            return true;
        }
        int remaining = toStore.getCount();
        int maxStack = Math.min(toStore.getMaxStackSize(), inv.getSlotLimit(emptiedSlot));
        if (inv.isItemValid(emptiedSlot, toStore)) {
            remaining -= Math.min(remaining, maxStack);
        }
        if (remaining <= 0) {
            return true;
        }
        ItemStack probe = toStore.copy();
        probe.setCount(remaining);
        for (int i = 0; i < inv.getSlots() && !probe.isEmpty(); i++) {
            if (i == emptiedSlot) {
                continue;
            }
            probe = inv.insertItem(i, probe, true);
        }
        return probe.isEmpty();
    }

    private static boolean swapMainHandWithSlot(EntityAutomaton automaton, IItemHandlerModifiable inv, int slot) {
        ItemStack current = automaton.getHeldItemMainhand().copy();
        ItemStack slotStack = inv.getStackInSlot(slot);
        if (slotStack.isEmpty()) {
            return false;
        }
        if (!current.isEmpty() && !canStoreStackAfterEmptyingSlot(inv, slot, current)) {
            return false;
        }
        ItemStack chosen = inv.extractItem(slot, slotStack.getCount(), false);
        if (chosen.isEmpty()) {
            return false;
        }
        if (current.isEmpty()) {
            automaton.setHeldItem(EnumHand.MAIN_HAND, chosen);
            return true;
        }
        ItemStack remainder = inv.insertItem(slot, current, false);
        for (int i = 0; i < inv.getSlots() && !remainder.isEmpty(); i++) {
            if (i == slot) {
                continue;
            }
            remainder = inv.insertItem(i, remainder, false);
        }
        if (!remainder.isEmpty()) {
            automaton.entityDropItem(remainder, 0.0F);
        }
        automaton.setHeldItem(EnumHand.MAIN_HAND, chosen);
        return true;
    }
}
