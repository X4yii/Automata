
package com.x4yi.automata.client;

import com.x4yi.x4ui.client.gui.overlay.GuiOverlayManager;

import net.minecraftforge.client.event.ModelRegistryEvent;
import net.minecraftforge.fml.client.registry.RenderingRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.client.notice.MainMenuNoticeOverlay;
import com.x4yi.automata.entity.EntityAutomaton;

@SideOnly(Side.CLIENT)
@Mod.EventBusSubscriber(modid = AutomataMod.MOD_ID, value = Side.CLIENT)
public final class ClientInit {

    private static boolean overlaysRegistered;

    private ClientInit() {}

    public static void initClientOverlays() {
        if (overlaysRegistered) {
            return;
        }
        overlaysRegistered = true;
        GuiOverlayManager.INSTANCE.registerOverlay(new MainMenuNoticeOverlay());
    }

    @SubscribeEvent
    public static void registerRenderers(ModelRegistryEvent event) {
        RenderingRegistry.registerEntityRenderingHandler(EntityAutomaton.class, RenderAutomaton::new);
    }
}

