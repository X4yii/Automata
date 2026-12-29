package com.x4yi.automata.client.gui;

import java.util.List;

import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiMarkdown;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.GuiScrollPanel;

import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.ai.AutomatonTaskConfig;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;

@SideOnly(Side.CLIENT)
public final class TelemetryTabView {

    private final GuiScrollPanel root;
    private final GuiMarkdown markdown;

    public TelemetryTabView(EntityAutomaton bot, AutomatonGuiState state, Runnable refreshSnapshot) {
        this.root = AutomataUiTheme.createTabScroll();

        GuiPanel card = AutomataUiTheme.makeCard(AutomataUiTheme.tr("gui.automata.telemetry.title"), 6);
        this.markdown = card.add(new GuiMarkdown(0, 0, 260, ""), md -> md.withPercentWidth(1.0F));
        card.add(GuiButton.of(AutomataUiTheme.tr("gui.automata.telemetry.refresh"), refreshSnapshot)
                .withVariant(GuiButton.Variant.PRIMARY),
                btn -> btn.withSize(100, AutomataUiTheme.SMALL_BTN_H).withPercentWidth(1.0F));
        root.add(card);

        state.addSnapshotListener(() -> updateTelemetry(bot, state));
        updateTelemetry(bot, state);
    }

    private void updateTelemetry(EntityAutomaton bot, AutomatonGuiState state) {
        AutomatonTaskConfig cfg = state.getTaskConfig();
        int maxThreads = state.getServerMaxPathfindingThreads() > 0
                ? state.getServerMaxPathfindingThreads()
                : AutomataConfig.maxPathfindingThreads;
        String safeChannel = cfg.getSquadChannel().isEmpty()
                ? AutomataUiTheme.tr("gui.automata.common.none")
                : sanitizeInlineCode(cfg.getSquadChannel());

        StringBuilder sb = new StringBuilder();
        sb.append("### ").append(AutomataUiTheme.tr("gui.automata.header.default_name", bot.getEntityId())).append("\n");
        sb.append("- **").append(AutomataUiTheme.tr("gui.automata.telemetry.job")).append(":** `")
                .append(cfg.getJobId()).append("`\n");
        sb.append("- **").append(AutomataUiTheme.tr("gui.automata.telemetry.zone")).append(":** `")
                .append(AutomataUiTheme.formatPos(cfg.getPos1())).append("` -> `")
                .append(AutomataUiTheme.formatPos(cfg.getPos2())).append("`\n");
        sb.append("- **").append(AutomataUiTheme.tr("gui.automata.telemetry.squad")).append(":** `")
                .append(state.getSquadmates().size()).append("` (`").append(safeChannel).append("`)\n");
        sb.append("- **").append(AutomataUiTheme.tr("gui.automata.telemetry.active_path")).append(":** `")
                .append(state.hasPath()).append("`\n");
        sb.append("- **").append(AutomataUiTheme.tr("gui.automata.telemetry.chunk_tickets")).append(":** `")
                .append(state.getChunkTickets()).append("`\n");
        sb.append("- **").append(AutomataUiTheme.tr("gui.automata.telemetry.path_threads")).append(":** `")
                .append(maxThreads).append("`\n");

        List<String> trace = state.getDecisionTrace();
        if (!trace.isEmpty()) {
            sb.append("\n### ").append(AutomataUiTheme.tr("gui.automata.telemetry.decision_trace")).append("\n");
            for (String entry : trace) {
                sb.append("- `").append(sanitizeInlineCode(entry)).append("`\n");
            }
        }
        markdown.setText(sb.toString());
    }

    private static String sanitizeInlineCode(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        return raw.replace('`', '\'').replace('\r', ' ').replace('\n', ' ');
    }

    public GuiScrollPanel getRoot() {
        return root;
    }
}
