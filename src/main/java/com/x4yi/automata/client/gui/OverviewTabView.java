package com.x4yi.automata.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import com.x4yi.x4ui.client.gui.base.GuiBaseContainer;
import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiGridPanel;
import com.x4yi.x4ui.client.gui.component.GuiLabel;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.GuiScrollPanel;
import com.x4yi.x4ui.client.gui.component.GuiSlot;
import com.x4yi.x4ui.client.gui.component.layout.FlexAlign;
import com.x4yi.x4ui.client.gui.component.layout.FlexDirection;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.compat.UsefulBackpacksCompat;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.gui.ContainerAutomaton;

@SideOnly(Side.CLIENT)
public final class OverviewTabView {

    private static final int BAUBLES_PER_ROW = 7;
    private static final int DRAWER_MIN_COLS = 4;
    private static final int DRAWER_MAX_COLS = 7;
    private static final int DRAWER_SLOT_PITCH = 19;
    private static final int DRAWER_PAD_W = 26;
    private static final int DRAWER_PAD_H = 36;
    private static final int DRAWER_MIN_H = 110;
    private static final int DRAWER_MAX_H = 256;

    private final GuiBaseContainer screen;
    private final ContainerAutomaton container;
    private final List<GuiSlot> backpackGuiSlots = new ArrayList<>();

    private final GuiScrollPanel root;
    private final GuiLabel backpackLabel;
    private final GuiButton backpackToggleBtn;
    private final GuiPanel backpackDrawer;
    private final GuiLabel backpackSideTitle;
    private final GuiGridPanel backpackGrid;
    private final Runnable onDrawerChanged;

    private boolean backpackOpen = false;
    private int renderedSlots = -1;
    private ItemStack lastObservedBackpack = ItemStack.EMPTY;

    public OverviewTabView(
            GuiBaseContainer screen,
            ContainerAutomaton container,
            EntityAutomaton bot,
            AutomatonGuiState state,
            BiConsumer<String, NBTTagCompound> sendAction,
            Runnable refreshSnapshot,
            Runnable onDrawerChanged) {
        this.screen = screen;
        this.container = container;
        this.onDrawerChanged = onDrawerChanged;
        this.root = AutomataUiTheme.createTabScroll();

        GuiPanel gearCard = AutomataUiTheme.makeCard(AutomataUiTheme.tr("gui.automata.overview.loadout"), AutomataUiTheme.ROW_GAP);
        GuiPanel armorRow = GuiPanel.row(2).withHugContent(true).withAlignItems(FlexAlign.CENTER);
        armorRow.withSize(0, AutomataUiTheme.SLOT_SIZE);
        for (int i = ContainerAutomaton.ARMOR_SLOT_START; i < ContainerAutomaton.ARMOR_SLOT_COUNT; i++) {
            armorRow.add(AutomatonGuiSlot.armor(i, container.getSlot(i), screen));
        }
        gearCard.add(armorRow);

        gearCard.add(GuiLabel.of(AutomataUiTheme.tr("gui.automata.overview.hands_backpack"), AutomataUiTheme.COLOR_MUTED));
        GuiPanel handsRow = GuiPanel.row(AutomataUiTheme.ROW_GAP).withHugContent(true).withAlignItems(FlexAlign.CENTER);
        handsRow.withSize(0, AutomataUiTheme.SLOT_SIZE);
        for (int i = ContainerAutomaton.HANDS_SLOT_START; i <= ContainerAutomaton.HANDS_SLOT_END; i++) {
            handsRow.add(AutomatonGuiSlot.handOrBackpack(i, container.getSlot(i), screen));
        }
        this.backpackToggleBtn = handsRow.add(GuiButton.of(AutomataUiTheme.tr("gui.automata.overview.backpack"), () -> {
            backpackOpen = !backpackOpen;
            syncBackpackUi();
        }), btn -> btn.withSize(68, AutomataUiTheme.SMALL_BTN_H).withVisible(false));
        gearCard.add(handsRow);
        this.backpackLabel = gearCard.add(GuiLabel.of(state.getBackpackSummary(), AutomataUiTheme.COLOR_MUTED));

        int baubleCount = container.getBaubleSlotCount();
        if (baubleCount > 0) {
            gearCard.add(GuiLabel.of(AutomataUiTheme.tr("gui.automata.overview.baubles"), AutomataUiTheme.COLOR_MUTED));
            int baubleStart = container.getBaubleSlotStart();
            for (int start = 0; start < baubleCount; start += BAUBLES_PER_ROW) {
                GuiPanel baublesRow = GuiPanel.row(2).withHugContent(true).withAlignItems(FlexAlign.CENTER);
                baublesRow.withSize(0, AutomataUiTheme.SLOT_SIZE);
                int end = Math.min(baubleCount, start + BAUBLES_PER_ROW);
                for (int i = start; i < end; i++) {
                    baublesRow.add(AutomatonGuiSlot.bauble(
                            container.getBaubleSlotTypeName(i),
                            container.getSlot(baubleStart + i),
                            screen));
                }
                gearCard.add(baublesRow);
            }
        }
        root.add(gearCard);

        this.backpackDrawer = new GuiPanel(0, 0, 159, 220)
                .withHugContent(false)
                .withFlexDirection(FlexDirection.VERTICAL)
                .withAlignItems(FlexAlign.STRETCH)
                .withGap(AutomataUiTheme.ROW_GAP)
                .withPadding(8)
                .withBackgroundColor(AutomataUiTheme.COLOR_BG)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(6);
        this.backpackDrawer.withFlexShrink(1.0F)
                .withMinWidth(DRAWER_MIN_COLS * DRAWER_SLOT_PITCH + DRAWER_PAD_W)
                .withVisible(false);
        this.backpackSideTitle = this.backpackDrawer.add(
                GuiLabel.of(AutomataUiTheme.tr("gui.automata.overview.backpack"), AutomataUiTheme.COLOR_TEXT));
        this.backpackGrid = this.backpackDrawer.add(GuiGridPanel.slotGrid(180, 1).withAutoColumns());
        this.backpackGrid.withPercentWidth(-1.0F).withFlex(1.0F, 1.0F).withMinHeight(40);

        GuiPanel storageCard = AutomataUiTheme.makeCard(
                AutomataUiTheme.tr("gui.automata.overview.bot_hotbar", ContainerAutomaton.BOT_HOTBAR_COUNT),
                AutomataUiTheme.ROW_GAP);
        addSlotGrid(screen, container, storageCard, ContainerAutomaton.BOT_HOTBAR_START, 1, ContainerAutomaton.INVENTORY_GRID_COLS);
        storageCard.add(GuiLabel.of(
                AutomataUiTheme.tr("gui.automata.overview.bot_storage", ContainerAutomaton.BOT_STORAGE_COUNT),
                AutomataUiTheme.COLOR_MUTED));
        addSlotGrid(screen, container, storageCard, ContainerAutomaton.BOT_STORAGE_START,
                ContainerAutomaton.BOT_STORAGE_ROWS, ContainerAutomaton.INVENTORY_GRID_COLS);
        storageCard.add(GuiLabel.of(AutomataUiTheme.tr("gui.automata.overview.player_inventory"), AutomataUiTheme.COLOR_MUTED));
        addSlotGrid(screen, container, storageCard, ContainerAutomaton.PLAYER_INV_START,
                ContainerAutomaton.PLAYER_INV_ROWS, ContainerAutomaton.INVENTORY_GRID_COLS);
        addSlotGrid(screen, container, storageCard, ContainerAutomaton.PLAYER_HOTBAR_START,
                1, ContainerAutomaton.INVENTORY_GRID_COLS);
        root.add(storageCard);

        state.addSnapshotListener(() -> {
            backpackLabel.setText(state.getBackpackSummary());
            syncBackpackUi();
        });
        syncBackpackUi();
    }

    public void pollLiveBackpackSlot() {
        ItemStack equipped = container.getSlot(ContainerAutomaton.BACKPACK_SLOT_INDEX).getStack();
        if (!ItemStack.areItemStacksEqual(lastObservedBackpack, equipped)) {
            syncBackpackUi();
        }
    }

    public void syncBackpackUi() {
        ItemStack equipped = container.getSlot(ContainerAutomaton.BACKPACK_SLOT_INDEX).getStack();
        lastObservedBackpack = equipped.isEmpty() ? ItemStack.EMPTY : equipped.copy();
        boolean hasBackpack = container.getMaxBackpackSlots() > 0
                && !equipped.isEmpty()
                && UsefulBackpacksCompat.isUsefulBackpack(equipped);
        backpackToggleBtn.setVisible(hasBackpack);
        backpackToggleBtn.setSelected(hasBackpack && backpackOpen);
        if (!hasBackpack || !backpackOpen) {
            if (!hasBackpack) {
                backpackOpen = false;
            }
            backpackDrawer.setVisible(false);
            hideBackpackSlots();
            onDrawerChanged.run();
            return;
        }
        int[] dims = UsefulBackpacksCompat.getBackpackDimensions(equipped);
        int cols = Math.max(1, dims[0]);
        int totalSlots = Math.min(container.getMaxBackpackSlots(), Math.max(1, dims[2]));
        backpackSideTitle.setText(AutomataUiTheme.tr("gui.automata.overview.backpack_count", totalSlots));
        if (totalSlots != renderedSlots) {
            rebuildBackpackGrid(totalSlots);
        }
        int cappedCols = Math.min(DRAWER_MAX_COLS, Math.max(DRAWER_MIN_COLS, cols));
        int desiredW = cappedCols * DRAWER_SLOT_PITCH + DRAWER_PAD_W;
        int neededRows = (totalSlots + cappedCols - 1) / cappedCols;
        int desiredH = Math.min(DRAWER_MAX_H, Math.max(DRAWER_MIN_H, neededRows * DRAWER_SLOT_PITCH + DRAWER_PAD_H));
        backpackDrawer.setWidth(desiredW);
        backpackDrawer.setHeight(desiredH);
        backpackDrawer.setVisible(true);
        onDrawerChanged.run();
    }

    public void syncDrawerGridBounds() {
        if (!backpackDrawer.isVisible()) {
            hideBackpackSlots();
            return;
        }
        backpackDrawer.requestLayout();
        backpackDrawer.update(0.0F);
        backpackGrid.layoutGrid();
        int shownCols = backpackGrid.getComputedColumns();
        int shownRows = (Math.max(1, renderedSlots) + shownCols - 1) / shownCols;
        backpackSideTitle.setText(AutomataUiTheme.tr(
                "gui.automata.overview.backpack_grid", shownCols, shownRows, renderedSlots));
    }

    private void rebuildBackpackGrid(int totalSlots) {
        backpackGuiSlots.clear();
        backpackGrid.clearChildren();
        int bpStart = container.getBackpackSlotStart();
        for (int i = 0; i < totalSlots; i++) {
            GuiSlot slot = backpackGrid.add(GuiSlot.of(container.getSlot(bpStart + i), screen));
            backpackGuiSlots.add(slot);
        }
        for (int i = totalSlots; i < container.getMaxBackpackSlots(); i++) {
            net.minecraft.inventory.Slot hidden = container.getSlot(bpStart + i);
            hidden.xPos = -9999;
            hidden.yPos = -9999;
        }
        renderedSlots = totalSlots;
    }

    public void hideBackpackSlots() {
        int bpStart = container.getBackpackSlotStart();
        for (int i = 0; i < container.getMaxBackpackSlots(); i++) {
            net.minecraft.inventory.Slot hidden = container.getSlot(bpStart + i);
            hidden.xPos = -9999;
            hidden.yPos = -9999;
        }
    }

    public GuiPanel getBackpackDrawer() {
        return backpackDrawer;
    }

    private static void addSlotGrid(
            GuiBaseContainer screen, ContainerAutomaton container, GuiPanel parent, int startIdx, int rows, int cols) {
        GuiPanel grid = GuiPanel.column(1).withHugContent(true);
        for (int r = 0; r < rows; r++) {
            GuiPanel row = GuiPanel.row(1).withHugContent(true);
            row.withSize(0, AutomataUiTheme.SLOT_SIZE);
            for (int c = 0; c < cols; c++) {
                row.add(GuiSlot.of(container.getSlot(startIdx + r * cols + c), screen));
            }
            grid.add(row);
        }
        parent.add(grid);
    }

    public GuiScrollPanel getRoot() {
        return root;
    }
}
