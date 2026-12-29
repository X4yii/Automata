package com.x4yi.automata.client.gui;

import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiLabel;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.GuiProgressBar;
import com.x4yi.x4ui.client.gui.component.GuiScrollPanel;

import net.minecraft.client.resources.I18n;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public final class AutomataUiTheme {

    public static final int MAX_WINDOW_W = 480;
    public static final int MAX_WINDOW_H = 300;
    public static final int MIN_WINDOW_W = 300;
    public static final int MIN_WINDOW_H = 200;

    public static final int BTN_H = 18;
    public static final int SMALL_BTN_H = 16;
    public static final int ROW_GAP = 4;
    public static final int SLOT_SIZE = 18;
    public static final int STAT_BAR_W = 58;
    public static final int STAT_BAR_LOAD_W = 54;
    public static final int STAT_BAR_H = 12;
    public static final float MAX_FOOD_VALUE = 20.0F;
    public static final double COMBAT_RADIUS_MIN = 4.0D;
    public static final double COMBAT_RADIUS_MAX = 64.0D;
    public static final double COMBAT_RADIUS_STEP = 1.0D;

    public static final int COLOR_BG = 0xF41E1E1E;
    public static final int COLOR_SURFACE = 0xFF252526;
    public static final int COLOR_CARD = 0xFF2B2B2D;
    public static final int COLOR_BORDER = 0xFF3F3F46;
    public static final int COLOR_TRACK = 0xFF18181B;
    public static final int COLOR_ACCENT = 0xFF60A5FA;
    public static final int COLOR_GREEN = 0xFF4ADE80;
    public static final int COLOR_AMBER = 0xFFFBBF24;
    public static final int COLOR_RED = 0xFFF87171;
    public static final int COLOR_TEXT = 0xFFF4F4F5;
    public static final int COLOR_MUTED = 0xFFA1A1AA;
    public static final float STAT_BAR_SMOOTH_SPEED = 4.0F;

    private AutomataUiTheme() {}

    public static String tr(String key, Object... args) {
        try {
            return I18n.format(key, args);
        } catch (NullPointerException ex) {
            return key;
        }
    }

    public static GuiPanel row(int gap) {
        return GuiPanel.row(gap).withHugContent(true).withPercentWidth(1.0F);
    }

    public static GuiButton flexButton(String label, Runnable action, GuiButton.Variant variant, int height) {
        GuiButton btn = GuiButton.of(label, action).withVariant(variant);
        btn.withSize(0, height).withPercentWidth(-1.0F).withFlex(1.0F, 1.0F);
        return btn;
    }

    public static GuiPanel makeCard(String title, int gap) {
        GuiPanel card = GuiPanel.card(6, gap)
                .withBackgroundColor(COLOR_CARD)
                .withCornerRadius(4)
                .withBorder(1, COLOR_BORDER)
                .withHugContent(true)
                .withPercentWidth(1.0F);
        card.add(GuiLabel.of(title, COLOR_TEXT), heading -> heading.withPercentWidth(1.0F));
        return card;
    }

    public static GuiScrollPanel createTabScroll() {
        GuiScrollPanel scroll = GuiScrollPanel.vertical(200, 6);
        scroll.withPercentSize(1.0F, 1.0F);
        scroll.withContentPadding(6);
        return scroll;
    }

    public static GuiProgressBar makeStatBar(int width, int height, String initialLabel, int barColor) {
        return new GuiProgressBar(0, 0, width, height)
                .withColors(COLOR_TRACK, barColor)
                .withSmoothSpeed(STAT_BAR_SMOOTH_SPEED)
                .withOverlayText(initialLabel);
    }

    public static String formatPos(BlockPos pos) {
        if (pos == null) {
            return tr("gui.automata.common.unset");
        }
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }
}
