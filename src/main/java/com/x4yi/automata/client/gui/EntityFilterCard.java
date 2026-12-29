package com.x4yi.automata.client.gui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;

import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiLabel;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.GuiTextInput;
import com.x4yi.x4ui.client.gui.component.GuiVirtualList;
import com.x4yi.x4ui.client.gui.input.KeyCodes;

import net.minecraft.entity.EntityList;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.api.AutomataAPI;
import com.x4yi.automata.api.JobDescriptor;

@SideOnly(Side.CLIENT)
final class EntityFilterCard {

    private static final int LIST_HEIGHT = 96;
    private static final int ITEM_HEIGHT = 20;

    private final AutomatonGuiState state;
    private final GuiPanel card;
    private final GuiTextInput searchInput;
    private final GuiButton modeButton;
    private final GuiLabel countLabel;
    private final GuiVirtualList<EntityFilterEntry> virtualList;
    private final List<CachedEntity> allEntities;

    EntityFilterCard(
            AutomatonGuiState state,
            BiConsumer<String, NBTTagCompound> sendAction,
            Runnable refreshSnapshot) {
        this.state = state;
        this.allEntities = buildEntityCache();
        this.card = AutomataUiTheme.makeCard(AutomataUiTheme.tr("gui.automata.filter.title"), AutomataUiTheme.ROW_GAP);

        GuiPanel searchRow = AutomataUiTheme.row(AutomataUiTheme.ROW_GAP);
        this.searchInput = searchRow.add(new GuiTextInput(0, 0, 0, AutomataUiTheme.BTN_H), input -> {
            input.withPercentWidth(-1.0F).withFlex(1.0F, 1.0F).withMinWidth(48);
            input.setPlaceholder(AutomataUiTheme.tr("gui.automata.filter.search_placeholder"));
            input.setSubmitKey(KeyCodes.ENTER);
            input.setOnTextChanged(q -> rebuildList());
        });

        this.modeButton = searchRow.add(GuiButton.of(formatMode(Boolean.TRUE.equals(state.whitelistState.get())), () -> {
            sendAction.accept("automata:toggle_whitelist", null);
            refreshSnapshot.run();
        }).withVariant(GuiButton.Variant.PRIMARY));
        modeButton.withSize(72, AutomataUiTheme.BTN_H)
                .withTooltip(AutomataUiTheme.tr("gui.automata.filter.mode_tip"));
        modeButton.bindState(state.whitelistState, wl -> modeButton.setText(formatMode(Boolean.TRUE.equals(wl))));

        searchRow.add(GuiButton.of(AutomataUiTheme.tr("gui.automata.tasks.clear"), () -> {
            sendAction.accept("automata:clear_filters", null);
            refreshSnapshot.run();
        }).withVariant(GuiButton.Variant.DANGER), btn -> btn.withSize(42, AutomataUiTheme.BTN_H));
        card.add(searchRow);

        this.countLabel = card.add(GuiLabel.of("", AutomataUiTheme.COLOR_MUTED));
        this.virtualList = card.add(GuiVirtualList.of(
                LIST_HEIGHT,
                ITEM_HEIGHT,
                entry -> GuiButton.of("", () -> {}).withSize(0, AutomataUiTheme.BTN_H).withPercentWidth(1.0F),
                (comp, entry) -> {
                    GuiButton btn = (GuiButton) comp;
                    btn.setText((entry.selected ? "[x] " : "[ ] ") + entry.displayName);
                    btn.setSelected(entry.selected);
                    btn.withTooltip(entry.id);
                    btn.setOnClick(() -> {
                        NBTTagCompound data = new NBTTagCompound();
                        data.setString("entityId", entry.id);
                        sendAction.accept("automata:toggle_filter_entity", data);
                        refreshSnapshot.run();
                    });
                }));
    }

    GuiPanel getCard() {
        return card;
    }

    void syncFromState() {
        Integer ord = state.jobOrdinalState.get();
        JobDescriptor desc = ord != null
                ? AutomataAPI.getJobRegistry().getByIndex(ord)
                : AutomataAPI.getJob(state.getTaskConfig().getJobId());
        boolean combatJob = desc != null && desc.isCombat();
        card.setVisible(combatJob);
        if (combatJob) {
            rebuildList();
        }
    }

    private void rebuildList() {
        String query = searchInput.getText().trim().toLowerCase(Locale.ROOT);
        Set<String> active = state.getTaskConfig().getEntityFilterIds();
        countLabel.setText(AutomataUiTheme.tr("gui.automata.filter.active_count", active.size()));

        List<EntityFilterEntry> matched = new ArrayList<>();
        for (CachedEntity ce : allEntities) {
            if (query.isEmpty() || ce.lowerId.contains(query) || ce.lowerName.contains(query)) {
                matched.add(new EntityFilterEntry(ce.id, ce.displayName, active.contains(ce.id)));
            }
        }
        matched.sort(Comparator.comparing((EntityFilterEntry e) -> !e.selected).thenComparing(e -> e.lowerName));
        virtualList.setItems(matched);
    }

    private static List<CachedEntity> buildEntityCache() {
        List<CachedEntity> out = new ArrayList<>();
        for (ResourceLocation rl : EntityList.getEntityNameList()) {
            String id = rl.toString();
            String transName = EntityList.getTranslationName(rl);
            String display = transName != null && !transName.isEmpty()
                    ? AutomataUiTheme.tr("entity." + transName + ".name")
                    : id;
            if (display.startsWith("entity.") && display.endsWith(".name")) {
                display = id;
            }
            out.add(new CachedEntity(id, display));
        }
        return out;
    }

    private static String formatMode(boolean whitelist) {
        return AutomataUiTheme.tr(whitelist ? "gui.automata.filter.whitelist" : "gui.automata.filter.blacklist");
    }

    private static final class CachedEntity {
        final String id;
        final String displayName;
        final String lowerId;
        final String lowerName;

        CachedEntity(String id, String displayName) {
            this.id = id;
            this.displayName = displayName;
            this.lowerId = id.toLowerCase(Locale.ROOT);
            this.lowerName = displayName.toLowerCase(Locale.ROOT);
        }
    }

    static final class EntityFilterEntry {
        final String id;
        final String displayName;
        final String lowerName;
        final boolean selected;

        EntityFilterEntry(String id, String displayName, boolean selected) {
            this.id = id;
            this.displayName = displayName;
            this.lowerName = displayName.toLowerCase(Locale.ROOT);
            this.selected = selected;
        }
    }
}
