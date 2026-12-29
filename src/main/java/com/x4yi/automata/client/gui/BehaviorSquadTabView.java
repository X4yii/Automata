package com.x4yi.automata.client.gui;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiLabel;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.GuiScrollPanel;
import com.x4yi.x4ui.client.gui.component.GuiTextInput;
import com.x4yi.x4ui.client.gui.component.GuiToggle;
import com.x4yi.x4ui.client.gui.component.GuiVirtualList;
import com.x4yi.x4ui.client.gui.input.KeyCodes;
import com.x4yi.x4ui.common.State;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.client.gui.AutomatonGuiState.SquadmateEntry;

@SideOnly(Side.CLIENT)
public final class BehaviorSquadTabView {

    private static final int SQUAD_LIST_HEIGHT = 54;
    private static final int SQUAD_ROW_HEIGHT = 16;

    private final GuiScrollPanel root;
    private final GuiTextInput squadChannelInput;
    private final GuiTextInput nameInput;
    private final GuiTextInput skinInput;
    private final GuiLabel squadCountLabel;
    private final GuiVirtualList<SquadmateEntry> squadList;
    private final EntityFilterCard filterCard;
    private final AutomatonGuiState state;
    private String lastSyncedSquad;
    private String lastSyncedName;
    private String lastSyncedSkin;
    private boolean lastSyncedSlim;

    public BehaviorSquadTabView(
            AutomatonGuiState state,
            BiConsumer<String, NBTTagCompound> sendAction,
            Runnable refreshSnapshot) {
        this.state = state;
        this.root = AutomataUiTheme.createTabScroll();

        GuiPanel squadCard = AutomataUiTheme.makeCard(AutomataUiTheme.tr("gui.automata.squad.title"), AutomataUiTheme.ROW_GAP);
        squadCard.add(makeSyncedToggle(
                AutomataUiTheme.tr("gui.automata.squad.cooperation"),
                state.squadCoopState,
                () -> state.getTaskConfig().isSquadCooperation(),
                "automata:toggle_squad",
                sendAction,
                refreshSnapshot));
        this.squadChannelInput = addApplyInputRow(
                squadCard,
                AutomataUiTheme.tr("gui.automata.squad.channel_placeholder"),
                "channel",
                "automata:set_squad_channel",
                sendAction,
                refreshSnapshot);
        this.squadCountLabel = squadCard.add(GuiLabel.of(
                AutomataUiTheme.tr("gui.automata.squad.nearby", 0),
                AutomataUiTheme.COLOR_MUTED));
        this.squadList = squadCard.add(GuiVirtualList.of(
                SQUAD_LIST_HEIGHT,
                SQUAD_ROW_HEIGHT,
                entry -> GuiLabel.of("", AutomataUiTheme.COLOR_TEXT).withPercentWidth(1.0F),
                (comp, entry) -> {
                    GuiLabel lbl = (GuiLabel) comp;
                    String status = entry.downed
                            ? AutomataUiTheme.tr("gui.automata.status.downed")
                            : String.format(Locale.ROOT, "%.0f/%.0f %s",
                                    entry.health, entry.maxHealth, AutomataUiTheme.tr("gui.automata.stat.hp"));
                    lbl.setText(String.format(Locale.ROOT, "%s | %s | %s | %.0fm",
                            entry.name, entry.job, status, entry.distance));
                    lbl.setColor(entry.downed ? AutomataUiTheme.COLOR_RED : AutomataUiTheme.COLOR_TEXT);
                }));
        root.add(squadCard);

        this.filterCard = new EntityFilterCard(state, sendAction, refreshSnapshot);
        root.add(this.filterCard.getCard());

        GuiPanel moveCard = AutomataUiTheme.makeCard(AutomataUiTheme.tr("gui.automata.behavior.movement_title"), AutomataUiTheme.ROW_GAP);
        moveCard.add(makeSyncedToggle(
                AutomataUiTheme.tr("gui.automata.behavior.break_through"),
                state.breakThroughState,
                () -> state.getTaskConfig().isAllowBreakThrough(),
                "automata:toggle_terrain",
                sendAction,
                refreshSnapshot));
        moveCard.add(makeSyncedToggle(
                AutomataUiTheme.tr("gui.automata.behavior.parkour"),
                state.parkourState,
                () -> state.getTaskConfig().isAllowParkour(),
                "automata:toggle_parkour",
                sendAction,
                refreshSnapshot));
        moveCard.add(makeSyncedToggle(
                AutomataUiTheme.tr("gui.automata.behavior.scaffolding"),
                state.scaffoldingState,
                () -> state.getTaskConfig().isAllowScaffolding(),
                "automata:toggle_scaffolding",
                sendAction,
                refreshSnapshot));
        root.add(moveCard);

        GuiPanel appearanceCard = AutomataUiTheme.makeCard(AutomataUiTheme.tr("gui.automata.behavior.appearance_title"), AutomataUiTheme.ROW_GAP);
        this.lastSyncedSlim = Boolean.TRUE.equals(state.slimState.get());
        appearanceCard.add(makeSyncedToggle(
                AutomataUiTheme.tr("gui.automata.behavior.slim_model"),
                state.slimState,
                () -> lastSyncedSlim,
                "automata:toggle_slim",
                sendAction,
                refreshSnapshot));
        this.nameInput = addApplyInputRow(
                appearanceCard,
                AutomataUiTheme.tr("gui.automata.squad.name_placeholder"),
                "name",
                "automata:set_name",
                sendAction,
                refreshSnapshot);
        this.skinInput = addApplyInputRow(
                appearanceCard,
                AutomataUiTheme.tr("gui.automata.squad.skin_placeholder"),
                "skin",
                "automata:set_skin",
                sendAction,
                refreshSnapshot);
        root.add(appearanceCard);

        state.addSnapshotListener(this::syncFromState);
        root.bindState(state.jobOrdinalState, ord -> {
            filterCard.syncFromState();
            root.requestLayout();
        });
        syncFromState();
    }

    private GuiTextInput addApplyInputRow(
            GuiPanel parent,
            String placeholder,
            String nbtKey,
            String actionId,
            BiConsumer<String, NBTTagCompound> sendAction,
            Runnable refreshSnapshot) {
        GuiPanel row = AutomataUiTheme.row(AutomataUiTheme.ROW_GAP);
        GuiTextInput input = row.add(new GuiTextInput(0, 0, 0, AutomataUiTheme.BTN_H), field -> {
            field.withPercentWidth(-1.0F).withFlex(1.0F, 1.0F).withMinWidth(48);
            field.setPlaceholder(placeholder);
            field.setSubmitKey(KeyCodes.ENTER);
        });
        Runnable submit = () -> {
            NBTTagCompound data = new NBTTagCompound();
            data.setString(nbtKey, input.getText().trim());
            sendAction.accept(actionId, data);
            refreshSnapshot.run();
        };
        input.onEnter(submit);
        row.add(GuiButton.of(AutomataUiTheme.tr("gui.automata.squad.apply"), submit)
                .withVariant(GuiButton.Variant.PRIMARY), btn -> btn.withSize(42, AutomataUiTheme.BTN_H));
        row.add(GuiButton.of("x", () -> {
            input.setText("");
            submit.run();
        }).withVariant(GuiButton.Variant.DANGER).withTooltip(AutomataUiTheme.tr("gui.automata.tasks.clear")),
                btn -> btn.withSize(AutomataUiTheme.BTN_H, AutomataUiTheme.BTN_H));
        parent.add(row);
        return input;
    }

    private GuiToggle makeSyncedToggle(
            String label,
            State<Boolean> boundState,
            BooleanSupplier currentVal,
            String actionId,
            BiConsumer<String, NBTTagCompound> sendAction,
            Runnable refreshSnapshot) {
        GuiToggle toggle = new GuiToggle(0, 0, 0, AutomataUiTheme.BTN_H, label, Boolean.TRUE.equals(boundState.get()), val -> {
            if (!state.isApplyingSnapshot() && val != currentVal.getAsBoolean()) {
                sendAction.accept(actionId, null);
                refreshSnapshot.run();
            }
        });
        toggle.withPercentWidth(1.0F);
        toggle.bindState(boundState);
        return toggle;
    }

    private void syncFromState() {
        String nextSquad = state.getTaskConfig().getSquadChannel();
        if (!squadChannelInput.isFocused() && !Objects.equals(nextSquad, lastSyncedSquad)) {
            squadChannelInput.setText(nextSquad);
            squadChannelInput.setCursorPosition(0);
            lastSyncedSquad = nextSquad;
        }
        String nextName = state.getAutomatonName();
        if (!nameInput.isFocused() && !Objects.equals(nextName, lastSyncedName)) {
            nameInput.setText(nextName);
            nameInput.setCursorPosition(0);
            lastSyncedName = nextName;
        }
        String nextSkin = state.getSkinName();
        if (!skinInput.isFocused() && !Objects.equals(nextSkin, lastSyncedSkin)) {
            skinInput.setText(nextSkin);
            skinInput.setCursorPosition(0);
            lastSyncedSkin = nextSkin;
        }
        this.lastSyncedSlim = Boolean.TRUE.equals(state.slimState.get());
        List<SquadmateEntry> mates = state.getSquadmates();
        squadCountLabel.setText(AutomataUiTheme.tr("gui.automata.squad.nearby", mates.size()));
        squadList.setItems(mates);
        filterCard.syncFromState();
        root.requestLayout();
    }

    public GuiScrollPanel getRoot() {
        return root;
    }
}
