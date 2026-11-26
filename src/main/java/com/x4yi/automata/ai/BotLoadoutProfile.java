package com.x4yi.automata.ai;

import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.items.IItemHandlerModifiable;

import com.x4yi.automata.ai.jobs.RangedCombatController;
import com.x4yi.automata.ai.jobs.WeaponCombatProfile;
import com.x4yi.automata.compat.SrpCompat;
import com.x4yi.automata.entity.EntityAutomaton;

public record BotLoadoutProfile(
        int bestMeleeSlot,
        int secondaryMeleeSlot,
        double bestMeleeDamage,
        boolean hasReadyRangedWeapon,
        boolean hasBookOfVengeance,
        boolean hasUsableShield,
        boolean hasHealingConsumable,
        boolean hasEnderPearl,
        WeaponCombatProfile mainHandProfile) {

    public static final int MAIN_HAND_SLOT = -2;

    public BotLoadoutProfile(
            int bestMeleeSlot,
            int secondaryMeleeSlot,
            double bestMeleeDamage,
            boolean hasReadyRangedWeapon,
            boolean hasBookOfVengeance,
            boolean hasUsableShield,
            boolean hasHealingConsumable,
            boolean hasEnderPearl) {
        this(
                bestMeleeSlot,
                secondaryMeleeSlot,
                bestMeleeDamage,
                hasReadyRangedWeapon,
                hasBookOfVengeance,
                hasUsableShield,
                hasHealingConsumable,
                hasEnderPearl,
                WeaponCombatProfile.resolve(ItemStack.EMPTY));
    }

    public boolean hasAnyCombatWeapon() {
        return bestMeleeSlot != -1 || hasReadyRangedWeapon || hasBookOfVengeance;
    }

    public boolean isUnarmedOrSupportOnly() {
        return !hasAnyCombatWeapon();
    }

    public boolean hasAntiAdaptationFallback() {
        return secondaryMeleeSlot != -1 || hasReadyRangedWeapon || hasBookOfVengeance;
    }

    public static BotLoadoutProfile scan(EntityAutomaton bot) {
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        int bestSlot = -1;
        double bestScore = -1.0D;
        double bestDmg = 1.0D;
        ItemStack bestStack = ItemStack.EMPTY;

        int secondSlot = -1;
        double secondScore = -1.0D;

        ItemStack mainHand = bot.getHeldItemMainhand();
        boolean hasBook = SrpCompat.isBookOfVengeance(mainHand);
        boolean hasShield = EquipmentSelector.isShieldItem(bot.getHeldItemOffhand())
                && EquipmentSelector.hasSafeDurability(bot.getHeldItemOffhand());
        boolean hasHeal = !mainHand.isEmpty() && EquipmentSelector.isHealingOrCureConsumable(mainHand, true, false);
        boolean hasPearl = !mainHand.isEmpty() && mainHand.getItem() == Items.ENDER_PEARL;

        if (isEligibleMeleeWeapon(mainHand)) {
            bestScore = EquipmentSelector.scoreMeleeWeapon(mainHand);
            bestSlot = MAIN_HAND_SLOT;
            bestDmg = Math.max(1.0D, EquipmentSelector.getAttackDamage(mainHand));
            bestStack = mainHand;
        }

        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (stack.isEmpty()) {
                continue;
            }
            if (SrpCompat.isBookOfVengeance(stack)) {
                hasBook = true;
            }
            if (!hasShield && EquipmentSelector.isShieldItem(stack) && EquipmentSelector.hasSafeDurability(stack)) {
                hasShield = true;
            }
            if (!hasPearl && stack.getItem() == Items.ENDER_PEARL) {
                hasPearl = true;
            }
            if (!hasHeal && EquipmentSelector.isHealingOrCureConsumable(stack, true, false)) {
                hasHeal = true;
            }
            if (isEligibleMeleeWeapon(stack)) {
                double score = EquipmentSelector.scoreMeleeWeapon(stack);
                if (score > bestScore) {
                    if (bestSlot != -1 && isDistinctWeaponVariant(stack, bestStack)) {
                        secondScore = bestScore;
                        secondSlot = bestSlot;
                    }
                    bestScore = score;
                    bestSlot = i;
                    bestDmg = Math.max(1.0D, EquipmentSelector.getAttackDamage(stack));
                    bestStack = stack;
                } else if (score > secondScore && isDistinctWeaponVariant(stack, bestStack)) {
                    secondScore = score;
                    secondSlot = i;
                }
            }
        }

        boolean readyRanged = RangedCombatController.hasReadyRangedWeapon(bot);
        WeaponCombatProfile mainProfile = WeaponCombatProfile.resolve(mainHand);
        return new BotLoadoutProfile(
                bestSlot,
                secondSlot,
                bestDmg,
                readyRanged,
                hasBook,
                hasShield,
                hasHeal,
                hasPearl,
                mainProfile);
    }

    private static boolean isDistinctWeaponVariant(ItemStack a, ItemStack b) {
        if (a.isEmpty() || b.isEmpty()) {
            return true;
        }
        if (a.getItem() != b.getItem()) {
            return true;
        }
        if (a.getHasSubtypes() && a.getMetadata() != b.getMetadata()) {
            return true;
        }
        return !java.util.Objects.equals(a.getEnchantmentTagList(), b.getEnchantmentTagList());
    }

    private static boolean isEligibleMeleeWeapon(ItemStack stack) {
        return !stack.isEmpty()
                && !SrpCompat.isBookOfVengeance(stack)
                && EquipmentSelector.isCombatWeapon(stack)
                && EquipmentSelector.hasSafeDurability(stack)
                && !EquipmentSelector.isBowItem(stack)
                && WeaponCombatProfile.resolve(stack).getRole() != WeaponCombatProfile.CombatRole.RANGED;
    }
}
