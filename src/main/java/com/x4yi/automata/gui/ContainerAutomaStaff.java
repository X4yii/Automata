package com.x4yi.automata.gui;

import javax.annotation.Nonnull;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import com.x4yi.automata.item.ItemAutomaStaff;

public class ContainerAutomaStaff extends Container {

    public static final int TEMPLATE_SLOT_INDEX = 0;
    private static final int PLAYER_INV_START = 1;
    private static final int PLAYER_INV_END = 37;
    private static final int OFFSCREEN_COORD = -10000;

    private final EntityPlayer player;
    private final int lockedHotbarSlot;
    private final InventoryBasic templateInventory = new InventoryBasic("automata_staff_template", false, 1);

    public ContainerAutomaStaff(EntityPlayer player) {
        this.player = player;
        this.lockedHotbarSlot = player.inventory.currentItem;

        addSlotToContainer(new Slot(templateInventory, 0, OFFSCREEN_COORD, OFFSCREEN_COORD));

        InventoryPlayer playerInv = player.inventory;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlotToContainer(new Slot(playerInv, col + row * 9 + 9, OFFSCREEN_COORD, OFFSCREEN_COORD));
            }
        }
        for (int col = 0; col < 9; col++) {
            final int hotbarIndex = col;
            addSlotToContainer(new Slot(playerInv, col, OFFSCREEN_COORD, OFFSCREEN_COORD) {
                @Override
                public boolean canTakeStack(EntityPlayer playerIn) {
                    return hotbarIndex != lockedHotbarSlot && super.canTakeStack(playerIn);
                }
            });
        }
    }

    public Slot getTemplateSlot() {
        return inventorySlots.get(TEMPLATE_SLOT_INDEX);
    }

    @Nonnull
    public ItemStack getTemplateStack() {
        return templateInventory.getStackInSlot(0);
    }

    @Nonnull
    public ItemStack getStaffStack() {
        return player.getHeldItemMainhand();
    }

    @Nonnull
    @Override
    public ItemStack slotClick(int slotId, int dragType, net.minecraft.inventory.ClickType clickTypeIn, EntityPlayer playerIn) {
        if (clickTypeIn == net.minecraft.inventory.ClickType.SWAP && dragType == lockedHotbarSlot) {
            return ItemStack.EMPTY;
        }
        return super.slotClick(slotId, dragType, clickTypeIn, playerIn);
    }

    @Override
    public boolean canInteractWith(EntityPlayer playerIn) {
        if (playerIn != player || playerIn.inventory.currentItem != lockedHotbarSlot) {
            return false;
        }
        ItemStack held = playerIn.getHeldItemMainhand();
        return !held.isEmpty() && held.getItem() instanceof ItemAutomaStaff;
    }

    @Nonnull
    @Override
    public ItemStack transferStackInSlot(EntityPlayer playerIn, int index) {
        if (index < 0 || index >= inventorySlots.size()) {
            return ItemStack.EMPTY;
        }
        Slot slot = inventorySlots.get(index);
        if (slot == null || !slot.getHasStack() || !slot.canTakeStack(playerIn)) {
            return ItemStack.EMPTY;
        }
        ItemStack current = slot.getStack();
        ItemStack copy = current.copy();
        if (index == TEMPLATE_SLOT_INDEX) {
            if (!mergeItemStack(current, PLAYER_INV_START, PLAYER_INV_END, true)) {
                return ItemStack.EMPTY;
            }
        } else {
            if (!mergeItemStack(current, TEMPLATE_SLOT_INDEX, TEMPLATE_SLOT_INDEX + 1, false)) {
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
    public void onContainerClosed(EntityPlayer playerIn) {
        super.onContainerClosed(playerIn);
        if (!playerIn.world.isRemote) {
            clearContainer(playerIn, playerIn.world, templateInventory);
        }
    }
}
