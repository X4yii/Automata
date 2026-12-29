package com.x4yi.automata.entity;

import java.util.List;

import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.SoundEvents;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.ai.SquadSupplyService;
import com.x4yi.automata.api.event.BotPickupEvent;
import com.x4yi.automata.compat.SpartanWeaponryCompat;

final class AutomatonItemPickup {

    private AutomatonItemPickup() {}

    static void pickupNearbyItems(EntityAutomaton bot) {
        List<EntityItem> nearbyItems = bot.world.getEntitiesWithinAABB(
                EntityItem.class,
                bot.getEntityBoundingBox().grow(1.25D, 0.5D, 1.25D));
        for (EntityItem itemEntity : nearbyItems) {
            if (!itemEntity.isDead && !itemEntity.cannotPickup()) {
                tryPickupItem(bot, itemEntity);
            }
        }
    }

    static boolean tryPickupItem(EntityAutomaton bot, EntityItem itemEntity) {
        if (itemEntity == null || itemEntity.isDead || bot.world.isRemote || !bot.getTaskConfig().isCanPickUpLoot()) {
            return false;
        }
        ItemStack stack = itemEntity.getItem();
        if (stack.isEmpty()
                || SpartanWeaponryCompat.isOwnedByOtherBot(bot, itemEntity)
                || !SquadSupplyService.canBotPickupItem(bot, itemEntity)) {
            return false;
        }
        boolean giftForSelf = SquadSupplyService.isGiftForBot(bot, itemEntity);
        if (SpartanWeaponryCompat.tryAbsorbPickedBoomerang(bot, stack)) {
            itemEntity.setDead();
            playPickupSound(bot);
            return true;
        }
        IItemHandlerModifiable combined = bot.getInventory().getCombinedInventory();
        ItemStack simulatedRemainder = ItemHandlerHelper.insertItemStacked(combined, stack.copy(), true);
        if (simulatedRemainder.getCount() >= stack.getCount()) {
            return false;
        }
        if (MinecraftForge.EVENT_BUS.post(new BotPickupEvent(bot, itemEntity, stack))) {
            return false;
        }
        int originalCount = stack.getCount();
        ItemStack remainder = ItemHandlerHelper.insertItemStacked(combined, stack.copy(), false);
        int pickedCount = originalCount - remainder.getCount();
        if (pickedCount <= 0) {
            return false;
        }
        if (remainder.isEmpty()) {
            itemEntity.setDead();
        } else {
            itemEntity.setItem(remainder);
        }
        bot.onItemPickup(itemEntity, pickedCount);
        if (giftForSelf && SquadSupplyService.scoreWeapon(stack) > 0.0D) {
            EquipmentSelector.equipBestWeapon(bot);
        }
        playPickupSound(bot);
        return true;
    }

    private static void playPickupSound(EntityAutomaton bot) {
        bot.playSound(
                SoundEvents.ENTITY_ITEM_PICKUP,
                0.2F,
                ((bot.getRNG().nextFloat() - bot.getRNG().nextFloat()) * 0.7F + 1.0F) * 2.0F);
    }

    static void dropAllInventoryContents(EntityAutomaton bot) {
        if (bot.isEating()) {
            bot.cancelEating();
        }
        for (EntityEquipmentSlot slot : EntityEquipmentSlot.values()) {
            ItemStack equipped = bot.getItemStackFromSlot(slot);
            if (!equipped.isEmpty()) {
                bot.entityDropItem(equipped.copy(), 0.0F);
                bot.setItemStackToSlot(slot, ItemStack.EMPTY);
            }
        }
        IItemHandlerModifiable main = bot.getInventory().getMainInventory();
        for (int i = 0; i < main.getSlots(); i++) {
            ItemStack stack = main.getStackInSlot(i);
            if (!stack.isEmpty()) {
                bot.entityDropItem(stack, 0.0F);
                main.setStackInSlot(i, ItemStack.EMPTY);
            }
        }
        ItemStack backpack = bot.getInventory().getEquippedBackpack();
        if (!backpack.isEmpty()) {
            bot.entityDropItem(backpack, 0.0F);
            bot.getInventory().getBackpackSlot().setStackInSlot(0, ItemStack.EMPTY);
        }
        IItemHandlerModifiable baubles = bot.getInventory().getBaublesInventory();
        for (int i = 0; i < baubles.getSlots(); i++) {
            ItemStack stack = baubles.getStackInSlot(i);
            if (!stack.isEmpty()) {
                ItemStack copy = stack.copy();
                bot.getInventory().setBaubleSlotSilent(i, ItemStack.EMPTY);
                bot.entityDropItem(copy, 0.0F);
            }
        }
        for (ItemStack unloadedBauble : bot.getInventory().drainUnloadedBaublesForDrop()) {
            if (!unloadedBauble.isEmpty()) {
                bot.entityDropItem(unloadedBauble, 0.0F);
            }
        }
        for (ItemStack overflow : bot.getInventory().drainPreservedOverflowItems()) {
            if (!overflow.isEmpty()) {
                bot.entityDropItem(overflow, 0.0F);
            }
        }
    }

    static void clearHostileAggroOnSelf(EntityAutomaton bot) {
        if (bot.world.isRemote) {
            return;
        }
        List<EntityLiving> attackers = bot.world.getEntitiesWithinAABB(
                EntityLiving.class,
                bot.getEntityBoundingBox().grow(32.0D));
        for (EntityLiving mob : attackers) {
            if (mob == bot || mob instanceof EntityAutomaton) {
                continue;
            }
            if (mob.getAttackTarget() == bot) {
                mob.setAttackTarget(null);
                mob.getNavigator().clearPath();
            }
            if (mob.getRevengeTarget() == bot) {
                mob.setRevengeTarget(null);
            }
        }
    }
}
