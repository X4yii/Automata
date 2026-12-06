package com.x4yi.automata.client.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.GuiScrollPanel;
import com.x4yi.x4ui.client.gui.component.layout.FlexAlign;
import com.x4yi.x4ui.client.gui.component.layout.FlexDirection;
import com.x4yi.x4ui.client.gui.utils.Insets;

import org.junit.jupiter.api.Test;

class GuiLayoutRegressionTest {

    @Test
    void dashboardAndConfigWindowLayoutsNeverCollapseAcrossGuiScales() {
        int[][] viewports = {
                { 960, 540 },
                { 640, 360 },
                { 480, 270 },
                { 427, 240 }
        };

        for (int[] vp : viewports) {
            int winW = Math.min(AutomataUiTheme.MAX_WINDOW_W, Math.max(200, vp[0] - 32));
            int winH = Math.min(AutomataUiTheme.MAX_WINDOW_H, Math.max(140, vp[1] - 32));

            GuiPanel window = new GuiPanel(0, 0, winW, winH)
                    .withFlexDirection(FlexDirection.VERTICAL)
                    .withAlignItems(FlexAlign.STRETCH)
                    .withHugContent(false)
                    .withGap(6)
                    .withPadding(8);

            GuiPanel header = window.add(GuiPanel.row(6)
                    .withHugContent(false)
                    .withPercentWidth(1.0F)
                    .withPadding(new Insets(0, 6, 0, 6))
                    .withAlignItems(FlexAlign.CENTER));
            header.withSize(0, 24);

            GuiPanel bodyRow = window.add(GuiPanel.row(8)
                    .withHugContent(false)
                    .withPercentWidth(-1.0F)
                    .withAlignItems(FlexAlign.STRETCH));
            bodyRow.withFlex(1.0F, 1.0F).withMinHeight(110);

            GuiPanel sidebar = bodyRow.add(GuiPanel.column(4)
                    .withHugContent(false)
                    .withPercentWidth(0.24F)
                    .withPadding(6)
                    .withAlignItems(FlexAlign.CENTER));
            sidebar.withMinWidth(68);

            GuiPanel contentHost = bodyRow.add(GuiPanel.column(0)
                    .withHugContent(false)
                    .withPercentWidth(-1.0F)
                    .withPadding(0));
            contentHost.withFlex(1.0F, 1.0F);

            GuiScrollPanel tabScroll = contentHost.add(AutomataUiTheme.createTabScroll());
            GuiPanel row = GuiPanel.row(4).withHugContent(true).withPercentWidth(1.0F);
            GuiButton leftBtn = row.add(GuiButton.of("Left", () -> {}),
                    b -> b.withSize(0, 16).withPercentWidth(-1.0F).withFlex(1.0F, 1.0F));
            GuiButton rightBtn = row.add(GuiButton.of("Right", () -> {}),
                    b -> b.withSize(0, 16).withPercentWidth(-1.0F).withFlex(1.0F, 1.0F));
            tabScroll.add(row);

            for (int frame = 0; frame < 3; frame++) {
                window.update(0.016F);
            }

            int expectedInnerW = winW - 16;
            int expectedBodyH = winH - 16 - 24 - 6;

            assertEquals(expectedInnerW, bodyRow.getWidth(), "bodyRow width at " + vp[0] + "x" + vp[1]);
            assertEquals(expectedBodyH, bodyRow.getHeight(), "bodyRow height at " + vp[0] + "x" + vp[1]);
            assertTrue(sidebar.getWidth() >= 68, "sidebar minWidth");
            assertEquals(expectedBodyH, sidebar.getHeight(), "sidebar height");
            assertEquals(expectedInnerW - sidebar.getWidth() - 8, contentHost.getWidth(), "contentHost width");
            assertEquals(expectedBodyH, contentHost.getHeight(), "contentHost height");
            assertEquals(contentHost.getWidth(), tabScroll.getWidth(), "tabScroll width");
            assertEquals(contentHost.getHeight(), tabScroll.getHeight(), "tabScroll height");

            assertEquals(0, tabScroll.getPadding().left, "outer scroll padding should be 0");
            assertEquals(6, tabScroll.getContentPanel().getPadding().left, "content padding should be 6");
            assertEquals(6, tabScroll.getContentPanel().getPadding().right, "content padding should be 6");

            assertTrue(leftBtn.getWidth() > 40, "leftBtn should have positive flex width");
            assertTrue(rightBtn.getWidth() > 40, "rightBtn should have positive flex width");
            assertTrue(rightBtn.getX() + rightBtn.getWidth() <= row.getWidth(),
                    "flex row buttons must not overflow row width");
        }
    }

    @Test
    void hudPillPreservesAnimatedDimensionsOnUpdate() {
        GuiPanel pill = GuiPanel.row(4)
                .withHugContent(false)
                .withPercentWidth(-1.0F)
                .withAlignItems(FlexAlign.CENTER)
                .withCornerRadius(3)
                .withPadding(3);
        pill.withPosition(100, 200).withSize(118, 18);
        pill.update(0.016F);

        assertEquals(118, pill.getWidth());
        assertEquals(18, pill.getHeight());

        pill.withSize(88, 14);
        pill.update(0.016F);

        assertEquals(88, pill.getWidth());
        assertEquals(14, pill.getHeight());
    }
}
