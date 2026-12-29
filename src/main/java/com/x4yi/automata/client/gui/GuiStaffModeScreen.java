package com.x4yi.automata.client.gui;

import com.x4yi.x4ui.client.gui.base.GuiBaseScreen;
import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiLabel;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.layout.FlexAlign;
import com.x4yi.x4ui.client.gui.component.layout.FlexDirection;
import com.x4yi.x4ui.client.gui.utils.GuiBuilder;
import com.x4yi.x4ui.client.gui.utils.Insets;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.item.AutomaStaffMode;
import com.x4yi.automata.item.DevStaffMode;
import com.x4yi.automata.item.IStaffMode;
import com.x4yi.automata.item.ItemAutomaDevStaff;
import com.x4yi.automata.item.ItemAutomaStaff;
import com.x4yi.automata.item.StaffModeIcons;

@SideOnly(Side.CLIENT)
public class GuiStaffModeScreen extends GuiBaseScreen {

    private static final int WINDOW_W = 360;
    private static final int STAFF_WINDOW_H = 252;
    private static final int DEV_WINDOW_H = 282;
    private static final int INDEX_COL_W = 16;
    private static final int MODE_BTN_W = 118;
    private static final int ROW_H = 22;

    private final boolean devStaff;
    private final ItemStack heldStack;
    private final IStaffMode[] modes;

    public GuiStaffModeScreen(ItemStack heldStack, boolean devStaff) {
        super(devStaff ? "Automa Dev Staff" : "Automa Staff");
        this.heldStack = heldStack;
        this.devStaff = devStaff;
        this.modes = devStaff ? DevStaffMode.values() : AutomaStaffMode.values();
        setAnimateOpen(false);
        setDimBackground(true);
    }

    public static void open(ItemStack heldStack) {
        if (heldStack.isEmpty()) {
            return;
        }
        boolean isDev = heldStack.getItem() instanceof ItemAutomaDevStaff;
        if (!isDev && !(heldStack.getItem() instanceof ItemAutomaStaff)) {
            return;
        }
        GuiBuilder.open(new GuiStaffModeScreen(heldStack, isDev));
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    protected void initComponents() {
        ItemStack activeStack = getLiveMainhandStack();
        if (activeStack.isEmpty()) {
            activeStack = heldStack;
        }
        IStaffMode current = devStaff
                ? ItemAutomaDevStaff.getActiveMode(activeStack)
                : ItemAutomaStaff.getActiveMode(activeStack);

        GuiPanel window = createCenteredWindow(WINDOW_W, devStaff ? DEV_WINDOW_H : STAFF_WINDOW_H)
                .withFlexDirection(FlexDirection.VERTICAL)
                .withAlignItems(FlexAlign.STRETCH)
                .withGap(6)
                .withPadding(8)
                .withBackgroundColor(AutomataUiTheme.COLOR_BG)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(6);

        GuiPanel header = window.add(GuiPanel.row(6)
                .withHugContent(false)
                .withPercentWidth(1.0F)
                .withPadding(new Insets(0, 6, 0, 6))
                .withBackgroundColor(AutomataUiTheme.COLOR_SURFACE)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(4)
                .withAlignItems(FlexAlign.CENTER));
        header.withSize(0, 24);
        header.add(GuiLabel.of(devStaff ? "Automa Dev Staff" : "Automa Staff", AutomataUiTheme.COLOR_TEXT));
        header.add(GuiLabel.of("[" + resolveModeLabel(current) + "]", AutomataUiTheme.COLOR_ACCENT));
        header.add(GuiPanel.spacer());
        header.add(GuiButton.of("X", this::closeScreen).withVariant(GuiButton.Variant.GHOST),
                btn -> btn.withSize(20, 18));

        GuiPanel listCard = window.add(GuiPanel.column(4)
                .withHugContent(true)
                .withPercentWidth(1.0F)
                .withPadding(6)
                .withBackgroundColor(AutomataUiTheme.COLOR_CARD)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(4)
                .withAlignItems(FlexAlign.STRETCH));

        for (int i = 0; i < modes.length; i++) {
            IStaffMode mode = modes[i];
            boolean selected = mode == current;
            GuiPanel row = listCard.add(GuiPanel.row(6)
                    .withHugContent(false)
                    .withPercentWidth(1.0F)
                    .withPadding(new Insets(0, 4, 0, 6))
                    .withBackgroundColor(selected ? 0xFF2D3646 : AutomataUiTheme.COLOR_SURFACE)
                    .withBorder(1, selected ? AutomataUiTheme.COLOR_ACCENT : AutomataUiTheme.COLOR_BORDER)
                    .withCornerRadius(3)
                    .withAlignItems(FlexAlign.CENTER));
            row.withSize(0, ROW_H);

            row.add(GuiLabel.of((i + 1) + ".", selected ? AutomataUiTheme.COLOR_ACCENT : AutomataUiTheme.COLOR_MUTED),
                    idx -> idx.withSize(INDEX_COL_W, 12));

            GuiButton btn = row.add(
                    GuiButton.of(resolveModeLabel(mode), () -> selectMode(mode))
                            .withItemIcon(StaffModeIcons.resolve(mode))
                            .withIconPlacement(GuiButton.IconPlacement.LEFT)
                            .withIconGap(6)
                            .withVariant(selected ? GuiButton.Variant.PRIMARY : GuiButton.Variant.GHOST)
                            .withTooltip(mode.getHint()),
                    b -> b.withSize(MODE_BTN_W, ROW_H - 4));
            btn.setSelected(selected);

            row.add(GuiLabel.of(mode.getHint(), selected ? AutomataUiTheme.COLOR_TEXT : AutomataUiTheme.COLOR_MUTED),
                    hint -> hint.withPercentWidth(-1.0F).withFlex(1.0F, 1.0F));
        }

        window.add(buildFooter(activeStack));
    }

    private GuiPanel buildFooter(ItemStack activeStack) {
        GuiPanel footer = GuiPanel.column(4)
                .withHugContent(true)
                .withPercentWidth(1.0F)
                .withPadding(6)
                .withBackgroundColor(AutomataUiTheme.COLOR_SURFACE)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(4)
                .withAlignItems(FlexAlign.STRETCH);

        if (devStaff) {
            String status = AutomataUiTheme.tr(
                    "gui.automata.staff.dev_status",
                    AutomataUiTheme.tr(ItemAutomaDevStaff.hasTemplate(activeStack) ? "gui.automata.common.saved" : "gui.automata.common.none"),
                    AutomataUiTheme.tr(ItemAutomaDevStaff.hasBoundBot(activeStack) ? "gui.automata.common.linked" : "gui.automata.common.none"));
            footer.add(GuiLabel.of(status, AutomataUiTheme.COLOR_MUTED));
            footer.add(GuiLabel.of(AutomataUiTheme.tr("gui.automata.staff.hotkey_hint", Math.min(9, modes.length)), AutomataUiTheme.COLOR_MUTED));
            return footer;
        }

        BlockPos p1 = ItemAutomaStaff.getPos1(activeStack);
        BlockPos p2 = ItemAutomaStaff.getPos2(activeStack);
        String zoneText = AutomataUiTheme.tr("gui.automata.tasks.zone_ab", AutomataUiTheme.formatPos(p1), AutomataUiTheme.formatPos(p2));
        String chestText = AutomataUiTheme.tr("gui.automata.tasks.saving") + ": " + AutomataUiTheme.formatPos(ItemAutomaStaff.getSavingChestPos(activeStack))
                + "  |  " + AutomataUiTheme.tr("gui.automata.tasks.source") + ": " + AutomataUiTheme.formatPos(ItemAutomaStaff.getSourceChestPos(activeStack));
        footer.add(GuiLabel.of(zoneText, AutomataUiTheme.COLOR_MUTED));
        footer.add(GuiLabel.of(chestText, AutomataUiTheme.COLOR_MUTED));

        GuiPanel actions = footer.add(GuiPanel.row(6).withHugContent(true).withPercentWidth(1.0F));
        actions.add(GuiButton.of(AutomataUiTheme.tr("gui.automata.staff.clear_zone"), () -> sendQuickAction("clear_zone"))
                .withVariant(GuiButton.Variant.GHOST), b -> b.withSize(0, AutomataUiTheme.BTN_H).withFlex(1.0F, 1.0F));
        actions.add(GuiButton.of(AutomataUiTheme.tr("gui.automata.staff.unbind_bot"), () -> sendQuickAction("unbind_bot"))
                .withVariant(GuiButton.Variant.DANGER), b -> b.withSize(0, AutomataUiTheme.BTN_H).withFlex(1.0F, 1.0F));
        return footer;
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws java.io.IOException {
        if (typedChar >= '1' && typedChar <= '9') {
            int idx = typedChar - '1';
            if (idx >= 0 && idx < modes.length) {
                selectMode(modes[idx]);
                return;
            }
        }
        super.keyTyped(typedChar, keyCode);
    }

    private void selectMode(IStaffMode mode) {
        ItemStack live = getLiveMainhandStack();
        NBTTagCompound data = new NBTTagCompound();
        if (devStaff && mode instanceof DevStaffMode devMode) {
            if (!live.isEmpty() && live.getItem() instanceof ItemAutomaDevStaff) {
                ItemAutomaDevStaff.setActiveMode(live, devMode);
            }
            data.setString("devMode", devMode.name());
            sendActionToServer("automata:set_dev_staff_mode", data);
        } else if (!devStaff && mode instanceof AutomaStaffMode staffMode) {
            if (!live.isEmpty() && live.getItem() instanceof ItemAutomaStaff) {
                ItemAutomaStaff.setActiveMode(live, staffMode);
            }
            data.setString("staffMode", staffMode.name());
            sendActionToServer("automata:set_staff_mode", data);
        }
        closeScreen();
    }

    private void sendQuickAction(String op) {
        ItemStack live = getLiveMainhandStack();
        if (!live.isEmpty() && live.getItem() instanceof ItemAutomaStaff) {
            if ("clear_zone".equals(op)) {
                ItemAutomaStaff.clearZone(live);
            } else if ("unbind_bot".equals(op)) {
                ItemAutomaStaff.unbindAutomaton(live);
            }
        }
        NBTTagCompound data = new NBTTagCompound();
        data.setString("op", op);
        sendActionToServer("automata:staff_quick_action", data);
        closeScreen();
    }

    private ItemStack getLiveMainhandStack() {
        Minecraft mc = Minecraft.getMinecraft();
        return mc.player != null ? mc.player.getHeldItemMainhand() : ItemStack.EMPTY;
    }

    private static String resolveModeLabel(IStaffMode mode) {
        String key = mode.getTranslationKey();
        return I18n.hasKey(key) ? I18n.format(key) : mode.getDisplayName();
    }
}
