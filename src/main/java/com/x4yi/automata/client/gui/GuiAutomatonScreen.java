package com.x4yi.automata.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.x4yi.x4ui.client.gui.base.GuiBaseContainer;
import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiComponent;
import com.x4yi.x4ui.client.gui.component.GuiLabel;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.GuiProgressBar;
import com.x4yi.x4ui.client.gui.component.layout.DockSide;
import com.x4yi.x4ui.client.gui.component.layout.FlexAlign;
import com.x4yi.x4ui.client.gui.component.layout.FlexDirection;
import com.x4yi.x4ui.client.gui.utils.Insets;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.gui.ContainerAutomaton;

@SideOnly(Side.CLIENT)
public class GuiAutomatonScreen extends GuiBaseContainer {

    private static final String[] TAB_KEYS = {
        "gui.automata.tab.overview",
        "gui.automata.tab.tasks",
        "gui.automata.tab.squad",
        "gui.automata.tab.telemetry"
    };

    private final ContainerAutomaton container;
    private final EntityAutomaton bot;
    private final AutomatonGuiState state;

    private final List<GuiButton> navButtons = new ArrayList<>();
    private final List<GuiComponent> tabViews = new ArrayList<>();
    private OverviewTabView overviewTab;

    private GuiPanel window;
    private GuiLabel titleLabel;
    private GuiLabel statusBadge;
    private GuiLabel errorBanner;
    private GuiProgressBar healthBar;
    private GuiProgressBar hungerBar;
    private GuiProgressBar loadBar;
    private int activeTabIndex = 0;
    private boolean screenOpen;

    public GuiAutomatonScreen(ContainerAutomaton container) {
        super(container);
        this.container = container;
        this.bot = container.getBot();
        this.state = new AutomatonGuiState(bot);
        this.xSize = AutomataUiTheme.MAX_WINDOW_W;
        this.ySize = AutomataUiTheme.MAX_WINDOW_H;
        setAnimateOpen(false);
    }

    @Override
    protected void initComponents() {
        screenOpen = true;
        navButtons.clear();
        tabViews.clear();
        state.clearSnapshotListeners();

        window = createCenteredWindow(AutomataUiTheme.MAX_WINDOW_W, AutomataUiTheme.MAX_WINDOW_H)
                .withFlexDirection(FlexDirection.VERTICAL)
                .withAlignItems(FlexAlign.STRETCH)
                .withGap(6)
                .withPadding(8)
                .withBackgroundColor(AutomataUiTheme.COLOR_BG)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(6);

        window.add(buildHeaderBar());

        this.errorBanner = window.add(GuiLabel.of("", AutomataUiTheme.COLOR_RED), lbl -> {
            lbl.withPercentWidth(1.0F);
            lbl.setVisible(false);
        });

        GuiPanel bodyRow = window.add(GuiPanel.row(8)
                .withHugContent(false)
                .withPercentWidth(-1.0F)
                .withAlignItems(FlexAlign.STRETCH));
        bodyRow.withFlex(1.0F, 1.0F).withMinHeight(110);

        bodyRow.add(buildSidebar());

        GuiPanel contentHost = bodyRow.add(GuiPanel.column(0)
                .withHugContent(false)
                .withPercentWidth(-1.0F)
                .withPadding(0)
                .withBackgroundColor(AutomataUiTheme.COLOR_SURFACE)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(4));
        contentHost.withFlex(1.0F, 1.0F);

        this.overviewTab = new OverviewTabView(
                this, container, bot, state, this::sendActionToServer, this::refreshSnapshot, this::syncAttachedBackpackDrawer);
        TasksLogisticsTabView tasksTab = new TasksLogisticsTabView(
                bot, state, this::sendActionToServer, this::refreshSnapshot);
        BehaviorSquadTabView squadTab = new BehaviorSquadTabView(
                state, this::sendActionToServer, this::refreshSnapshot);
        TelemetryTabView telemetryTab = new TelemetryTabView(
                bot, state, this::refreshSnapshot);

        registerTab(contentHost, overviewTab.getRoot());
        registerTab(contentHost, tasksTab.getRoot());
        registerTab(contentHost, squadTab.getRoot());
        registerTab(contentHost, telemetryTab.getRoot());

        attachSidePanel(DockSide.RIGHT, overviewTab.getBackpackDrawer(), 24, 0);

        state.bindProperties(container);
        window.bindState(state.healthState, v -> updateHeaderBars());
        window.bindState(state.maxHealthState, v -> updateHeaderBars());
        window.bindState(state.hungerState, v -> updateHeaderBars());
        window.bindState(state.loadState, v -> updateHeaderBars());
        window.bindState(state.jobOrdinalState, v -> updateHeaderStatus());
        window.bindState(state.downedState, v -> updateHeaderStatus());
        state.addSnapshotListener(() -> {
            updateHeaderStatus();
            updateHeaderBars();
        });

        selectTab(activeTabIndex);
        updateHeaderStatus();
        updateHeaderBars();
        refreshSnapshot();
    }

    @Override
    public void onGuiClosed() {
        screenOpen = false;
        state.clearSnapshotListeners();
        super.onGuiClosed();
    }

    @Override
    protected void onScreenTick() {
        if (overviewTab != null && activeTabIndex == 0) {
            overviewTab.pollLiveBackpackSlot();
        }
    }

    @Override
    protected void onScreenResize(int newWidth, int newHeight) {
        if (overviewTab != null) {
            overviewTab.syncBackpackUi();
            syncAttachedBackpackDrawer();
        }
    }

    private void syncAttachedBackpackDrawer() {
        if (overviewTab == null) {
            return;
        }
        GuiPanel drawer = overviewTab.getBackpackDrawer();
        boolean showDrawer = activeTabIndex == 0 && drawer.isVisible();
        if (!showDrawer && drawer.isVisible()) {
            drawer.setVisible(false);
        }
        requestSidePanelLayout();
        layoutSidePanelsAndSync();
        if (showDrawer) {
            overviewTab.syncDrawerGridBounds();
            layoutSidePanelsAndSync();
        } else {
            overviewTab.hideBackpackSlots();
        }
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

        this.titleLabel = header.add(GuiLabel.of(
                AutomataUiTheme.tr("gui.automata.header.default_name", bot.getEntityId()),
                AutomataUiTheme.COLOR_TEXT));
        this.statusBadge = header.add(GuiLabel.of(
                "[" + AutomataUiTheme.tr("automata.job.automata.idle.name").toUpperCase(Locale.ROOT) + "]",
                AutomataUiTheme.COLOR_ACCENT));
        header.add(GuiPanel.spacer());

        this.healthBar = header.add(AutomataUiTheme.makeStatBar(
                AutomataUiTheme.STAT_BAR_W, AutomataUiTheme.STAT_BAR_H,
                AutomataUiTheme.tr("gui.automata.stat.hp"), AutomataUiTheme.COLOR_GREEN),
                bar -> bar.withFlexShrink(1.0F).withMinWidth(36));
        this.hungerBar = header.add(AutomataUiTheme.makeStatBar(
                AutomataUiTheme.STAT_BAR_W, AutomataUiTheme.STAT_BAR_H,
                AutomataUiTheme.tr("gui.automata.stat.food"), AutomataUiTheme.COLOR_AMBER),
                bar -> bar.withFlexShrink(1.0F).withMinWidth(36));
        this.loadBar = header.add(AutomataUiTheme.makeStatBar(
                AutomataUiTheme.STAT_BAR_LOAD_W, AutomataUiTheme.STAT_BAR_H,
                AutomataUiTheme.tr("gui.automata.stat.bag"), AutomataUiTheme.COLOR_ACCENT),
                bar -> bar.withFlexShrink(1.0F).withMinWidth(34));
        return header;
    }

    private GuiPanel buildSidebar() {
        GuiPanel sidebar = GuiPanel.column(AutomataUiTheme.ROW_GAP)
                .withHugContent(false)
                .withPercentWidth(0.24F)
                .withPadding(6)
                .withBackgroundColor(AutomataUiTheme.COLOR_SURFACE)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(4)
                .withAlignItems(FlexAlign.CENTER);
        sidebar.withMinWidth(74);

        GuiPanel previewBox = sidebar.add(GuiPanel.column(2)
                .withHugContent(true)
                .withPercentWidth(1.0F)
                .withPadding(4)
                .withBackgroundColor(AutomataUiTheme.COLOR_TRACK)
                .withBorder(1, AutomataUiTheme.COLOR_BORDER)
                .withCornerRadius(3)
                .withAlignItems(FlexAlign.CENTER));

        previewBox.add(new AutomatonPreviewRender(bot, 58), preview -> {
            preview.withPercentWidth(1.0F);
            preview.setScale(24.0F)
                    .setTranslation(0.0F, 22.0F, 0.0F)
                    .setEnableEntityAnimations(false)
                    .setLookAtCursor(true)
                    .setAllowDragRotation(true);
        });

        for (int i = 0; i < TAB_KEYS.length; i++) {
            final int tabIdx = i;
            String tabLabel = AutomataUiTheme.tr(TAB_KEYS[i]);
            GuiButton navBtn = sidebar.add(
                    GuiButton.of(tabLabel, () -> selectTab(tabIdx))
                            .withVariant(GuiButton.Variant.GHOST)
                            .withTooltip(tabLabel),
                    btn -> btn.withSize(64, AutomataUiTheme.BTN_H).withPercentWidth(1.0F));
            navButtons.add(navBtn);
        }
        return sidebar;
    }

    private void registerTab(GuiPanel host, GuiComponent view) {
        view.withPercentSize(1.0F, 1.0F);
        tabViews.add(view);
        host.add(view);
    }

    private void selectTab(int index) {
        if (index < 0 || index >= tabViews.size()) {
            return;
        }
        this.activeTabIndex = index;
        for (int i = 0; i < tabViews.size(); i++) {
            tabViews.get(i).setVisible(i == index);
        }
        for (int i = 0; i < navButtons.size(); i++) {
            navButtons.get(i).setSelected(i == index);
        }
        if (overviewTab != null) {
            if (index == 0) {
                overviewTab.syncBackpackUi();
            } else {
                overviewTab.getBackpackDrawer().setVisible(false);
                syncAttachedBackpackDrawer();
            }
        }
        if (window != null) {
            window.requestLayout();
        }
    }

    private void updateHeaderBars() {
        if (healthBar == null) {
            return;
        }
        float hp = state.healthState.get();
        float maxHp = Math.max(1.0F, state.maxHealthState.get());
        float food = state.hungerState.get();
        float load = state.loadState.get();
        int loadPct = Math.round(load * 100.0F);

        healthBar.setProgress(hp / maxHp);
        healthBar.withOverlayText(String.format(Locale.ROOT, "%s %.0f/%.0f", AutomataUiTheme.tr("gui.automata.stat.hp"), hp, maxHp));
        healthBar.withTooltip(AutomataUiTheme.tr("gui.automata.stat.hp_tip", Math.round(hp), Math.round(maxHp)));

        hungerBar.setProgress(food / AutomataUiTheme.MAX_FOOD_VALUE);
        hungerBar.withOverlayText(String.format(Locale.ROOT, "%s %.0f", AutomataUiTheme.tr("gui.automata.stat.food"), food));
        hungerBar.withTooltip(AutomataUiTheme.tr("gui.automata.stat.food_tip", Math.round(food), (int) AutomataUiTheme.MAX_FOOD_VALUE));

        loadBar.setProgress(load);
        loadBar.withOverlayText(AutomataUiTheme.tr("gui.automata.stat.bag") + " " + loadPct + "%");
        loadBar.withTooltip(AutomataUiTheme.tr("gui.automata.stat.bag_tip", loadPct));
    }

    private void updateHeaderStatus() {
        if (statusBadge == null) {
            return;
        }
        if (titleLabel != null) {
            String customName = state.getAutomatonName();
            titleLabel.setText(customName == null || customName.isEmpty()
                    ? AutomataUiTheme.tr("gui.automata.header.default_name", bot.getEntityId())
                    : customName + " (#" + bot.getEntityId() + ")");
        }
        boolean downed = Boolean.TRUE.equals(state.downedState.get());
        Integer ord = state.jobOrdinalState.get();
        String jobTitle = TasksLogisticsTabView.formatJobTitle(
                ord != null ? AutomataAPI.getJobRegistry().getByIndex(ord) : AutomataAPI.getJob(state.getTaskConfig().getJobId()));
        if (downed) {
            statusBadge.setText("[" + AutomataUiTheme.tr("gui.automata.status.downed") + "]");
            statusBadge.setColor(AutomataUiTheme.COLOR_RED);
        } else {
            statusBadge.setText("[" + jobTitle.toUpperCase(Locale.ROOT) + "]");
            statusBadge.setColor(AutomataUiTheme.COLOR_ACCENT);
        }
        List<String> trace = state.getDecisionTrace();
        statusBadge.withTooltip(trace.isEmpty() ? jobTitle : trace.get(0));
    }

    private void refreshSnapshot() {
        NBTTagCompound params = new NBTTagCompound();
        params.setInteger("entityId", bot.getEntityId());
        request("automata:get_snapshot", params, result -> {
            if (!screenOpen) {
                return;
            }
            if (result.isOk() && result.getData() != null) {
                if (errorBanner != null && errorBanner.isVisible()) {
                    errorBanner.setVisible(false);
                    if (window != null) {
                        window.requestLayout();
                    }
                }
                state.applySnapshot(result.getData());
            } else if (errorBanner != null) {
                String msg = result.getErrorMessage();
                errorBanner.setText(msg != null && !msg.isEmpty() ? msg : AutomataUiTheme.tr("gui.automata.error.rpc_failed"));
                errorBanner.setVisible(true);
                if (window != null) {
                    window.requestLayout();
                }
            }
        });
    }
}
