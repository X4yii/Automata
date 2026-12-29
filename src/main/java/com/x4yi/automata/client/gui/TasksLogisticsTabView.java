package com.x4yi.automata.client.gui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiLabel;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.GuiScrollPanel;
import com.x4yi.x4ui.client.gui.component.layout.FlexAlign;
import com.x4yi.x4ui.client.gui.component.slider.GuiSliderDouble;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.ai.AutomatonTaskConfig;
import com.x4yi.automata.ai.TaskCompletionBehavior;
import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.api.JobDescriptor;
import com.x4yi.automata.client.RegionSelectionController;
import com.x4yi.automata.entity.EntityAutomaton;

@SideOnly(Side.CLIENT)
public final class TasksLogisticsTabView {

    private final GuiScrollPanel root;
    private final Map<ResourceLocation, GuiButton> jobButtons = new LinkedHashMap<>();
    private final GuiButton idleButton;
    private final GuiLabel jobDescLabel;
    private final GuiLabel requirementWarningLabel;
    private final GuiPanel zoneCard;
    private final GuiLabel zoneSummaryLabel;
    private final GuiPanel paramsCard;
    private final GuiPanel radiusBlock;
    private final GuiLabel radiusLabel;
    private final GuiButton completionBtn;
    private final GuiPanel logisticsCard;
    private final GuiLabel sourceChestLabel;
    private final GuiLabel savingChestLabel;
    private boolean initialized;

    public TasksLogisticsTabView(
            EntityAutomaton bot,
            AutomatonGuiState state,
            BiConsumer<String, NBTTagCompound> sendAction,
            Runnable refreshSnapshot) {
        this.root = AutomataUiTheme.createTabScroll();

        GuiPanel jobsCard = AutomataUiTheme.makeCard(AutomataUiTheme.tr("gui.automata.tasks.active_job"), AutomataUiTheme.ROW_GAP);
        List<JobDescriptor> activeJobs = new ArrayList<>();
        for (JobDescriptor descriptor : AutomataAPI.getAllJobs()) {
            if (!AutomatonBuiltInJobs.IDLE.equals(descriptor.getId())) {
                activeJobs.add(descriptor);
            }
        }
        for (int i = 0; i < activeJobs.size(); i += 2) {
            GuiPanel row = AutomataUiTheme.row(AutomataUiTheme.ROW_GAP);
            row.add(createJobButton(activeJobs.get(i), sendAction, refreshSnapshot));
            if (i + 1 < activeJobs.size()) {
                row.add(createJobButton(activeJobs.get(i + 1), sendAction, refreshSnapshot));
            }
            jobsCard.add(row);
        }
        this.idleButton = jobsCard.add(GuiButton.of(AutomataUiTheme.tr("gui.automata.tasks.stop_idle"), () -> {
            NBTTagCompound data = new NBTTagCompound();
            data.setString("jobId", AutomatonBuiltInJobs.IDLE.toString());
            sendAction.accept("automata:set_job", data);
            refreshSnapshot.run();
        }).withVariant(GuiButton.Variant.DANGER), btn -> btn.withSize(0, AutomataUiTheme.SMALL_BTN_H).withPercentWidth(1.0F));
        this.jobButtons.put(AutomatonBuiltInJobs.IDLE, this.idleButton);

        this.jobDescLabel = jobsCard.add(GuiLabel.of("", AutomataUiTheme.COLOR_MUTED), lbl -> lbl.withPercentWidth(1.0F));
        this.requirementWarningLabel = jobsCard.add(GuiLabel.of("", AutomataUiTheme.COLOR_RED), lbl -> {
            lbl.withPercentWidth(1.0F);
            lbl.setVisible(false);
        });
        root.add(jobsCard);

        this.zoneCard = AutomataUiTheme.makeCard(AutomataUiTheme.tr("gui.automata.tasks.work_zone"), AutomataUiTheme.ROW_GAP);
        this.zoneSummaryLabel = zoneCard.add(GuiLabel.of("", AutomataUiTheme.COLOR_MUTED), lbl -> lbl.withPercentWidth(1.0F));

        GuiPanel primaryZoneRow = AutomataUiTheme.row(AutomataUiTheme.ROW_GAP);
        primaryZoneRow.add(AutomataUiTheme.flexButton(
                AutomataUiTheme.tr("gui.automata.tasks.select_world"),
                () -> {
                    AutomatonTaskConfig cfg = state.getTaskConfig();
                    RegionSelectionController.startSession(bot.getEntityId(), cfg.getPos1(), cfg.getPos2());
                },
                GuiButton.Variant.PRIMARY,
                AutomataUiTheme.BTN_H).withTooltip(AutomataUiTheme.tr("gui.automata.tasks.select_world_tip")));
        primaryZoneRow.add(GuiButton.of(AutomataUiTheme.tr("gui.automata.tasks.clear"), () -> {
            sendAction.accept("automata:clear_zone", null);
            refreshSnapshot.run();
        }).withVariant(GuiButton.Variant.DANGER), btn -> btn.withSize(52, AutomataUiTheme.BTN_H));
        zoneCard.add(primaryZoneRow);

        GuiPanel quickZoneRow = AutomataUiTheme.row(AutomataUiTheme.ROW_GAP);
        quickZoneRow.add(AutomataUiTheme.flexButton(
                AutomataUiTheme.tr("gui.automata.tasks.pt_a_here"),
                () -> {
                    sendAction.accept("automata:set_pos1_here", null);
                    refreshSnapshot.run();
                },
                GuiButton.Variant.DEFAULT,
                AutomataUiTheme.SMALL_BTN_H));
        quickZoneRow.add(AutomataUiTheme.flexButton(
                AutomataUiTheme.tr("gui.automata.tasks.pt_b_here"),
                () -> {
                    sendAction.accept("automata:set_pos2_here", null);
                    refreshSnapshot.run();
                },
                GuiButton.Variant.DEFAULT,
                AutomataUiTheme.SMALL_BTN_H));
        zoneCard.add(quickZoneRow);
        root.add(zoneCard);

        this.paramsCard = AutomataUiTheme.makeCard(AutomataUiTheme.tr("gui.automata.tasks.job_options"), AutomataUiTheme.ROW_GAP);
        this.radiusBlock = paramsCard.add(GuiPanel.column(3).withHugContent(true).withPercentWidth(1.0F));
        this.radiusLabel = radiusBlock.add(GuiLabel.of(
                AutomataUiTheme.tr("gui.automata.tasks.combat_radius", Math.round(state.radiusState.get())),
                AutomataUiTheme.COLOR_MUTED));
        GuiSliderDouble radiusSlider = radiusBlock.add(GuiSliderDouble.of(
                state.radiusState,
                AutomataUiTheme.COMBAT_RADIUS_MIN,
                AutomataUiTheme.COMBAT_RADIUS_MAX,
                AutomataUiTheme.COMBAT_RADIUS_STEP));
        radiusSlider.withSize(0, AutomataUiTheme.SMALL_BTN_H);
        radiusSlider.bindState(state.radiusState, val -> {
            if (val != null) {
                radiusLabel.setText(AutomataUiTheme.tr("gui.automata.tasks.combat_radius", Math.round(val)));
                if (initialized && !state.isApplyingSnapshot()) {
                    NBTTagCompound data = new NBTTagCompound();
                    data.setDouble("radius", val);
                    sendAction.accept("automata:set_radius", data);
                }
            }
        });

        this.completionBtn = paramsCard.add(GuiButton.of(
                AutomataUiTheme.tr("gui.automata.tasks.on_finish", state.getTaskConfig().getCompletionBehavior().getDisplayName()),
                () -> {
                    sendAction.accept("automata:cycle_completion", null);
                    refreshSnapshot.run();
                }).withVariant(GuiButton.Variant.DEFAULT));
        completionBtn.withSize(120, AutomataUiTheme.BTN_H).withPercentWidth(1.0F)
                .withTooltip(AutomataUiTheme.tr("gui.automata.tasks.on_finish_tip"));
        completionBtn.bindState(state.completionOrdinalState, ord -> {
            TaskCompletionBehavior[] vals = TaskCompletionBehavior.values();
            if (ord != null && ord >= 0 && ord < vals.length) {
                completionBtn.setText(AutomataUiTheme.tr("gui.automata.tasks.on_finish", vals[ord].getDisplayName()));
            }
        });
        root.add(paramsCard);

        this.logisticsCard = AutomataUiTheme.makeCard(AutomataUiTheme.tr("gui.automata.tasks.logistics_chests"), AutomataUiTheme.ROW_GAP);
        this.sourceChestLabel = addChestRow(logisticsCard, AutomataUiTheme.tr("gui.automata.tasks.source"), "source", sendAction, refreshSnapshot);
        this.savingChestLabel = addChestRow(logisticsCard, AutomataUiTheme.tr("gui.automata.tasks.saving"), "saving", sendAction, refreshSnapshot);
        root.add(logisticsCard);

        jobsCard.bindState(state.jobOrdinalState, ord -> syncFromState(state));
        state.addSnapshotListener(() -> syncFromState(state));
        syncFromState(state);
        this.initialized = true;
    }

    private GuiButton createJobButton(
            JobDescriptor job,
            BiConsumer<String, NBTTagCompound> sendAction,
            Runnable refreshSnapshot) {
        GuiButton btn = AutomataUiTheme.flexButton(
                formatJobTitle(job),
                () -> {
                    NBTTagCompound data = new NBTTagCompound();
                    data.setString("jobId", job.getId().toString());
                    sendAction.accept("automata:set_job", data);
                    refreshSnapshot.run();
                },
                GuiButton.Variant.DEFAULT,
                AutomataUiTheme.SMALL_BTN_H);
        btn.withTooltip(AutomataUiTheme.tr(job.getDescriptionKey()));
        jobButtons.put(job.getId(), btn);
        return btn;
    }

    private static GuiLabel addChestRow(
            GuiPanel parent,
            String title,
            String key,
            BiConsumer<String, NBTTagCompound> sendAction,
            Runnable refreshSnapshot) {
        GuiPanel row = AutomataUiTheme.row(AutomataUiTheme.ROW_GAP).withAlignItems(FlexAlign.CENTER);
        GuiLabel label = row.add(GuiLabel.of(title + ": " + AutomataUiTheme.tr("gui.automata.common.unset"), AutomataUiTheme.COLOR_MUTED));
        label.withPercentWidth(-1.0F).withFlex(1.0F, 1.0F);
        row.add(GuiButton.of(AutomataUiTheme.tr("gui.automata.tasks.set_looked"), () -> {
            NBTTagCompound data = new NBTTagCompound();
            data.setString("chest", key);
            sendAction.accept("automata:set_chest", data);
            refreshSnapshot.run();
        }).withVariant(GuiButton.Variant.PRIMARY).withTooltip(AutomataUiTheme.tr("gui.automata.tasks.set_looked_tip")),
                btn -> btn.withSize(72, AutomataUiTheme.SMALL_BTN_H));
        row.add(GuiButton.of(AutomataUiTheme.tr("gui.automata.tasks.clr"), () -> {
            NBTTagCompound data = new NBTTagCompound();
            data.setString("chest", key);
            sendAction.accept("automata:clear_chest", data);
            refreshSnapshot.run();
        }).withVariant(GuiButton.Variant.GHOST).withTooltip(AutomataUiTheme.tr("gui.automata.tasks.clear")),
                btn -> btn.withSize(34, AutomataUiTheme.SMALL_BTN_H));
        parent.add(row);
        return label;
    }

    private void syncFromState(AutomatonGuiState state) {
        AutomatonTaskConfig cfg = state.getTaskConfig();
        Integer ord = state.jobOrdinalState.get();
        JobDescriptor ordDesc = ord != null ? AutomataAPI.getJobRegistry().getByIndex(ord) : null;
        ResourceLocation activeId = ordDesc != null
                ? ordDesc.getId()
                : (cfg.getJobId() != null ? cfg.getJobId() : AutomatonBuiltInJobs.IDLE);
        JobDescriptor desc = AutomataAPI.getJob(activeId);
        for (Map.Entry<ResourceLocation, GuiButton> entry : jobButtons.entrySet()) {
            entry.getValue().setSelected(entry.getKey().equals(activeId));
        }
        jobDescLabel.setText(desc != null ? AutomataUiTheme.tr(desc.getDescriptionKey()) : "");

        boolean usesArea = desc != null && desc.usesArea();
        boolean reqArea = desc != null && desc.requiresArea();
        boolean usesChests = desc != null && desc.usesChests();
        boolean reqSaving = desc != null && desc.requiresSavingChest();
        boolean usesRadius = desc != null && desc.usesCombatRadius();
        boolean hasCompletion = desc != null && desc.hasCompletionBehavior();

        zoneCard.setVisible(usesArea);
        radiusBlock.setVisible(usesRadius);
        completionBtn.setVisible(hasCompletion);
        paramsCard.setVisible(usesRadius || hasCompletion);
        logisticsCard.setVisible(usesChests);

        BlockPos p1 = cfg.getPos1();
        BlockPos p2 = cfg.getPos2();
        boolean missingArea = reqArea && (p1 == null || p2 == null);
        boolean missingSaving = reqSaving && cfg.getSavingChest() == null;
        if (missingArea && missingSaving) {
            requirementWarningLabel.setText(AutomataUiTheme.tr("gui.automata.tasks.warn_missing_both"));
            requirementWarningLabel.setVisible(true);
        } else if (missingArea) {
            requirementWarningLabel.setText(AutomataUiTheme.tr("gui.automata.tasks.warn_missing_zone"));
            requirementWarningLabel.setVisible(true);
        } else if (missingSaving) {
            requirementWarningLabel.setText(AutomataUiTheme.tr("gui.automata.tasks.warn_missing_saving"));
            requirementWarningLabel.setVisible(true);
        } else {
            requirementWarningLabel.setVisible(false);
        }

        zoneSummaryLabel.setText(formatZoneSummary(p1, p2));
        zoneSummaryLabel.setColor(missingArea ? AutomataUiTheme.COLOR_RED : AutomataUiTheme.COLOR_MUTED);
        sourceChestLabel.setText(AutomataUiTheme.tr("gui.automata.tasks.source") + ": " + AutomataUiTheme.formatPos(cfg.getSourceChest()));
        savingChestLabel.setText(AutomataUiTheme.tr("gui.automata.tasks.saving") + ": " + AutomataUiTheme.formatPos(cfg.getSavingChest()));
        savingChestLabel.setColor(missingSaving ? AutomataUiTheme.COLOR_RED : AutomataUiTheme.COLOR_MUTED);
        root.requestLayout();
    }

    private static String formatZoneSummary(BlockPos p1, BlockPos p2) {
        String base = AutomataUiTheme.tr(
                "gui.automata.tasks.zone_ab",
                AutomataUiTheme.formatPos(p1),
                AutomataUiTheme.formatPos(p2));
        if (p1 == null || p2 == null) {
            return base;
        }
        long dx = Math.abs((long) p2.getX() - (long) p1.getX()) + 1L;
        long dy = Math.abs((long) p2.getY() - (long) p1.getY()) + 1L;
        long dz = Math.abs((long) p2.getZ() - (long) p1.getZ()) + 1L;
        return base + " (" + dx + "x" + dy + "x" + dz + " = " + (dx * dy * dz) + ")";
    }

    public GuiScrollPanel getRoot() {
        return root;
    }

    public static String formatJobTitle(JobDescriptor job) {
        return job == null ? AutomataUiTheme.tr("automata.job.automata.idle.name") : AutomataUiTheme.tr(job.getTitleKey());
    }
}
