package com.x4yi.automata.item;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

public final class StaffModeIcons {

    private StaffModeIcons() {}

    public static ItemStack resolve(IStaffMode mode) {
        if (mode instanceof AutomaStaffMode staffMode) {
            return switch (staffMode) {
                case SELECT_ZONE -> new ItemStack(Items.MAP);
                case ASSIGN_SAVING_CHEST -> new ItemStack(Blocks.CHEST);
                case ASSIGN_SOURCE_CHEST -> new ItemStack(Blocks.TRAPPED_CHEST);
                case WHIP -> new ItemStack(Items.BLAZE_ROD);
                case TOGGLE_FOLLOW -> new ItemStack(Items.LEAD);
            };
        }
        if (mode instanceof DevStaffMode devMode) {
            return switch (devMode) {
                case DUPLICATE_BOT -> new ItemStack(Items.SPAWN_EGG);
                case REVIVE_BOTS -> new ItemStack(Items.TOTEM_OF_UNDYING);
                case FORCE_DOWNED -> new ItemStack(Items.BONE);
                case FORCE_TARGET -> new ItemStack(Items.IRON_SWORD);
                case SQUAD_RALLY -> new ItemStack(Items.COMPASS);
                case HEAL_AND_FEED -> new ItemStack(Items.GOLDEN_APPLE);
                case RESET_AI -> new ItemStack(Items.CLOCK);
            };
        }
        return ItemStack.EMPTY;
    }
}
