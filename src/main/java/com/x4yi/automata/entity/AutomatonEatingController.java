package com.x4yi.automata.entity;

import net.minecraft.init.SoundEvents;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumHand;
import net.minecraft.world.WorldServer;
import net.minecraftforge.items.ItemHandlerHelper;

import com.x4yi.automata.world.FakePlayerService;

public final class AutomatonEatingController {

    private static final String NBT_EATING_TICKS = "EatingTicks";
    private static final String NBT_EATING_ITEM = "EatingItem";
    private static final String NBT_SAVED_MAINHAND = "SavedMainhandBeforeEat";
    private static final int MIN_EAT_TICKS = 16;
    private static final int DEFAULT_EAT_TICKS = 32;

    private int eatingTicksRemaining;
    private ItemStack eatingItemStack = ItemStack.EMPTY;
    private ItemStack savedMainhandBeforeEat = ItemStack.EMPTY;

    public boolean isEating() {
        return eatingTicksRemaining > 0 && !eatingItemStack.isEmpty();
    }

    public ItemStack getEatingItemStack() {
        return eatingItemStack;
    }

    public ItemStack getSavedMainhandBeforeEat() {
        return savedMainhandBeforeEat;
    }

    public void startEating(EntityAutomaton bot, ItemStack foodStack) {
        if (foodStack.isEmpty()) {
            return;
        }
        savedMainhandBeforeEat = bot.getHeldItemMainhand().copy();
        eatingItemStack = foodStack;
        eatingTicksRemaining = computeEatDurationTicks(foodStack);
        bot.setHeldItem(EnumHand.MAIN_HAND, foodStack.copy());
        bot.setActiveHand(EnumHand.MAIN_HAND);
    }

    public void tick(EntityAutomaton bot, WorldServer worldServer) {
        if (!isEating()) {
            return;
        }
        if (!bot.isHandActive()) {
            bot.setActiveHand(EnumHand.MAIN_HAND);
        }
        if (eatingTicksRemaining % 4 == 0) {
            bot.playSound(SoundEvents.ENTITY_GENERIC_EAT, 0.5F, 0.9F + bot.getRNG().nextFloat() * 0.2F);
        }
        eatingTicksRemaining--;
        if (eatingTicksRemaining > 0) {
            return;
        }
        bot.resetActiveHand();
        ItemStack toConsume = eatingItemStack;
        ItemStack restoreMain = savedMainhandBeforeEat;
        eatingItemStack = ItemStack.EMPTY;
        savedMainhandBeforeEat = ItemStack.EMPTY;
        eatingTicksRemaining = 0;

        ItemStack leftover = FakePlayerService.consumeFoodLikePlayer(worldServer, bot, toConsume);
        bot.setHeldItem(EnumHand.MAIN_HAND, restoreMain);
        if (!leftover.isEmpty()) {
            ItemStack rem = ItemHandlerHelper.insertItemStacked(bot.getInventory().getCombinedInventory(), leftover, false);
            if (!rem.isEmpty()) {
                bot.entityDropItem(rem, 0.0F);
            }
        }
        bot.playSound(SoundEvents.ENTITY_PLAYER_BURP, 0.5F, 0.9F + bot.getRNG().nextFloat() * 0.1F);
    }

    public void cancel(EntityAutomaton bot) {
        if (!isEating()) {
            return;
        }
        bot.resetActiveHand();
        ItemStack returnFood = eatingItemStack;
        ItemStack restoreMain = savedMainhandBeforeEat;
        eatingItemStack = ItemStack.EMPTY;
        savedMainhandBeforeEat = ItemStack.EMPTY;
        eatingTicksRemaining = 0;

        bot.setHeldItem(EnumHand.MAIN_HAND, restoreMain);
        if (!returnFood.isEmpty()) {
            ItemStack rem = ItemHandlerHelper.insertItemStacked(bot.getInventory().getCombinedInventory(), returnFood, false);
            if (!rem.isEmpty()) {
                bot.entityDropItem(rem, 0.0F);
            }
        }
    }

    public void writeToNBT(NBTTagCompound compound) {
        if (!isEating()) {
            return;
        }
        compound.setInteger(NBT_EATING_TICKS, eatingTicksRemaining);
        compound.setTag(NBT_EATING_ITEM, eatingItemStack.writeToNBT(new NBTTagCompound()));
        if (!savedMainhandBeforeEat.isEmpty()) {
            compound.setTag(NBT_SAVED_MAINHAND, savedMainhandBeforeEat.writeToNBT(new NBTTagCompound()));
        }
    }

    public void readFromNBT(NBTTagCompound compound) {
        eatingTicksRemaining = Math.max(0, compound.getInteger(NBT_EATING_TICKS));
        eatingItemStack = compound.hasKey(NBT_EATING_ITEM)
                ? new ItemStack(compound.getCompoundTag(NBT_EATING_ITEM))
                : ItemStack.EMPTY;
        savedMainhandBeforeEat = compound.hasKey(NBT_SAVED_MAINHAND)
                ? new ItemStack(compound.getCompoundTag(NBT_SAVED_MAINHAND))
                : ItemStack.EMPTY;
        if (eatingTicksRemaining <= 0 || eatingItemStack.isEmpty()) {
            eatingTicksRemaining = 0;
            eatingItemStack = ItemStack.EMPTY;
            savedMainhandBeforeEat = ItemStack.EMPTY;
        }
    }

    public static int computeEatDurationTicks(ItemStack foodStack) {
        if (foodStack.isEmpty()) {
            return DEFAULT_EAT_TICKS;
        }
        int duration = foodStack.getMaxItemUseDuration();
        if (duration > 0) {
            return Math.max(MIN_EAT_TICKS, duration);
        }
        if (foodStack.getItem() instanceof ItemFood) {
            return DEFAULT_EAT_TICKS;
        }
        return MIN_EAT_TICKS;
    }
}
