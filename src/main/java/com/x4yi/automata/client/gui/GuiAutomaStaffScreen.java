package com.x4yi.automata.client.gui;

import java.io.IOException;

import com.x4yi.x4ui.client.gui.base.GuiBaseContainer;
import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiLabel;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.GuiScrollPanel;
import com.x4yi.x4ui.client.gui.component.layout.FlexAlign;
import com.x4yi.x4ui.client.gui.component.layout.FlexDirection;
import com.x4yi.x4ui.client.gui.utils.Insets;
import com.x4yi.x4ui.common.network.RpcResult;

import net.minecraft.client.resources.I18n;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.gui.ContainerAutomaStaff;
import com.x4yi.automata.item.AutomaStaffMode;
import com.x4yi.automata.item.StaffInstruction;

@SideOnly(Side.CLIENT)
public class GuiAutomaStaffScreen extends GuiBaseContainer {

    private static final int KEY_ESCAPE = 1;
    private static final int MAX_BADGE_CHARS = 28;

    private final StaffGuiState state;
    private GuiPanel window;
    private GuiScrollPanel rightScroll;
    private GuiLabel activeBadge;
    private GuiLabel boundChip;

    public GuiAutomaStaffScreen(ContainerAutomaStaff container) {
        super(container);
        this.state = new StaffGuiState(container.getStaffStack());
        this.xSize = AutomataUiTheme.MAX_WINDOW_W;
        this.ySize = AutomataUiTheme.MAX_WINDOW_H;
        setAnimateOpen(false);
    }

    @Override
    protected void initComponents() {
        this.window = createCenteredWindow(AutomataUiTheme.MAX_WINDOW_W, AutomataUiTheme.MAX_WINDOW_H)
                .withFlexDirection(FlexDirection.VERTICAL)
                .withAlignItems(FlexAlign.STRETCH)
                .withGap(6)
                .withPadding(8)
                .withBackgroundColor(AutomataUiTheme.COLOR_BG)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(6);

        this.window.add(buildHeaderBar());

        GuiPanel bodyRow = this.window.add(GuiPanel.row(8)
                .withHugContent(false)
                .withPercentWidth(-1.0F)
                .withAlignItems(FlexAlign.STRETCH));
        bodyRow.withFlex(1.0F, 1.0F).withMinHeight(120);

        StaffRosterPanel rosterPanel = new StaffRosterPanel(
                state,
                this::bindAndSelectBot,
                this::openBotGui,
                this::sendDirectCommand);
        bodyRow.add(rosterPanel.getRoot());

        this.rightScroll = AutomataUiTheme.createTabScroll();
        this.rightScroll.withFlex(1.0F, 1.0F);
        this.rightScroll.withContentPadding(6);
        this.rightScroll.withBackgroundColor(AutomataUiTheme.COLOR_SURFACE)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(4);

        StaffToolsCard toolsCard = new StaffToolsCard(state, this::selectClassicMode, this::sendQuickAction);
        StaffOrdersPanel ordersPanel = new StaffOrdersPanel(
                state,
                this::selectInstruction,
                this::deleteInstruction,
                this::saveAndActivateInstruction,
                this::confirmSlotSelection,
                this::handleRunNow,
                this::requestWindowLayout);

        this.rightScroll.add(toolsCard.getRoot());
        this.rightScroll.add(ordersPanel.getRoot());
        bodyRow.add(this.rightScroll);

        this.window.bindState(state.activeModeState, v -> updateHeaderBadges());
        this.window.bindState(state.activeInstructionIdState, v -> updateHeaderBadges());
        this.window.bindState(state.instructionsState, v -> updateHeaderBadges());
        this.window.bindState(state.selectedBotIdState, v -> updateHeaderBadges());
        this.window.bindState(state.rosterState, v -> updateHeaderBadges());

        updateHeaderBadges();
        request("automata:staff_get_state", null, this::applyIfOk);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == KEY_ESCAPE && Boolean.TRUE.equals(state.itemSelectionModeState.get())) {
            state.cancelItemSelectionMode();
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    private GuiPanel buildHeaderBar() {
        GuiPanel header = GuiPanel.row(6)
                .withHugContent(false)
                .withPercentWidth(1.0F)
                .withPadding(new Insets(0, 6, 0, 6))
                .withBackgroundColor(AutomataUiTheme.COLOR_SURFACE)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(4)
                .withAlignItems(FlexAlign.CENTER);
        header.withSize(0, 24);

        header.add(GuiLabel.of(I18n.format("gui.automata.staff.title"), AutomataUiTheme.COLOR_TEXT));
        this.activeBadge = header.add(GuiLabel.of("", AutomataUiTheme.COLOR_ACCENT));
        header.add(GuiPanel.spacer());
        this.boundChip = header.add(GuiLabel.of("", AutomataUiTheme.COLOR_MUTED));
        header.add(GuiButton.of(I18n.format("gui.automata.staff.unbind_bot"), () -> sendQuickAction("unbind_bot"))
                .withVariant(GuiButton.Variant.DEFAULT), btn -> btn.withSize(66, 16));
        header.add(GuiButton.of("X", () -> {
            if (mc != null && mc.player != null) {
                mc.player.closeScreen();
            }
        }).withVariant(GuiButton.Variant.GHOST), btn -> btn.withSize(18, 18));
        return header;
    }

    private void updateHeaderBadges() {
        if (activeBadge != null) {
            StaffInstruction active = state.getActiveInstruction();
            if (active != null) {
                activeBadge.setText("[" + truncate(StaffGuiState.formatInstructionSummary(active), MAX_BADGE_CHARS) + "]");
                activeBadge.setColor(AutomataUiTheme.COLOR_GREEN);
            } else {
                AutomaStaffMode mode = state.activeModeState.get();
                String label = mode != null ? mode.getDisplayName() : AutomaStaffMode.SELECT_ZONE.getDisplayName();
                activeBadge.setText("[" + truncate(label, MAX_BADGE_CHARS) + "]");
                activeBadge.setColor(AutomataUiTheme.COLOR_ACCENT);
            }
        }
        if (boundChip != null) {
            StaffRosterEntry selected = state.getSelectedRosterEntry();
            boundChip.setText(selected != null
                    ? truncate(selected.name(), 14)
                    : I18n.format("gui.automata.common.none"));
            boundChip.setColor(selected != null ? AutomataUiTheme.COLOR_GREEN : AutomataUiTheme.COLOR_MUTED);
        }
    }

    private void bindAndSelectBot(int entityId) {
        state.selectedBotIdState.set(entityId);
        sendDirectCommand("bind_bot", entityId);
    }

    private void openBotGui(int entityId) {
        NBTTagCompound data = new NBTTagCompound();
        data.setString("op", "open_bot_gui");
        data.setInteger("entityId", entityId);
        request("automata:staff_direct_command", data, r -> {});
    }

    private void sendDirectCommand(String op, int entityId) {
        NBTTagCompound data = new NBTTagCompound();
        data.setString("op", op);
        data.setInteger("entityId", entityId);
        data.setBoolean("dropAll", Boolean.TRUE.equals(state.dropAllState.get()));
        data.setString("squad", state.squadFilterState.get() != null ? state.squadFilterState.get() : "");
        request("automata:staff_direct_command", data, this::applyIfOk);
    }

    private void selectClassicMode(AutomaStaffMode mode) {
        NBTTagCompound data = new NBTTagCompound();
        data.setString("staffMode", mode.name());
        request("automata:staff_set_mode", data, this::applyIfOk);
    }

    private void confirmSlotSelection() {
        int[] slots = state.getSelectedSlotArray();
        if (slots.length == 0) {
            state.feedbackState.set(I18n.format("message.automata.staff_deliver_no_item"));
            return;
        }
        state.feedbackState.set("");
        NBTTagCompound data = new NBTTagCompound();
        data.setIntArray("slots", slots);
        data.setInteger("amount", state.selectedAmountState.get() != null ? state.selectedAmountState.get() : StaffInstruction.AMOUNT_ALL);
        data.setBoolean("matchMeta", Boolean.TRUE.equals(state.matchMetaState.get()));
        data.setString("squad", state.squadFilterState.get() != null ? state.squadFilterState.get() : "");
        request("automata:staff_save_instructions_from_slots", data, result -> {
            if (result.isOk()) {
                state.clearSelectedSlots();
                state.itemSelectionModeState.set(false);
                state.applyServerState(result.getData());
            } else {
                state.feedbackState.set(I18n.format("message.automata.staff_deliver_no_item"));
            }
        });
    }

    private void saveAndActivateInstruction() {
        StaffInstruction.Type type = state.selectedTypeState.get();
        if (type == null || type == StaffInstruction.Type.DELIVER_ITEM) {
            confirmSlotSelection();
            return;
        }
        state.feedbackState.set("");
        NBTTagCompound data = new NBTTagCompound();
        data.setString("type", type.getId());
        data.setInteger("amount", state.selectedAmountState.get() != null ? state.selectedAmountState.get() : 0);
        data.setBoolean("matchMeta", Boolean.TRUE.equals(state.matchMetaState.get()));
        data.setBoolean("dropAll", Boolean.TRUE.equals(state.dropAllState.get()));
        data.setString("squad", state.squadFilterState.get() != null ? state.squadFilterState.get() : "");
        request("automata:staff_save_instruction", data, this::applyIfOk);
    }

    private void handleRunNow(String action) {
        if ("call_now".equals(action) || "release_now".equals(action)) {
            NBTTagCompound data = new NBTTagCompound();
            data.setBoolean("releaseOnly", "release_now".equals(action));
            data.setString("squad", state.squadFilterState.get() != null ? state.squadFilterState.get() : "");
            sendActionToServer("automata:staff_call_nearby", data);
            if (mc != null && mc.player != null) {
                mc.player.closeScreen();
            }
            return;
        }
        Integer selectedId = state.selectedBotIdState.get();
        sendDirectCommand(action, selectedId != null ? selectedId : -1);
    }

    private void selectInstruction(int id) {
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("id", id);
        request("automata:staff_select_instruction", data, this::applyIfOk);
    }

    private void deleteInstruction(int id) {
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("id", id);
        request("automata:staff_delete_instruction", data, this::applyIfOk);
    }

    private void sendQuickAction(String op) {
        NBTTagCompound data = new NBTTagCompound();
        data.setString("op", op);
        request("automata:staff_quick_action", data, this::applyIfOk);
    }

    private void applyIfOk(RpcResult result) {
        if (result.isOk()) {
            state.applyServerState(result.getData());
        }
    }

    private void requestWindowLayout() {
        if (rightScroll != null) {
            rightScroll.getContentPanel().requestLayout();
            rightScroll.requestLayout();
        }
        if (window != null) {
            window.requestLayout();
        }
    }

    private static String truncate(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) {
            return text == null ? "" : text;
        }
        return text.substring(0, Math.max(1, maxLen - 3)) + "...";
    }
}
