package com.x4yi.automata.client.gui.config;

import com.x4yi.x4ui.api.client.gui.IGraphics;
import com.x4yi.x4ui.client.gui.component.GuiComponent;

import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.client.gui.AutomataUiTheme;

@SideOnly(Side.CLIENT)
final class ConfigMarqueeWidgets {

    private ConfigMarqueeWidgets() {}

    static float computeMarqueeOffset(int textWidth, int availableWidth, float elapsedSeconds) {
        if (textWidth <= availableWidth || availableWidth <= 0) {
            return 0.0F;
        }
        float overflow = (float) (textWidth - availableWidth);
        float pause = 1.0F;
        float speedPxPerSec = 26.0F;
        float scrollTime = overflow / speedPxPerSec;
        float cycle = pause + scrollTime + pause + scrollTime;
        float t = elapsedSeconds % cycle;
        if (t < pause) {
            return 0.0F;
        }
        t -= pause;
        if (t < scrollTime) {
            return (t / scrollTime) * overflow;
        }
        t -= scrollTime;
        if (t < pause) {
            return overflow;
        }
        t -= pause;
        return overflow * (1.0F - (t / scrollTime));
    }

    static void drawClippedMarqueeText(
            IGraphics gfx,
            String text,
            int boxX,
            int boxY,
            int boxW,
            int boxH,
            int textY,
            int color,
            float elapsedSeconds) {
        int textW = gfx.getStringWidth(text);
        int pad = 4;
        int availW = Math.max(8, boxW - pad * 2);
        float offset = computeMarqueeOffset(textW, availW, elapsedSeconds);

        gfx.pushClip(boxX + pad, boxY, Math.max(1, availW), Math.max(1, boxH));
        try {
            gfx.drawString(text, (boxX + pad) - offset, textY, color, true);
        } finally {
            gfx.popClip();
        }
    }

    static final class MarqueeLabel extends GuiComponent {
        private final String text;
        private final int color;
        private float elapsed = 0.0F;

        MarqueeLabel(int width, int height, String text, int color) {
            super(0, 0, width, height);
            this.text = text;
            this.color = color;
        }

        @Override
        public void update(float deltaTime) {
            super.update(deltaTime);
            this.elapsed += Math.max(0.001F, Math.min(0.05F, deltaTime));
        }

        @Override
        protected void renderSelf(IGraphics gfx, int mouseX, int mouseY, float partialTicks) {
            int absX = getAbsoluteX();
            int absY = getAbsoluteY();
            drawClippedMarqueeText(gfx, text, absX, absY, width, height, absY + Math.max(0, (height - 8) / 2), color, elapsed);
        }
    }

    static final class MarqueeButton extends GuiComponent {
        private final String text;
        private final int textColor;
        private final int bgColor;
        private final int borderColor;
        private final Runnable onClick;
        private float elapsed = 0.0F;

        MarqueeButton(int width, int height, String text, int textColor, int bgColor, int borderColor, Runnable onClick) {
            super(0, 0, width, height);
            this.text = text;
            this.textColor = textColor;
            this.bgColor = bgColor;
            this.borderColor = borderColor;
            this.onClick = onClick;
        }

        @Override
        public void update(float deltaTime) {
            super.update(deltaTime);
            this.elapsed += Math.max(0.001F, Math.min(0.05F, deltaTime));
        }

        @Override
        protected void renderSelf(IGraphics gfx, int mouseX, int mouseY, float partialTicks) {
            int absX = getAbsoluteX();
            int absY = getAbsoluteY();
            boolean hovered = isMouseOver(mouseX, mouseY);
            int bg = hovered ? AutomataUiTheme.COLOR_CARD : bgColor;
            int border = hovered ? AutomataUiTheme.COLOR_ACCENT : borderColor;
            gfx.drawRoundedRect(absX, absY, width, height, 3, bg);
            gfx.drawRoundedBorder(absX, absY, width, height, 3, 1, border);
            drawClippedMarqueeText(gfx, text, absX, absY, width, height, absY + Math.max(0, (height - 8) / 2), textColor, elapsed);
        }

        @Override
        public boolean onMouseClick(int mouseX, int mouseY, int button) {
            if (button == 0 && isMouseOver(mouseX, mouseY)) {
                if (onClick != null) {
                    onClick.run();
                }
                return true;
            }
            return false;
        }
    }
}
