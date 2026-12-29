package com.x4yi.automata.client.gui.config;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import com.x4yi.x4ui.api.client.gui.IGraphics;
import com.x4yi.x4ui.client.gui.base.GuiBaseScreen;
import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiComponent;
import com.x4yi.x4ui.client.gui.component.GuiDropdown;
import com.x4yi.x4ui.client.gui.component.GuiLabel;
import com.x4yi.x4ui.client.gui.component.GuiMarkdown;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.GuiScrollPanel;
import com.x4yi.x4ui.client.gui.component.GuiTextInput;
import com.x4yi.x4ui.client.gui.component.GuiToggle;
import com.x4yi.x4ui.client.gui.component.layout.FlexAlign;
import com.x4yi.x4ui.client.gui.component.layout.FlexDirection;
import com.x4yi.x4ui.client.gui.component.slider.GuiSliderDouble;
import com.x4yi.x4ui.client.gui.component.slider.GuiSliderInt;
import com.x4yi.x4ui.client.gui.utils.Insets;
import com.x4yi.x4ui.common.State;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.config.ConfigGuiType;
import net.minecraftforge.fml.client.config.IConfigElement;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.client.gui.AutomataUiTheme;

@SideOnly(Side.CLIENT)
public class GuiAutomataConfigScreen extends GuiBaseScreen {

    private final List<ConfigEntryModel> entries;
    private final State<String> searchQuery = new State<>("");
    private ConfigEntryModel selectedEntry;

    private GuiPanel window;
    private GuiPanel bodyRow;
    private GuiScrollPanel masterScroll;
    private GuiPanel masterList;
    private GuiPanel detailPanel;

    public GuiAutomataConfigScreen(GuiScreen parentScreen) {
        super(parentScreen, "Automata Config");
        this.entries = ConfigEntryModel.loadFromAutomataConfig();
        this.selectedEntry = entries.isEmpty() ? null : entries.get(0);
        setDimBackground(true);
    }

    @Override
    protected void initComponents() {
        window = createCenteredWindow(AutomataUiTheme.MAX_WINDOW_W, AutomataUiTheme.MAX_WINDOW_H)
                .withFlexDirection(FlexDirection.VERTICAL)
                .withAlignItems(FlexAlign.STRETCH)
                .withGap(6)
                .withPadding(8)
                .withBackgroundColor(AutomataUiTheme.COLOR_BG)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(6);

        window.add(buildHeaderBar());

        bodyRow = window.add(GuiPanel.row(8)
                .withHugContent(false)
                .withPercentWidth(-1.0F)
                .withAlignItems(FlexAlign.STRETCH));
        bodyRow.withFlex(1.0F, 1.0F).withMinHeight(110);

        GuiPanel masterFrame = bodyRow.add(GuiPanel.column(4)
                .withPercentWidth(0.38F)
                .withHugContent(false)
                .withPadding(4)
                .withBackgroundColor(AutomataUiTheme.COLOR_SURFACE)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(4));

        masterScroll = masterFrame.add(AutomataUiTheme.createTabScroll());
        masterList = masterScroll.add(GuiPanel.column(3).withHugContent(true).withPercentWidth(1.0F));

        detailPanel = bodyRow.add(GuiPanel.column(6)
                .withHugContent(false)
                .withPercentWidth(-1.0F)
                .withAlignItems(FlexAlign.STRETCH)
                .withPadding(8)
                .withBackgroundColor(AutomataUiTheme.COLOR_CARD)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(4));
        detailPanel.withFlex(1.0F, 1.0F);

        window.add(buildFooterBar());

        rebuildMasterList();
        rebuildDetailPanel();
    }

    private GuiPanel buildHeaderBar() {
        GuiPanel header = GuiPanel.row(8)
                .withHugContent(false)
                .withPercentWidth(1.0F)
                .withPadding(new Insets(0, 6, 0, 6))
                .withBackgroundColor(AutomataUiTheme.COLOR_SURFACE)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(4)
                .withAlignItems(FlexAlign.CENTER);
        header.withSize(0, 24);

        header.add(GuiLabel.of(tr("gui.automata.config.title", "AUTOMATA CONFIG"), AutomataUiTheme.COLOR_TEXT));
        header.add(GuiPanel.spacer());

        header.add(GuiTextInput.of(searchQuery), input -> {
            input.withSize(120, 16).withPercentWidth(0.38F);
            input.setPlaceholder(tr("gui.automata.config.search", "Search..."));
            input.setOnTextChanged(q -> rebuildMasterList());
        });
        return header;
    }

    private GuiPanel buildFooterBar() {
        GuiPanel footer = GuiPanel.row(6)
                .withHugContent(false)
                .withPercentWidth(1.0F)
                .withAlignItems(FlexAlign.CENTER);
        footer.withSize(0, 22);

        footer.add(GuiButton.of(tr("gui.automata.config.reset_all", "Reset All"), () -> {
            for (ConfigEntryModel entry : entries) {
                entry.resetToDefault();
            }
            rebuildMasterList();
            rebuildDetailPanel();
        }), btn -> btn.withSize(70, 18));
        footer.add(GuiPanel.spacer());
        footer.add(GuiButton.of(tr("gui.automata.config.cancel", "Cancel"), this::closeScreen),
                btn -> btn.withSize(64, 18));
        footer.add(GuiButton.of(tr("gui.automata.config.save_done", "Save & Done"), this::saveAndClose)
                .withVariant(GuiButton.Variant.PRIMARY),
                btn -> btn.withSize(82, 18));
        return footer;
    }

    private void rebuildMasterList() {
        if (masterList == null) {
            return;
        }
        masterList.clearChildren();
        String query = searchQuery.get();
        int currentWinW = window != null && window.getWidth() > 0 ? window.getWidth() : AutomataUiTheme.MAX_WINDOW_W;
        int approxColPx = Math.max(80, Math.round(currentWinW * 0.38F) - 24);
        ConfigEntryModel firstVisible = null;
        boolean selectedVisible = false;

        for (ConfigEntryModel entry : entries) {
            if (!entry.matchesFilter(query)) {
                continue;
            }
            if (firstVisible == null) {
                firstVisible = entry;
            }
            if (entry == selectedEntry) {
                selectedVisible = true;
            }
            boolean isSelected = entry == selectedEntry;
            String prefix = isSelected ? "> " : (entry.isDefaultValue() ? "" : "* ");
            int textColor = isSelected
                    ? AutomataUiTheme.COLOR_ACCENT
                    : (entry.isDefaultValue() ? AutomataUiTheme.COLOR_TEXT : AutomataUiTheme.COLOR_AMBER);
            int borderColor = isSelected ? AutomataUiTheme.COLOR_ACCENT : AutomataUiTheme.COLOR_BORDER;
            int bgColor = isSelected ? AutomataUiTheme.COLOR_CARD : AutomataUiTheme.COLOR_TRACK;

            masterList.add(new ConfigMarqueeWidgets.MarqueeButton(approxColPx, 18, prefix + entry.getName(), textColor, bgColor, borderColor, () -> {
                selectedEntry = entry;
                rebuildMasterList();
                rebuildDetailPanel();
            }), btn -> btn.withPercentWidth(1.0F));
        }
        if (!selectedVisible && firstVisible != null) {
            selectedEntry = firstVisible;
            rebuildMasterList();
            rebuildDetailPanel();
            return;
        }
        if (!selectedVisible) {
            selectedEntry = null;
            rebuildDetailPanel();
        }
        masterList.requestLayout();
        masterScroll.requestLayout();
    }

    private void rebuildDetailPanel() {
        if (detailPanel == null) {
            return;
        }
        detailPanel.clearChildren();
        if (selectedEntry == null) {
            detailPanel.add(GuiLabel.of(tr("gui.automata.config.none_selected", "No option selected."), AutomataUiTheme.COLOR_MUTED));
            detailPanel.requestLayout();
            return;
        }

        int currentWinW = window != null && window.getWidth() > 0 ? window.getWidth() : AutomataUiTheme.MAX_WINDOW_W;
        int approxDetailPx = Math.max(120, Math.round(currentWinW * 0.62F) - 34);
        ConfigEntryModel entry = selectedEntry;

        GuiPanel titleRow = detailPanel.add(GuiPanel.row(6)
                .withHugContent(false)
                .withPercentWidth(1.0F)
                .withAlignItems(FlexAlign.CENTER));
        titleRow.withSize(0, 20);
        titleRow.add(new ConfigMarqueeWidgets.MarqueeLabel(0, 14, entry.getName(), AutomataUiTheme.COLOR_TEXT),
                lbl -> lbl.withFlex(1.0F, 1.0F).withMinWidth(40));
        titleRow.add(GuiButton.of(tr("gui.automata.config.reset", "Reset"), () -> {
            entry.resetToDefault();
            rebuildMasterList();
            rebuildDetailPanel();
        }), btn -> btn.withSize(44, 16));

        GuiLabel statusLabel = detailPanel.add(GuiLabel.of(
                entry.getCategory() + "  •  " + (entry.isDefaultValue()
                        ? tr("gui.automata.config.default", "Default")
                        : tr("gui.automata.config.modified", "Modified")),
                entry.isDefaultValue() ? AutomataUiTheme.COLOR_MUTED : AutomataUiTheme.COLOR_AMBER),
                lbl -> lbl.withPercentWidth(1.0F));

        GuiPanel controlBox = detailPanel.add((entry.isList() ? GuiPanel.column(4) : GuiPanel.row(8))
                .withHugContent(false)
                .withPercentWidth(1.0F)
                .withAlignItems(entry.isList() ? FlexAlign.STRETCH : FlexAlign.CENTER)
                .withPadding(6)
                .withBackgroundColor(AutomataUiTheme.COLOR_SURFACE)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(4));
        controlBox.withSize(0, entry.isList() ? 104 : 30);

        if (entry.isList()) {
            ConfigControlBuilder.addListEditor(controlBox, entry, () -> {
                rebuildMasterList();
                rebuildDetailPanel();
            });
        } else {
            ConfigControlBuilder.addScalarControl(controlBox, entry, statusLabel, this::updateStatusLabel);
        }

        String comment = entry.getComment();
        if (!comment.isEmpty()) {
            GuiScrollPanel commentScroll = detailPanel.add(GuiScrollPanel.vertical(40, 0));
            commentScroll.withPercentWidth(-1.0F).withFlex(1.0F, 1.0F).withMinHeight(24);
            commentScroll.add(new GuiMarkdown(0, 0, approxDetailPx, comment),
                    md -> md.withPercentWidth(1.0F));
        }

        detailPanel.requestLayout();
    }

    private static String tr(String key, String fallback) {
        return net.minecraft.client.resources.I18n.hasKey(key)
                ? net.minecraft.client.resources.I18n.format(key)
                : fallback;
    }

    private void updateStatusLabel(GuiLabel statusLabel, ConfigEntryModel entry) {
        statusLabel.setText(entry.getCategory() + "  •  " + (entry.isDefaultValue()
                ? tr("gui.automata.config.default", "Default")
                : tr("gui.automata.config.modified", "Modified")));
        statusLabel.setColor(entry.isDefaultValue() ? AutomataUiTheme.COLOR_MUTED : AutomataUiTheme.COLOR_AMBER);
    }

    private void saveAndClose() {
        for (ConfigEntryModel entry : entries) {
            entry.applyToElement();
        }
        boolean isWorldRunning = Minecraft.getMinecraft().world != null;
        MinecraftForge.EVENT_BUS.post(new ConfigChangedEvent.OnConfigChangedEvent(
                AutomataMod.MOD_ID, null, isWorldRunning, false));
        closeScreen();
    }

    static float computeMarqueeOffset(int textWidth, int availableWidth, float elapsedSeconds) {
        return ConfigMarqueeWidgets.computeMarqueeOffset(textWidth, availableWidth, elapsedSeconds);
    }
}
