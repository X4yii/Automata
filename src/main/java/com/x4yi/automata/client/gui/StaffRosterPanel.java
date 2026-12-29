package com.x4yi.automata.client.gui;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;

import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiComponent;
import com.x4yi.x4ui.client.gui.component.GuiLabel;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.GuiProgressBar;
import com.x4yi.x4ui.client.gui.component.GuiTextInput;
import com.x4yi.x4ui.client.gui.component.GuiVirtualList;
import com.x4yi.x4ui.client.gui.component.layout.FlexAlign;

import net.minecraft.client.resources.I18n;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public final class StaffRosterPanel {

    private static final int ROW_HEIGHT = 40;
    private static final int ACTION_HEIGHT = 18;
    private static final int HP_BAR_HEIGHT = 6;
    private static final int MAX_NAME_CHARS = 13;

    private final StaffGuiState state;
    private final IntConsumer onSelectBot;
    private final IntConsumer onOpenBotGui;
    private final BiConsumer<String, Integer> onDirectCommand;

    private final GuiPanel root;
    private final GuiLabel countLabel;
    private final GuiVirtualList<StaffRosterEntry> rosterList;
    private final Map<GuiComponent, RowRefs> rowRefs = new IdentityHashMap<>();

    public StaffRosterPanel(
            StaffGuiState state,
            IntConsumer onSelectBot,
            IntConsumer onOpenBotGui,
            BiConsumer<String, Integer> onDirectCommand) {
        this.state = state;
        this.onSelectBot = onSelectBot;
        this.onOpenBotGui = onOpenBotGui;
        this.onDirectCommand = onDirectCommand;

        this.root = GuiPanel.column(4)
                .withHugContent(false)
                .withPercentWidth(0.36F)
                .withPadding(6)
                .withBackgroundColor(AutomataUiTheme.COLOR_SURFACE)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(4)
                .withAlignItems(FlexAlign.STRETCH);
        this.root.withMinWidth(132);

        GuiPanel headerRow = this.root.add(AutomataUiTheme.row(4).withAlignItems(FlexAlign.CENTER));
        headerRow.add(GuiLabel.of(I18n.format("gui.automata.staff.roster_title"), AutomataUiTheme.COLOR_TEXT));
        headerRow.add(GuiPanel.spacer());
        this.countLabel = headerRow.add(GuiLabel.of("0", AutomataUiTheme.COLOR_MUTED));

        this.root.add(GuiTextInput.of(state.rosterFilterState), input -> input
                .withPlaceholder(I18n.format("gui.automata.staff.roster_filter"))
                .withPercentWidth(1.0F)
                .withSize(0, ACTION_HEIGHT));

        this.rosterList = new GuiVirtualList<>(
                0, 0, 120, 120, ROW_HEIGHT,
                this::buildRow,
                this::bindRow);
        this.rosterList.withPercentWidth(1.0F).withFlex(1.0F, 1.0F).withMinHeight(64);
        this.root.add(this.rosterList);

        GuiPanel squadRow = this.root.add(AutomataUiTheme.row(3));
        squadRow.add(AutomataUiTheme.flexButton(
                I18n.format("gui.automata.staff.btn_call"),
                () -> this.onDirectCommand.accept("call_here", -1),
                GuiButton.Variant.SUCCESS, ACTION_HEIGHT));
        squadRow.add(AutomataUiTheme.flexButton(
                I18n.format("gui.automata.staff.btn_recall"),
                () -> this.onDirectCommand.accept("recall", state.selectedBotIdState.get() != null ? state.selectedBotIdState.get() : -1),
                GuiButton.Variant.DEFAULT, ACTION_HEIGHT));

        GuiPanel followRow = this.root.add(AutomataUiTheme.row(3));
        followRow.add(AutomataUiTheme.flexButton(
                I18n.format("gui.automata.staff.btn_follow_all"),
                () -> this.onDirectCommand.accept("follow_all", -1),
                GuiButton.Variant.SECONDARY, ACTION_HEIGHT));
        followRow.add(AutomataUiTheme.flexButton(
                I18n.format("gui.automata.staff.btn_stay_all"),
                () -> this.onDirectCommand.accept("stay_all", -1),
                GuiButton.Variant.SECONDARY, ACTION_HEIGHT));

        this.root.bindState(state.rosterState, v -> refreshList());
        this.root.bindState(state.rosterFilterState, v -> refreshList());
        this.root.bindState(state.selectedBotIdState, v -> refreshList());
        refreshList();
    }

    public GuiPanel getRoot() {
        return root;
    }

    private void refreshList() {
        List<StaffRosterEntry> source = state.rosterState.get();
        String filter = state.rosterFilterState.get();
        String needle = filter == null ? "" : filter.trim().toLowerCase(Locale.ROOT);
        List<StaffRosterEntry> filtered = new ArrayList<>();
        if (source != null) {
            for (StaffRosterEntry entry : source) {
                if (needle.isEmpty()
                        || entry.name().toLowerCase(Locale.ROOT).contains(needle)
                        || entry.squad().toLowerCase(Locale.ROOT).contains(needle)
                        || entry.shortJobLabel().toLowerCase(Locale.ROOT).contains(needle)) {
                    filtered.add(entry);
                }
            }
        }
        countLabel.setText(String.valueOf(filtered.size()));
        rosterList.setItems(filtered);
    }

    private GuiComponent buildRow(StaffRosterEntry entry) {
        GuiPanel outer = GuiPanel.row(0)
                .withHugContent(false)
                .withPercentWidth(1.0F)
                .withPadding(new com.x4yi.x4ui.client.gui.utils.Insets(1, 0, 1, 6));
        outer.withSize(0, ROW_HEIGHT);

        GuiPanel card = outer.add(GuiPanel.column(3)
                .withHugContent(false)
                .withPercentWidth(-1.0F)
                .withPadding(new com.x4yi.x4ui.client.gui.utils.Insets(4, 5, 4, 5))
                .withBackgroundColor(AutomataUiTheme.COLOR_CARD)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(3));
        card.withFlex(1.0F, 1.0F).withSize(0, ROW_HEIGHT - 4);

        GuiPanel top = card.add(AutomataUiTheme.row(3).withAlignItems(FlexAlign.CENTER));
        top.withSize(0, 15);
        GuiButton nameBtn = top.add(
                GuiButton.of("", () -> {}).withVariant(GuiButton.Variant.GHOST),
                b -> b.withSize(0, 14).withPercentWidth(-1.0F).withFlex(1.0F, 1.0F));
        GuiButton guiBtn = top.add(
                GuiButton.of("GUI", () -> {}).withVariant(GuiButton.Variant.SECONDARY),
                b -> b.withSize(28, 14));

        GuiPanel bottom = card.add(AutomataUiTheme.row(5).withAlignItems(FlexAlign.CENTER));
        bottom.withSize(0, 12);
        GuiProgressBar hpBar = bottom.add(
                AutomataUiTheme.makeStatBar(48, HP_BAR_HEIGHT, "", AutomataUiTheme.COLOR_GREEN),
                bar -> bar.withSize(48, HP_BAR_HEIGHT));
        GuiLabel metaLabel = bottom.add(GuiLabel.of("", AutomataUiTheme.COLOR_MUTED));

        rowRefs.put(outer, new RowRefs(card, nameBtn, guiBtn, hpBar, metaLabel));
        return outer;
    }

    private void bindRow(GuiComponent comp, StaffRosterEntry entry) {
        RowRefs refs = rowRefs.get(comp);
        if (refs == null) {
            return;
        }
        Integer selectedId = state.selectedBotIdState.get();
        boolean selected = selectedId != null && selectedId == entry.entityId();
        refs.card.withBorder(1, selected ? AutomataUiTheme.COLOR_ACCENT : AutomataUiTheme.COLOR_BORDER);
        refs.card.withBackgroundColor(selected ? 0xFF2D3646 : AutomataUiTheme.COLOR_CARD);

        refs.nameBtn.setText(truncate(entry.name(), MAX_NAME_CHARS));
        refs.nameBtn.setOnClick(() -> onSelectBot.accept(entry.entityId()));
        refs.guiBtn.setOnClick(() -> onOpenBotGui.accept(entry.entityId()));

        float frac = entry.healthFraction();
        int barColor = entry.downed()
                ? AutomataUiTheme.COLOR_RED
                : (frac > 0.5F ? AutomataUiTheme.COLOR_GREEN : AutomataUiTheme.COLOR_AMBER);
        refs.hpBar.withColors(AutomataUiTheme.COLOR_TRACK, barColor);
        refs.hpBar.setProgress(entry.downed() ? 0.0F : frac);

        String jobTag = entry.downed() ? I18n.format("gui.automata.staff.downed") : entry.shortJobLabel();
        refs.metaLabel.setText(jobTag + " " + entry.distanceBlocks() + "m");
        refs.metaLabel.setColor(entry.downed() ? AutomataUiTheme.COLOR_RED : AutomataUiTheme.COLOR_MUTED);
    }

    private static String truncate(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) {
            return text == null ? "" : text;
        }
        return text.substring(0, Math.max(1, maxLen - 2)) + "..";
    }

    private record RowRefs(GuiPanel card, GuiButton nameBtn, GuiButton guiBtn, GuiProgressBar hpBar, GuiLabel metaLabel) {}
}
