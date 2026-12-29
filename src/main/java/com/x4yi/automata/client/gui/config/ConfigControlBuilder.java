package com.x4yi.automata.client.gui.config;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiDropdown;
import com.x4yi.x4ui.client.gui.component.GuiLabel;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.component.GuiScrollPanel;
import com.x4yi.x4ui.client.gui.component.GuiTextInput;
import com.x4yi.x4ui.client.gui.component.GuiToggle;
import com.x4yi.x4ui.client.gui.component.layout.FlexAlign;
import com.x4yi.x4ui.client.gui.component.slider.GuiSliderDouble;
import com.x4yi.x4ui.client.gui.component.slider.GuiSliderInt;
import com.x4yi.x4ui.common.State;

import net.minecraftforge.fml.client.config.ConfigGuiType;
import net.minecraftforge.fml.client.config.IConfigElement;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.client.gui.AutomataUiTheme;

@SideOnly(Side.CLIENT)
final class ConfigControlBuilder {

    private ConfigControlBuilder() {}

    static void addScalarControl(
            GuiPanel row,
            ConfigEntryModel entry,
            GuiLabel statusLabel,
            BiConsumer<GuiLabel, ConfigEntryModel> onStatusUpdate) {
        IConfigElement element = entry.getElement();
        ConfigGuiType type = entry.getType();
        if (type == ConfigGuiType.BOOLEAN) {
            State<Boolean> state = new State<>((Boolean) entry.getDraftValue());
            row.add(GuiLabel.of(trFallback("gui.automata.config.enabled", "Enabled:"), AutomataUiTheme.COLOR_MUTED));
            row.add(GuiPanel.spacer());
            GuiToggle toggle = row.add(new GuiToggle(0, 0, 52, AutomataUiTheme.BTN_H, "", state));
            toggle.bindState(state, val -> {
                entry.setDraftValue(val);
                onStatusUpdate.accept(statusLabel, entry);
            });
            return;
        }
        if (type == ConfigGuiType.INTEGER) {
            int min = element.getMinValue() != null ? Integer.parseInt(element.getMinValue().toString()) : 0;
            int max = element.getMaxValue() != null ? Integer.parseInt(element.getMaxValue().toString()) : 2000;
            State<Integer> state = new State<>((Integer) entry.getDraftValue());
            GuiLabel valLabel = GuiLabel.of(String.valueOf(state.get()), AutomataUiTheme.COLOR_ACCENT);
            GuiSliderInt slider = row.add(GuiSliderInt.of(state, min, max, 1),
                    s -> s.withPercentWidth(-1.0F).withSize(0, AutomataUiTheme.SMALL_BTN_H).withFlex(1.0F, 1.0F).withMinWidth(40));
            slider.bindState(state, val -> {
                if (val != null) {
                    entry.setDraftValue(val);
                    valLabel.setText(String.valueOf(val));
                    onStatusUpdate.accept(statusLabel, entry);
                }
            });
            row.add(valLabel);
            return;
        }
        if (type == ConfigGuiType.DOUBLE) {
            double min = element.getMinValue() != null ? Double.parseDouble(element.getMinValue().toString()) : 0.0D;
            double max = element.getMaxValue() != null ? Double.parseDouble(element.getMaxValue().toString()) : 2.0D;
            State<Double> state = new State<>((Double) entry.getDraftValue());
            GuiLabel valLabel = GuiLabel.of(String.format(Locale.ROOT, "%.2f", state.get()), AutomataUiTheme.COLOR_ACCENT);
            GuiSliderDouble slider = row.add(GuiSliderDouble.of(state, min, max, 0.01D),
                    s -> s.withPercentWidth(-1.0F).withSize(0, AutomataUiTheme.SMALL_BTN_H).withFlex(1.0F, 1.0F).withMinWidth(40));
            slider.bindState(state, val -> {
                if (val != null) {
                    entry.setDraftValue(val);
                    valLabel.setText(String.format(Locale.ROOT, "%.2f", val));
                    onStatusUpdate.accept(statusLabel, entry);
                }
            });
            row.add(valLabel);
            return;
        }
        String[] valid = element.getValidValues();
        if (valid != null && valid.length > 0) {
            State<String> state = new State<>(String.valueOf(entry.getDraftValue()));
            GuiDropdown<String> dropdown = row.add(GuiDropdown.of(state, Arrays.asList(valid)),
                    dd -> dd.withSize(140, AutomataUiTheme.BTN_H).withPercentWidth(1.0F));
            dropdown.bindState(state, val -> {
                entry.setDraftValue(val);
                onStatusUpdate.accept(statusLabel, entry);
            });
            return;
        }
        State<String> state = new State<>(String.valueOf(entry.getDraftValue()));
        row.add(GuiTextInput.of(state), input -> {
            input.withSize(140, AutomataUiTheme.BTN_H).withPercentWidth(1.0F);
            input.setOnTextChanged(val -> {
                entry.setDraftValue(val);
                onStatusUpdate.accept(statusLabel, entry);
            });
        });
    }

    @SuppressWarnings("unchecked")
    static void addListEditor(GuiPanel container, ConfigEntryModel entry, Runnable onListChanged) {
        List<String> list = (List<String>) entry.getDraftValue();
        State<String> newItemState = new State<>("");
        GuiPanel addRow = container.add(GuiPanel.row(AutomataUiTheme.ROW_GAP)
                .withHugContent(false)
                .withPercentWidth(1.0F)
                .withAlignItems(FlexAlign.CENTER));
        addRow.withSize(0, AutomataUiTheme.BTN_H);

        addRow.add(GuiTextInput.of(newItemState),
                input -> input.withPercentWidth(-1.0F).withSize(0, AutomataUiTheme.SMALL_BTN_H).withFlex(1.0F, 1.0F).withMinWidth(40));
        addRow.add(GuiButton.of("+", () -> {
            String candidate = newItemState.get().trim();
            if (!candidate.isEmpty() && !list.contains(candidate)) {
                list.add(candidate);
                newItemState.set("");
                onListChanged.run();
            }
        }), btn -> btn.withSize(24, AutomataUiTheme.SMALL_BTN_H));

        GuiScrollPanel itemsScroll = container.add(GuiScrollPanel.vertical(68, 2).withContentPadding(2));
        itemsScroll.withPercentWidth(-1.0F).withFlex(1.0F, 1.0F).withMinHeight(40);
        GuiPanel itemsCol = itemsScroll.add(GuiPanel.column(2).withHugContent(true).withPercentWidth(1.0F));
        for (int i = 0; i < list.size(); i++) {
            int idx = i;
            GuiPanel itemRow = itemsCol.add(GuiPanel.row(AutomataUiTheme.ROW_GAP)
                    .withHugContent(false)
                    .withPercentWidth(1.0F)
                    .withAlignItems(FlexAlign.CENTER));
            itemRow.withSize(0, AutomataUiTheme.SMALL_BTN_H);
            itemRow.add(new ConfigMarqueeWidgets.MarqueeLabel(0, 14, "• " + list.get(i), AutomataUiTheme.COLOR_MUTED),
                    lbl -> lbl.withFlex(1.0F, 1.0F).withMinWidth(40));
            itemRow.add(GuiButton.of("x", () -> {
                list.remove(idx);
                onListChanged.run();
            }), btn -> btn.withSize(AutomataUiTheme.BTN_H, 14));
        }
    }

    private static String trFallback(String key, String fallback) {
        return net.minecraft.client.resources.I18n.hasKey(key)
                ? net.minecraft.client.resources.I18n.format(key)
                : fallback;
    }
}
