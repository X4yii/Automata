package com.x4yi.automata.client.gui;

import com.x4yi.x4ui.api.client.gui.IGraphics;
import com.x4yi.x4ui.client.gui.component.GuiModelRender;

import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.client.RenderAutomaton;
import com.x4yi.automata.entity.EntityAutomaton;

@SideOnly(Side.CLIENT)
final class AutomatonPreviewRender extends GuiModelRender {

    private static final int PREVIEW_WIDTH = 56;
    private static final int PREVIEW_OFFSET_Y = 22;

    private final EntityAutomaton bot;

    AutomatonPreviewRender(EntityAutomaton bot, int height) {
        super(0, 0, PREVIEW_WIDTH, height);
        this.bot = bot;
        setEntity(bot);
    }

    @Override
    protected void renderSelf(IGraphics gfx, int mouseX, int mouseY, float partialTicks) {
        int absX = getAbsoluteX();
        int absY = getAbsoluteY();
        if (width <= 0 || height <= 0) {
            return;
        }
        int savedHurt = bot.hurtTime;
        int savedDeath = bot.deathTime;
        bot.hurtTime = 0;
        bot.deathTime = 0;
        RenderAutomaton.setGuiPreviewRender(true);
        gfx.pushClip(absX, absY, width, height);
        try {
            super.renderSelf(gfx, mouseX, mouseY - PREVIEW_OFFSET_Y, partialTicks);
        } finally {
            gfx.popClip();
            RenderAutomaton.setGuiPreviewRender(false);
            bot.hurtTime = savedHurt;
            bot.deathTime = savedDeath;
        }
    }
}
