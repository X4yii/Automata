package com.x4yi.automata.client.gui;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiLabel;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.GuiTextInput;
import com.x4yi.x4ui.client.gui.component.GuiToggle;
import com.x4yi.x4ui.client.gui.component.layout.FlexAlign;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.ai.jobs.TunnelPlan;
import com.x4yi.automata.item.StaffInstruction;

@SideOnly(Side.CLIENT)
public final class StaffOrdersPanel {

    private static final int BTN_H = 18;
    private static final int SLOT_CELL = 20;
    private static final int INV_COLS = 9;
    private static final int COLOR_SELECTED_BG = 0x55E6C24A;
    private static final int COLOR_SELECTED_BORDER = 0xFFE6C24A;
    private static final int[] AMOUNT_OPTIONS = { StaffInstruction.AMOUNT_ALL, 1, 16, 64 };

    private final StaffGuiState state;
    private final IntConsumer onSelectInstruction;
    private final IntConsumer onDeleteInstruction;
    private final Runnable onSaveInstruction;
    private final Runnable onConfirmSlotSelection;
    private final Consumer<String> onRunNow;
    private final Runnable onLayoutChanged;

    private final GuiPanel root;
    private final GuiPanel savedListPanel;
    private final GuiLabel savedHeader;
    private final Map<StaffInstruction.Type, GuiButton> typeButtons = new EnumMap<>(StaffInstruction.Type.class);
    private final Map<Integer, GuiButton> amountButtons = new LinkedHashMap<>();
    private final Map<Integer, GuiButton> tunnelLenButtons = new LinkedHashMap<>();
    private final Map<Integer, GuiPanel> slotFrames = new LinkedHashMap<>();

    private final GuiPanel deliverPanel;
    private final GuiButton selectItemsBtn;
    private final GuiPanel pickerPanel;
    private final GuiLabel selectionCountLabel;
    private final GuiPanel dropLootPanel;
    private final GuiPanel callNearbyPanel;
    private final GuiPanel mineVeinPanel;
    private final GuiPanel stripMinePanel;
    private final GuiButton saveArmBtn;
    private final GuiLabel feedbackLabel;

    public StaffOrdersPanel(
            StaffGuiState state,
            IntConsumer onSelectInstruction,
            IntConsumer onDeleteInstruction,
            Runnable onSaveInstruction,
            Runnable onConfirmSlotSelection,
            Consumer<String> onRunNow,
            Runnable onLayoutChanged) {
        this.state = state;
        this.onSelectInstruction = onSelectInstruction;
        this.onDeleteInstruction = onDeleteInstruction;
        this.onSaveInstruction = onSaveInstruction;
        this.onConfirmSlotSelection = onConfirmSlotSelection;
        this.onRunNow = onRunNow;
        this.onLayoutChanged = onLayoutChanged;

        this.root = AutomataUiTheme.makeCard(I18n.format("gui.automata.staff.orders_section"), 4);

        GuiPanel typeRow = this.root.add(AutomataUiTheme.row(3));
        for (StaffInstruction.Type type : StaffInstruction.Type.values()) {
            GuiButton btn = typeRow.add(
                    GuiButton.of("", () -> {
                        state.cancelItemSelectionMode();
                        state.feedbackState.set("");
                        state.selectedTypeState.set(type);
                    })
                            .withItemIcon(type.createIconStack())
                            .withIconPlacement(GuiButton.IconPlacement.CENTER)
                            .withTooltip(I18n.format(type.getLangKey()))
                            .withVariant(GuiButton.Variant.DEFAULT),
                    b -> b.withSize(0, 20).withPercentWidth(-1.0F).withFlex(1.0F, 1.0F));
            typeButtons.put(type, btn);
        }

        this.deliverPanel = this.root.add(GuiPanel.column(4).withHugContent(true).withPercentWidth(1.0F));
        GuiPanel selectRow = this.deliverPanel.add(AutomataUiTheme.row(4).withAlignItems(FlexAlign.CENTER));
        this.selectItemsBtn = selectRow.add(
                GuiButton.of("", this::handleSelectOrConfirm)
                        .withVariant(GuiButton.Variant.PRIMARY),
                b -> b.withSize(0, BTN_H).withPercentWidth(-1.0F).withFlex(1.0F, 1.0F));
        this.selectionCountLabel = selectRow.add(GuiLabel.of("0", AutomataUiTheme.COLOR_AMBER));

        this.pickerPanel = this.deliverPanel.add(GuiPanel.column(2)
                .withHugContent(true)
                .withPercentWidth(1.0F)
                .withPadding(3)
                .withBackgroundColor(AutomataUiTheme.COLOR_TRACK)
                .withBorder(1, COLOR_SELECTED_BORDER)
                .withCornerRadius(3)
                .withAlignItems(FlexAlign.CENTER));
        this.pickerPanel.add(GuiLabel.of(I18n.format("gui.automata.staff.pick_items_hint"), AutomataUiTheme.COLOR_AMBER));
        buildInventoryPicker(this.pickerPanel);

        GuiPanel amountRow = this.deliverPanel.add(AutomataUiTheme.row(3));
        for (int amt : AMOUNT_OPTIONS) {
            String label = amt == StaffInstruction.AMOUNT_ALL ? I18n.format("gui.automata.staff.amount_all") : String.valueOf(amt);
            GuiButton amtBtn = amountRow.add(
                    GuiButton.of(label, () -> state.selectedAmountState.set(amt)).withVariant(GuiButton.Variant.DEFAULT),
                    b -> b.withSize(0, 16).withPercentWidth(-1.0F).withFlex(1.0F, 1.0F));
            amountButtons.put(amt, amtBtn);
        }

        GuiPanel matchRow = this.deliverPanel.add(AutomataUiTheme.row(4).withAlignItems(FlexAlign.CENTER));
        GuiLabel matchLabel = matchRow.add(GuiLabel.of(resolveMatchLabel(Boolean.TRUE.equals(state.matchMetaState.get())), AutomataUiTheme.COLOR_TEXT));
        matchRow.add(GuiPanel.spacer());
        GuiToggle matchToggle = matchRow.add(GuiToggle.of("", state.matchMetaState), t -> t.withSize(34, 16));
        matchToggle.bindState(state.matchMetaState, val -> matchLabel.setText(resolveMatchLabel(Boolean.TRUE.equals(val))));

        this.dropLootPanel = this.root.add(GuiPanel.column(4).withHugContent(true).withPercentWidth(1.0F));
        GuiPanel dropRow = this.dropLootPanel.add(AutomataUiTheme.row(4).withAlignItems(FlexAlign.CENTER));
        GuiLabel dropLabel = dropRow.add(GuiLabel.of(resolveDropLabel(Boolean.TRUE.equals(state.dropAllState.get())), AutomataUiTheme.COLOR_TEXT));
        dropRow.add(GuiPanel.spacer());
        GuiToggle dropToggle = dropRow.add(GuiToggle.of("", state.dropAllState), t -> t.withSize(34, 16));
        dropToggle.bindState(state.dropAllState, val -> dropLabel.setText(resolveDropLabel(Boolean.TRUE.equals(val))));
        this.dropLootPanel.add(AutomataUiTheme.flexButton(
                I18n.format("gui.automata.staff.btn_run_now"),
                () -> this.onRunNow.accept("drop_loot"),
                GuiButton.Variant.SUCCESS, BTN_H));

        this.callNearbyPanel = this.root.add(GuiPanel.column(4).withHugContent(true).withPercentWidth(1.0F));
        this.callNearbyPanel.add(GuiTextInput.of(state.squadFilterState), input -> input
                .withPlaceholder(I18n.format("gui.automata.staff.squad_filter_placeholder"))
                .withPercentWidth(1.0F)
                .withSize(0, BTN_H));
        GuiPanel callRow = this.callNearbyPanel.add(AutomataUiTheme.row(3));
        callRow.add(AutomataUiTheme.flexButton(
                I18n.format("gui.automata.staff.call_now"),
                () -> this.onRunNow.accept("call_now"),
                GuiButton.Variant.SUCCESS, BTN_H));
        callRow.add(AutomataUiTheme.flexButton(
                I18n.format("gui.automata.staff.release_now"),
                () -> this.onRunNow.accept("release_now"),
                GuiButton.Variant.DEFAULT, BTN_H));

        this.mineVeinPanel = this.root.add(GuiPanel.column(3).withHugContent(true).withPercentWidth(1.0F));
        this.mineVeinPanel.add(GuiLabel.of(I18n.format("gui.automata.staff.mine_vein_hint"), AutomataUiTheme.COLOR_MUTED));

        this.stripMinePanel = this.root.add(GuiPanel.column(3).withHugContent(true).withPercentWidth(1.0F));
        this.stripMinePanel.add(GuiLabel.of(I18n.format("gui.automata.staff.strip_mine_hint"), AutomataUiTheme.COLOR_MUTED));
        GuiPanel lenRow = this.stripMinePanel.add(AutomataUiTheme.row(3));
        for (int len : TunnelPlan.buildLengthOptions()) {
            GuiButton lenBtn = lenRow.add(
                    GuiButton.of(len + "m", () -> state.selectedAmountState.set(len)).withVariant(GuiButton.Variant.DEFAULT),
                    b -> b.withSize(0, 16).withPercentWidth(-1.0F).withFlex(1.0F, 1.0F));
            tunnelLenButtons.put(len, lenBtn);
        }

        this.saveArmBtn = this.root.add(
                GuiButton.of(I18n.format("gui.automata.staff.save_activate"), onSaveInstruction)
                        .withVariant(GuiButton.Variant.PRIMARY),
                b -> b.withPercentWidth(1.0F).withSize(0, BTN_H));

        this.feedbackLabel = this.root.add(GuiLabel.of("", AutomataUiTheme.COLOR_AMBER));
        this.feedbackLabel.setVisible(false);

        this.savedHeader = this.root.add(GuiLabel.of("", AutomataUiTheme.COLOR_TEXT));
        this.savedListPanel = this.root.add(GuiPanel.column(3)
                .withHugContent(true)
                .withPercentWidth(1.0F)
                .withAlignItems(FlexAlign.STRETCH));

        this.root.bindState(state.selectedTypeState, this::applyType);
        this.root.bindState(state.selectedAmountState, this::applyAmount);
        this.root.bindState(state.itemSelectionModeState, v -> refreshPicker());
        this.root.bindState(state.selectedSlotsState, v -> refreshPicker());
        this.root.bindState(state.feedbackState, this::applyFeedback);
        this.root.bindState(state.instructionsState, v -> rebuildSavedList());
        this.root.bindState(state.activeInstructionIdState, v -> rebuildSavedList());

        applyType(state.selectedTypeState.get());
        applyAmount(state.selectedAmountState.get());
        refreshPicker();
        rebuildSavedList();
    }

    public GuiPanel getRoot() {
        return root;
    }

    private void handleSelectOrConfirm() {
        if (Boolean.TRUE.equals(state.itemSelectionModeState.get())) {
            onConfirmSlotSelection.run();
        } else {
            state.enterItemSelectionMode();
        }
    }

    private void buildInventoryPicker(GuiPanel parent) {
        Minecraft mc = Minecraft.getMinecraft();
        for (int row = 0; row < 4; row++) {
            if (row == 3) {
                parent.add(new GuiPanel(0, 0, 1, 2).withHugContent(false).withPercentWidth(-1.0F));
            }
            GuiPanel rowPanel = GuiPanel.row(1)
                    .withHugContent(true)
                    .withPercentWidth(-1.0F)
                    .withAlignItems(FlexAlign.CENTER);
            rowPanel.withSize(0, SLOT_CELL);
            int startSlot = row < 3 ? 9 + row * INV_COLS : 0;
            for (int col = 0; col < INV_COLS; col++) {
                final int invIndex = startSlot + col;
                ItemStack stack = mc.player != null ? mc.player.inventory.getStackInSlot(invIndex) : ItemStack.EMPTY;
                ItemStack icon = ItemStack.EMPTY;
                if (!stack.isEmpty()) {
                    icon = stack.copy();
                    icon.setCount(1);
                }
                GuiPanel frame = GuiPanel.row(0)
                        .withHugContent(false)
                        .withPercentWidth(-1.0F)
                        .withPadding(1)
                        .withBackgroundColor(AutomataUiTheme.COLOR_SURFACE)
                        .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                        .withCornerRadius(2)
                        .withAlignItems(FlexAlign.CENTER);
                frame.withFlex(0.0F, 0.0F).withSize(SLOT_CELL, SLOT_CELL);
                GuiButton slotBtn = frame.add(
                        GuiButton.of("", () -> state.togglePlayerSlot(invIndex))
                                .withItemIcon(icon)
                                .withIconPlacement(GuiButton.IconPlacement.CENTER)
                                .withTooltip(stack.isEmpty() ? "" : stack.getDisplayName())
                                .withVariant(GuiButton.Variant.GHOST),
                        b -> b.withPercentWidth(-1.0F).withSize(SLOT_CELL - 2, SLOT_CELL - 2));
                slotBtn.setEnabled(!stack.isEmpty());
                slotFrames.put(invIndex, frame);
                rowPanel.add(frame);
            }
            parent.add(rowPanel);
        }
    }

    private void refreshPicker() {
        boolean picking = Boolean.TRUE.equals(state.itemSelectionModeState.get());
        Set<Integer> selected = state.selectedSlotsState.get();
        int count = selected == null ? 0 : selected.size();
        pickerPanel.setVisible(picking);
        selectItemsBtn.setText(I18n.format(picking ? "gui.automata.staff.confirm_items" : "gui.automata.staff.select_items"));
        selectItemsBtn.withVariant(picking ? GuiButton.Variant.SUCCESS : GuiButton.Variant.PRIMARY);
        selectionCountLabel.setText(count + " " + I18n.format("gui.automata.staff.selected_short"));
        saveArmBtn.setVisible(state.selectedTypeState.get() != StaffInstruction.Type.DELIVER_ITEM);
        for (Map.Entry<Integer, GuiPanel> entry : slotFrames.entrySet()) {
            boolean isSel = selected != null && selected.contains(entry.getKey());
            entry.getValue().withBackgroundColor(isSel ? COLOR_SELECTED_BG : AutomataUiTheme.COLOR_SURFACE);
            entry.getValue().withBorder(1, isSel ? COLOR_SELECTED_BORDER : AutomataUiTheme.COLOR_BORDER);
        }
        root.requestLayout();
        onLayoutChanged.run();
    }

    private void applyType(StaffInstruction.Type type) {
        StaffInstruction.Type active = type == null ? StaffInstruction.Type.DELIVER_ITEM : type;
        for (Map.Entry<StaffInstruction.Type, GuiButton> entry : typeButtons.entrySet()) {
            entry.getValue().setSelected(entry.getKey() == active);
        }
        boolean isDeliver = active == StaffInstruction.Type.DELIVER_ITEM;
        deliverPanel.setVisible(isDeliver);
        dropLootPanel.setVisible(active == StaffInstruction.Type.DROP_LOOT);
        callNearbyPanel.setVisible(active == StaffInstruction.Type.CALL_NEARBY);
        mineVeinPanel.setVisible(active == StaffInstruction.Type.MINE_VEIN);
        boolean isStrip = active == StaffInstruction.Type.STRIP_MINE;
        stripMinePanel.setVisible(isStrip);
        saveArmBtn.setVisible(!isDeliver);
        if (isDeliver && !amountButtons.containsKey(state.selectedAmountState.get())) {
            state.selectedAmountState.set(StaffInstruction.AMOUNT_ALL);
        } else if (isStrip && !tunnelLenButtons.containsKey(state.selectedAmountState.get())) {
            state.selectedAmountState.set(TunnelPlan.DEFAULT_LENGTH);
        }
        root.requestLayout();
        onLayoutChanged.run();
    }

    private void applyAmount(Integer amount) {
        int val = amount == null ? StaffInstruction.AMOUNT_ALL : amount;
        for (Map.Entry<Integer, GuiButton> entry : amountButtons.entrySet()) entry.getValue().setSelected(entry.getKey() == val);
        for (Map.Entry<Integer, GuiButton> entry : tunnelLenButtons.entrySet()) entry.getValue().setSelected(entry.getKey() == val);
    }

    private void applyFeedback(String message) {
        boolean hasMsg = message != null && !message.isEmpty();
        feedbackLabel.setText(hasMsg ? message : "");
        feedbackLabel.setVisible(hasMsg);
        root.requestLayout();
        onLayoutChanged.run();
    }

    private void rebuildSavedList() {
        savedListPanel.clearChildren();
        List<StaffInstruction> list = state.instructionsState.get();
        int count = list == null ? 0 : list.size();
        savedHeader.setText(I18n.format("gui.automata.staff.temp_instructions")
                + " (" + count + "/" + StaffInstruction.MAX_INSTRUCTIONS + ")");
        StaffInstruction active = state.getActiveInstruction();
        if (list == null || list.isEmpty()) {
            savedListPanel.add(GuiLabel.of(I18n.format("gui.automata.staff.no_instructions"), AutomataUiTheme.COLOR_MUTED));
        } else {
            for (StaffInstruction instr : list) {
                boolean current = active != null && active.getId() == instr.getId();
                GuiPanel row = savedListPanel.add(AutomataUiTheme.row(3));
                row.add(
                        GuiButton.of(StaffGuiState.formatInstructionSummary(instr), () -> onSelectInstruction.accept(instr.getId()))
                                .withItemIcon(instr.getDisplayIcon())
                                .withIconPlacement(GuiButton.IconPlacement.LEFT)
                                .withIconGap(4)
                                .withVariant(GuiButton.Variant.DEFAULT),
                        btn -> {
                            btn.withSize(0, BTN_H).withPercentWidth(-1.0F).withFlex(1.0F, 1.0F);
                            btn.setSelected(current);
                        });
                row.add(GuiButton.of("x", () -> onDeleteInstruction.accept(instr.getId()))
                        .withVariant(GuiButton.Variant.DANGER), b -> b.withSize(BTN_H, BTN_H));
            }
        }
        savedListPanel.requestLayout();
        root.requestLayout();
        onLayoutChanged.run();
    }

    private static String resolveMatchLabel(boolean exact) {
        return I18n.format(exact ? "gui.automata.staff.match_exact" : "gui.automata.staff.match_item");
    }

    private static String resolveDropLabel(boolean dropAll) {
        return I18n.format(dropAll ? "gui.automata.staff.drop_all_mode" : "gui.automata.staff.drop_surplus_mode");
    }
}
