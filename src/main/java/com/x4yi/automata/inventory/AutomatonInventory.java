package com.x4yi.automata.inventory;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.wrapper.CombinedInvWrapper;

import com.x4yi.automata.compat.BaublesCompat;
import com.x4yi.automata.compat.UsefulBackpacksCompat;
import com.x4yi.automata.entity.EntityAutomaton;

public class AutomatonInventory {

    public static final int MAIN_SLOTS = 27;

    @Nullable
    private final EntityAutomaton owner;
    private final int baubleSlotCount;
    private final ItemStack[] trackedBaubles;
    private boolean suppressBaubleLifecycle;
    @Nullable
    private NBTTagCompound preservedRawBaublesWhenUnloaded;
    private final List<ItemStack> preservedOverflowItems = new ArrayList<>();

    private final ItemStackHandler mainInventory = new ItemStackHandler(MAIN_SLOTS);
    private final ItemStackHandler baublesInventory;
    @Nullable
    private ItemStack cachedBackpackRef = ItemStack.EMPTY;
    @Nullable
    private UsefulBackpackItemHandler cachedBackpackHandler;
    @Nullable
    private CombinedInvWrapper cachedCombinedInventory;
    private final ItemStackHandler backpackSlot = new ItemStackHandler(1) {
        @Override
        public boolean isItemValid(int slot, @Nonnull ItemStack stack) {
            return isBackpackItem(stack);
        }

        @Override
        public int getSlotLimit(int slot) {
            return 1;
        }

        @Override
        protected void onContentsChanged(int slot) {
            invalidateBackpackCache();
        }
    };

    public AutomatonInventory() {
        this(null);
    }

    public AutomatonInventory(@Nullable EntityAutomaton owner) {
        this.owner = owner;
        this.baubleSlotCount = Math.max(0, BaublesCompat.getConfiguredSlotCount());
        this.trackedBaubles = new ItemStack[this.baubleSlotCount];
        for (int i = 0; i < this.baubleSlotCount; i++) {
            this.trackedBaubles[i] = ItemStack.EMPTY;
        }
        this.baublesInventory = new ItemStackHandler(this.baubleSlotCount) {
            @Override
            public boolean isItemValid(int slot, @Nonnull ItemStack stack) {
                return BaublesCompat.canEquipInSlot(stack, slot, owner);
            }

            @Override
            public int getSlotLimit(int slot) {
                return 1;
            }

            @Override
            protected void onContentsChanged(int slot) {
                handleBaubleSlotChanged(slot);
            }
        };
    }

    private void handleBaubleSlotChanged(int slot) {
        if (slot < 0 || slot >= trackedBaubles.length) {
            return;
        }
        ItemStack current = baublesInventory.getStackInSlot(slot);
        ItemStack prev = trackedBaubles[slot];
        if (ItemStack.areItemStacksEqual(prev, current)) {
            return;
        }
        trackedBaubles[slot] = current.isEmpty() ? ItemStack.EMPTY : current.copy();
        if (suppressBaubleLifecycle || owner == null || owner.world == null || owner.world.isRemote) {
            return;
        }
        if (!prev.isEmpty()) {
            BaublesCompat.onUnequipped(owner, prev);
        }
        if (!current.isEmpty()) {
            BaublesCompat.onEquipped(owner, current);
            ItemStack after = baublesInventory.getStackInSlot(slot);
            trackedBaubles[slot] = after.isEmpty() ? ItemStack.EMPTY : after.copy();
        }
    }

    public List<ItemStack> drainPreservedOverflowItems() {
        if (preservedOverflowItems.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        List<ItemStack> drained = new ArrayList<>(preservedOverflowItems);
        preservedOverflowItems.clear();
        return drained;
    }

    public List<ItemStack> drainUnloadedBaublesForDrop() {
        if (preservedRawBaublesWhenUnloaded == null) {
            return java.util.Collections.emptyList();
        }
        ItemStackHandler loaded = new ItemStackHandler();
        loaded.deserializeNBT(preservedRawBaublesWhenUnloaded);
        preservedRawBaublesWhenUnloaded = null;
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < loaded.getSlots(); i++) {
            ItemStack stack = loaded.getStackInSlot(i);
            if (!stack.isEmpty()) {
                out.add(stack);
            }
        }
        return out;
    }

    public void tryFlushOverflowToMain() {
        if (preservedOverflowItems.isEmpty()) {
            return;
        }
        List<ItemStack> remaining = new ArrayList<>();
        IItemHandlerModifiable combined = getCombinedInventory();
        for (ItemStack stack : preservedOverflowItems) {
            if (stack.isEmpty()) {
                continue;
            }
            ItemStack rem = ItemHandlerHelper.insertItemStacked(combined, stack.copy(), false);
            if (!rem.isEmpty()) {
                remaining.add(rem);
            }
        }
        preservedOverflowItems.clear();
        preservedOverflowItems.addAll(remaining);
    }

    public IItemHandlerModifiable getCapabilityInventory() {
        return capabilityDelegate;
    }

    private final IItemHandlerModifiable capabilityDelegate = new IItemHandlerModifiable() {
        @Override
        public int getSlots() {
            return getCombinedInventory().getSlots();
        }

        @Nonnull
        @Override
        public ItemStack getStackInSlot(int slot) {
            return getCombinedInventory().getStackInSlot(slot);
        }

        @Nonnull
        @Override
        public ItemStack insertItem(int slot, @Nonnull ItemStack stack, boolean simulate) {
            return getCombinedInventory().insertItem(slot, stack, simulate);
        }

        @Nonnull
        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return getCombinedInventory().extractItem(slot, amount, simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            return getCombinedInventory().getSlotLimit(slot);
        }

        @Override
        public boolean isItemValid(int slot, @Nonnull ItemStack stack) {
            return getCombinedInventory().isItemValid(slot, stack);
        }

        @Override
        public void setStackInSlot(int slot, @Nonnull ItemStack stack) {
            getCombinedInventory().setStackInSlot(slot, stack);
        }
    };

    public void setBaubleSlotSilent(int slot, @Nonnull ItemStack stack) {
        if (slot < 0 || slot >= baublesInventory.getSlots()) {
            return;
        }
        suppressBaubleLifecycle = true;
        try {
            baublesInventory.setStackInSlot(slot, stack);
            trackedBaubles[slot] = stack.isEmpty() ? ItemStack.EMPTY : stack.copy();
        } finally {
            suppressBaubleLifecycle = false;
        }
    }

    public int getBaubleSlotCount() {
        return baubleSlotCount;
    }

    public static boolean isBackpackItem(@Nonnull ItemStack stack) {
        return UsefulBackpacksCompat.isUsefulBackpack(stack);
    }

    private void invalidateBackpackCache() {
        cachedBackpackRef = ItemStack.EMPTY;
        cachedBackpackHandler = null;
        cachedCombinedInventory = null;
    }

    public ItemStackHandler getMainInventory() {
        return mainInventory;
    }

    public ItemStackHandler getBackpackSlot() {
        return backpackSlot;
    }

    public ItemStackHandler getBaublesInventory() {
        return baublesInventory;
    }

    @Nonnull
    public ItemStack getEquippedBackpack() {
        return backpackSlot.getStackInSlot(0);
    }

    @Nullable
    public IItemHandlerModifiable getBackpackHandler() {
        ItemStack backpack = getEquippedBackpack();
        if (backpack.isEmpty() || !UsefulBackpacksCompat.isUsefulBackpack(backpack)) {
            invalidateBackpackCache();
            return null;
        }
        if (cachedBackpackHandler != null && cachedBackpackRef == backpack) {
            return cachedBackpackHandler;
        }
        cachedBackpackRef = backpack;
        cachedBackpackHandler = new UsefulBackpackItemHandler(backpack);
        cachedCombinedInventory = new CombinedInvWrapper(mainInventory, cachedBackpackHandler);
        return cachedBackpackHandler;
    }

    public IItemHandlerModifiable getCombinedInventory() {
        IItemHandlerModifiable backpackHandler = getBackpackHandler();
        if (backpackHandler != null && cachedCombinedInventory != null) {
            return cachedCombinedInventory;
        }
        return mainInventory;
    }

    @Nonnull
    public ItemStack consumeOneFood() {
        IItemHandlerModifiable combined = getCombinedInventory();
        int bestSlot = -1;
        float bestScore = 0.0F;
        for (int i = 0; i < combined.getSlots(); i++) {
            ItemStack stack = combined.getStackInSlot(i);
            if (stack.isEmpty() || !(stack.getItem() instanceof ItemFood)) {
                continue;
            }
            float score = scoreFood(stack);
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }
        if (bestSlot >= 0) {
            ItemStack extracted = combined.extractItem(bestSlot, 1, false);
            if (!extracted.isEmpty()) {
                return extracted;
            }
        }
        return ItemStack.EMPTY;
    }

    public static float scoreFood(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof ItemFood food)) {
            return Float.NEGATIVE_INFINITY;
        }
        int hunger = food.getHealAmount(stack);
        float saturationRestored = hunger * food.getSaturationModifier(stack) * 2.0F;
        float score = saturationRestored * 10.0F + hunger;
        net.minecraft.item.Item item = stack.getItem();
        if (item == net.minecraft.init.Items.ROTTEN_FLESH
                || item == net.minecraft.init.Items.SPIDER_EYE
                || item == net.minecraft.init.Items.POISONOUS_POTATO
                || (item == net.minecraft.init.Items.FISH && stack.getMetadata() == 3)) {
            score -= 1000.0F;
        }
        return score;
    }

    public NBTTagCompound serializeNBT() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag("Main", mainInventory.serializeNBT());
        tag.setTag("Backpack", backpackSlot.serializeNBT());
        if (baubleSlotCount > 0) {
            tag.setTag("Baubles", baublesInventory.serializeNBT());
        } else if (preservedRawBaublesWhenUnloaded != null) {
            tag.setTag("Baubles", preservedRawBaublesWhenUnloaded.copy());
        }
        if (!preservedOverflowItems.isEmpty()) {
            ItemStackHandler overflow = new ItemStackHandler(preservedOverflowItems.size());
            for (int i = 0; i < preservedOverflowItems.size(); i++) {
                overflow.setStackInSlot(i, preservedOverflowItems.get(i).copy());
            }
            tag.setTag("BaublesOverflow", overflow.serializeNBT());
        }
        return tag;
    }

    public void deserializeNBT(NBTTagCompound tag) {
        if (tag.hasKey("Main")) {
            mainInventory.deserializeNBT(tag.getCompoundTag("Main"));
        }
        if (tag.hasKey("Backpack")) {
            backpackSlot.deserializeNBT(tag.getCompoundTag("Backpack"));
        }
        invalidateBackpackCache();
        preservedRawBaublesWhenUnloaded = null;
        preservedOverflowItems.clear();
        suppressBaubleLifecycle = true;
        try {
            for (int i = 0; i < baublesInventory.getSlots(); i++) {
                baublesInventory.setStackInSlot(i, ItemStack.EMPTY);
                trackedBaubles[i] = ItemStack.EMPTY;
            }
            if (tag.hasKey("Baubles")) {
                NBTTagCompound baublesTag = tag.getCompoundTag("Baubles");
                if (baubleSlotCount == 0) {
                    preservedRawBaublesWhenUnloaded = baublesTag.copy();
                } else {
                    ItemStackHandler loaded = new ItemStackHandler();
                    loaded.deserializeNBT(baublesTag);
                    int copyCount = Math.min(loaded.getSlots(), baublesInventory.getSlots());
                    for (int i = 0; i < copyCount; i++) {
                        ItemStack stack = loaded.getStackInSlot(i);
                        baublesInventory.setStackInSlot(i, stack);
                        trackedBaubles[i] = stack.isEmpty() ? ItemStack.EMPTY : stack.copy();
                    }
                    for (int i = baublesInventory.getSlots(); i < loaded.getSlots(); i++) {
                        spillOrPreserveOverflow(loaded.getStackInSlot(i));
                    }
                }
            }
            if (tag.hasKey("BaublesOverflow")) {
                ItemStackHandler prevOverflow = new ItemStackHandler();
                prevOverflow.deserializeNBT(tag.getCompoundTag("BaublesOverflow"));
                for (int i = 0; i < prevOverflow.getSlots(); i++) {
                    spillOrPreserveOverflow(prevOverflow.getStackInSlot(i));
                }
            }
        } finally {
            suppressBaubleLifecycle = false;
        }
    }

    private void spillOrPreserveOverflow(ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        ItemStack rem = ItemHandlerHelper.insertItemStacked(mainInventory, stack.copy(), false);
        if (!rem.isEmpty()) {
            preservedOverflowItems.add(rem);
        }
    }
}
