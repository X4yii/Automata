package com.x4yi.automata.client.gui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import com.x4yi.x4ui.common.State;

import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.item.AutomaStaffMode;
import com.x4yi.automata.item.ItemAutomaStaff;
import com.x4yi.automata.item.StaffInstruction;

@SideOnly(Side.CLIENT)
public final class StaffGuiState {

    public final State<AutomaStaffMode> activeModeState;
    public final State<Integer> activeInstructionIdState;
    public final State<List<StaffInstruction>> instructionsState;
    public final State<List<StaffRosterEntry>> rosterState = new State<>(Collections.emptyList());
    public final State<String> rosterFilterState = new State<>("");
    public final State<Integer> selectedBotIdState = new State<>(-1);
    public final State<StaffInstruction.Type> selectedTypeState = new State<>(StaffInstruction.Type.DELIVER_ITEM);
    public final State<Integer> selectedAmountState = new State<>(StaffInstruction.AMOUNT_ALL);
    public final State<Boolean> matchMetaState = new State<>(true);
    public final State<Boolean> dropAllState = new State<>(false);
    public final State<String> squadFilterState = new State<>("");
    public final State<String> feedbackState = new State<>("");
    public final State<Boolean> itemSelectionModeState = new State<>(false);
    public final State<Set<Integer>> selectedSlotsState = new State<>(Collections.emptySet());
    public final State<String> zoneSummaryState = new State<>("");
    public final State<String> chestSummaryState = new State<>("");

    private Set<Integer> backupSelectedSlots = Collections.emptySet();

    public StaffGuiState(ItemStack initialStaff) {
        AutomaStaffMode mode = ItemAutomaStaff.getActiveMode(initialStaff);
        int activeId = StaffInstruction.getActiveInstructionId(initialStaff);
        List<StaffInstruction> initialList = Collections.unmodifiableList(new ArrayList<>(StaffInstruction.loadList(initialStaff)));
        this.activeModeState = new State<>(mode != null ? mode : AutomaStaffMode.SELECT_ZONE);
        this.activeInstructionIdState = new State<>(activeId);
        this.instructionsState = new State<>(initialList);
        updateStaffMetaFromStack(initialStaff);
    }

    public void updateStaffMetaFromStack(ItemStack staff) {
        BlockPos p1 = ItemAutomaStaff.getPos1(staff);
        BlockPos p2 = ItemAutomaStaff.getPos2(staff);
        zoneSummaryState.set(AutomataUiTheme.tr(
                "gui.automata.tasks.zone_ab",
                AutomataUiTheme.formatPos(p1),
                AutomataUiTheme.formatPos(p2)));
        chestSummaryState.set(
                AutomataUiTheme.tr("gui.automata.tasks.saving") + ": " + AutomataUiTheme.formatPos(ItemAutomaStaff.getSavingChestPos(staff))
                        + "  |  " + AutomataUiTheme.tr("gui.automata.tasks.source") + ": " + AutomataUiTheme.formatPos(ItemAutomaStaff.getSourceChestPos(staff)));
    }

    public void applyServerState(@Nullable NBTTagCompound data) {
        if (data == null) {
            return;
        }
        if (data.hasKey("instructions", Constants.NBT.TAG_LIST)) {
            NBTTagList listTag = data.getTagList("instructions", Constants.NBT.TAG_COMPOUND);
            List<StaffInstruction> parsed = new ArrayList<>(listTag.tagCount());
            for (int i = 0; i < listTag.tagCount(); i++) {
                StaffInstruction instr = StaffInstruction.readFromNBT(listTag.getCompoundTagAt(i));
                if (instr != null) {
                    parsed.add(instr);
                }
            }
            instructionsState.set(Collections.unmodifiableList(parsed));
        }
        if (data.hasKey("mode")) {
            AutomaStaffMode mode = AutomaStaffMode.fromName(data.getString("mode"));
            if (mode != null) {
                activeModeState.set(mode);
            }
        }
        if (data.hasKey("activeId")) {
            activeInstructionIdState.set(data.getInteger("activeId"));
        }
        if (data.hasKey("boundId")) {
            selectedBotIdState.set(data.getInteger("boundId"));
        }
        if (data.hasKey("zoneText")) {
            zoneSummaryState.set(data.getString("zoneText"));
        }
        if (data.hasKey("chestText")) {
            chestSummaryState.set(data.getString("chestText"));
        }
        if (data.hasKey("roster", Constants.NBT.TAG_LIST)) {
            NBTTagList rosterTag = data.getTagList("roster", Constants.NBT.TAG_COMPOUND);
            List<StaffRosterEntry> entries = new ArrayList<>(rosterTag.tagCount());
            for (int i = 0; i < rosterTag.tagCount(); i++) {
                entries.add(StaffRosterEntry.fromNbt(rosterTag.getCompoundTagAt(i)));
            }
            rosterState.set(Collections.unmodifiableList(entries));
        }
    }

    public void enterItemSelectionMode() {
        Set<Integer> current = selectedSlotsState.get();
        backupSelectedSlots = current == null ? Collections.emptySet() : new LinkedHashSet<>(current);
        feedbackState.set("");
        itemSelectionModeState.set(true);
    }

    public void cancelItemSelectionMode() {
        selectedSlotsState.set(Collections.unmodifiableSet(new LinkedHashSet<>(backupSelectedSlots)));
        itemSelectionModeState.set(false);
    }

    public void togglePlayerSlot(int invIndex) {
        Set<Integer> current = selectedSlotsState.get();
        Set<Integer> next = current == null ? new LinkedHashSet<>() : new LinkedHashSet<>(current);
        if (!next.add(invIndex)) {
            next.remove(invIndex);
        }
        selectedSlotsState.set(Collections.unmodifiableSet(next));
    }

    public void clearSelectedSlots() {
        selectedSlotsState.set(Collections.emptySet());
        backupSelectedSlots = Collections.emptySet();
    }

    public int[] getSelectedSlotArray() {
        Set<Integer> current = selectedSlotsState.get();
        if (current == null || current.isEmpty()) {
            return new int[0];
        }
        int[] out = new int[current.size()];
        int i = 0;
        for (Integer idx : current) {
            out[i++] = idx;
        }
        return out;
    }

    @Nullable
    public StaffRosterEntry getSelectedRosterEntry() {
        Integer selectedId = selectedBotIdState.get();
        List<StaffRosterEntry> list = rosterState.get();
        if (selectedId == null || selectedId < 0 || list == null) {
            return null;
        }
        for (StaffRosterEntry entry : list) {
            if (entry.entityId() == selectedId) {
                return entry;
            }
        }
        return null;
    }

    @Nullable
    public StaffInstruction getActiveInstruction() {
        Integer activeId = activeInstructionIdState.get();
        if (activeId == null || activeId <= 0) {
            return null;
        }
        List<StaffInstruction> list = instructionsState.get();
        if (list == null) {
            return null;
        }
        for (StaffInstruction instr : list) {
            if (instr.getId() == activeId) {
                return instr;
            }
        }
        return null;
    }

    public static String formatInstructionSummary(StaffInstruction instr) {
        if (instr.getType() == StaffInstruction.Type.DELIVER_ITEM) {
            ItemStack tpl = instr.getTemplateItem();
            String itemName = tpl.isEmpty() ? "?" : tpl.getDisplayName();
            String qty = instr.getAmount() == StaffInstruction.AMOUNT_ALL
                    ? I18n.format("gui.automata.staff.amount_all")
                    : "x" + instr.getAmount();
            return itemName + " (" + qty + ")";
        }
        if (instr.getType() == StaffInstruction.Type.CALL_NEARBY && !instr.getSquadFilter().isEmpty()) {
            return I18n.format(instr.getType().getLangKey()) + " [" + instr.getSquadFilter() + "]";
        }
        return I18n.format(instr.getType().getLangKey());
    }
}
