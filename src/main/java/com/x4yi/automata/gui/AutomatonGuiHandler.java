
package com.x4yi.automata.gui;

import javax.annotation.Nullable;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.network.IGuiHandler;

import com.x4yi.automata.entity.EntityAutomaton;

public class AutomatonGuiHandler implements IGuiHandler {

    public static final int GUI_AUTOMATON = 1;
    public static final int GUI_AUTOMA_STAFF = 2;

    @Nullable
    @Override
    public Object getServerGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (id == GUI_AUTOMA_STAFF) {
            net.minecraft.item.ItemStack held = player.getHeldItemMainhand();
            if (!held.isEmpty() && held.getItem() instanceof com.x4yi.automata.item.ItemAutomaStaff) {
                return new ContainerAutomaStaff(player);
            }
            return null;
        }
        if (id != GUI_AUTOMATON) {
            return null;
        }
        Entity entity = world.getEntityByID(x);
        if (entity instanceof EntityAutomaton bot && (bot.isOwnedBy(player) || player.canUseCommand(2, ""))) {
            return new ContainerAutomaton(bot, player);
        }
        return null;
    }

    @Nullable
    @Override
    public Object getClientGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (!world.isRemote) {
            return null;
        }
        if (id == GUI_AUTOMA_STAFF) {
            net.minecraft.item.ItemStack held = player.getHeldItemMainhand();
            if (held.isEmpty() || !(held.getItem() instanceof com.x4yi.automata.item.ItemAutomaStaff)) {
                return null;
            }
            try {
                Class<?> screenClass = Class.forName("com.x4yi.automata.client.gui.GuiAutomaStaffScreen");
                return screenClass
                        .getConstructor(ContainerAutomaStaff.class)
                        .newInstance(new ContainerAutomaStaff(player));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Failed to construct GuiAutomaStaffScreen", e);
            }
        }
        if (id != GUI_AUTOMATON) {
            return null;
        }
        Entity entity = world.getEntityByID(x);
        if (!(entity instanceof EntityAutomaton bot)) {
            return null;
        }
        try {
            Class<?> screenClass = Class.forName("com.x4yi.automata.client.gui.GuiAutomatonScreen");
            return screenClass
                    .getConstructor(ContainerAutomaton.class)
                    .newInstance(new ContainerAutomaton(bot, player));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to construct GuiAutomatonScreen", e);
        }
    }
}

