package com.x4yi.automata.client.gui;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;

import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiLabel;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.layout.FlexAlign;

import net.minecraft.client.resources.I18n;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.item.AutomaStaffMode;
import com.x4yi.automata.item.StaffInstruction;
import com.x4yi.automata.item.StaffModeIcons;

@SideOnly(Side.CLIENT)
public final class StaffToolsCard {

    private static final int TOOL_BTN_H = 20;

    private final StaffGuiState state;
    private final GuiPanel root;
    private final GuiLabel hintLabel;
    private final GuiLabel zoneLabel;
    private final GuiLabel chestLabel;
    private final Map<AutomaStaffMode, GuiButton> toolButtons = new EnumMap<>(AutomaStaffMode.class);

    public StaffToolsCard(
            StaffGuiState state,
            Consumer<AutomaStaffMode> onSelectMode,
            Consumer<String> onQuickAction) {
        this.state = state;
        this.root = AutomataUiTheme.makeCard(I18n.format("gui.automata.staff.tools_section"), 4);

        GuiPanel stripRow = this.root.add(AutomataUiTheme.row(3));
        for (AutomaStaffMode mode : AutomaStaffMode.values()) {
            String label = I18n.hasKey(mode.getTranslationKey())
                    ? I18n.format(mode.getTranslationKey())
                    : mode.getDisplayName();
            GuiButton btn = stripRow.add(
                    GuiButton.of("", () -> onSelectMode.accept(mode))
                            .withItemIcon(StaffModeIcons.resolve(mode))
                            .withIconPlacement(GuiButton.IconPlacement.CENTER)
                            .withTooltip(label + " - " + mode.getHint())
                            .withVariant(GuiButton.Variant.DEFAULT),
                    b -> b.withSize(0, TOOL_BTN_H).withPercentWidth(-1.0F).withFlex(1.0F, 1.0F));
            toolButtons.put(mode, btn);
        }

        this.hintLabel = this.root.add(
                GuiLabel.of("", AutomataUiTheme.COLOR_ACCENT),
                lbl -> lbl.withPercentWidth(1.0F));

        GuiPanel infoRow = this.root.add(AutomataUiTheme.row(4).withAlignItems(FlexAlign.CENTER));
        GuiPanel infoCol = infoRow.add(GuiPanel.column(1).withHugContent(true).withPercentWidth(-1.0F));
        infoCol.withFlex(1.0F, 1.0F);
        this.zoneLabel = infoCol.add(GuiLabel.of("", AutomataUiTheme.COLOR_MUTED));
        this.chestLabel = infoCol.add(GuiLabel.of("", AutomataUiTheme.COLOR_MUTED));

        infoRow.add(
                GuiButton.of(I18n.format("gui.automata.staff.clear_zone"), () -> onQuickAction.accept("clear_zone"))
                        .withVariant(GuiButton.Variant.DEFAULT),
                btn -> btn.withSize(64, 16));

        this.root.bindState(state.activeModeState, v -> refresh());
        this.root.bindState(state.activeInstructionIdState, v -> refresh());
        this.root.bindState(state.instructionsState, v -> refresh());
        this.root.bindState(state.zoneSummaryState, v -> refresh());
        this.root.bindState(state.chestSummaryState, v -> refresh());
        refresh();
    }

    public GuiPanel getRoot() {
        return root;
    }

    private void refresh() {
        AutomaStaffMode currentMode = state.activeModeState.get();
        StaffInstruction activeInstr = state.getActiveInstruction();
        for (Map.Entry<AutomaStaffMode, GuiButton> entry : toolButtons.entrySet()) {
            entry.getValue().setSelected(activeInstr == null && entry.getKey() == currentMode);
        }
        if (activeInstr != null) {
            hintLabel.setText(I18n.format("gui.automata.staff.hint_active_order", StaffGuiState.formatInstructionSummary(activeInstr)));
            hintLabel.setColor(AutomataUiTheme.COLOR_GREEN);
        } else {
            AutomaStaffMode mode = currentMode != null ? currentMode : AutomaStaffMode.SELECT_ZONE;
            String modeLabel = I18n.hasKey(mode.getTranslationKey()) ? I18n.format(mode.getTranslationKey()) : mode.getDisplayName();
            hintLabel.setText(modeLabel + ": " + mode.getHint());
            hintLabel.setColor(AutomataUiTheme.COLOR_ACCENT);
        }
        String z = state.zoneSummaryState.get() != null ? state.zoneSummaryState.get() : "";
        String c = state.chestSummaryState.get() != null ? state.chestSummaryState.get() : "";
        zoneLabel.setText(I18n.format("gui.automata.staff.zone_prefix", z));
        chestLabel.setText(I18n.format("gui.automata.staff.chest_prefix", c));
    }
}
