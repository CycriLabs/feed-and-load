package com.cycrilabs.vuestra.feed.gui;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioParameter;

/**
 * Text fields for the parameters of a scenario. The values are kept per scenario in a map that
 * several panels can share, so switching scenarios or tabs does not lose them.
 */
final class ParametersPanel extends JPanel {
    /**
     * What a field shows of a parameter; the fields are only rebuilt when it changes.
     */
    private record Shown(String name, String description, boolean required, String defaultValue) {
        static Shown of(final ScenarioParameter parameter) {
            return new Shown(parameter.name(), parameter.description(), parameter.required(),
                    parameter.defaultValue());
        }
    }

    private final Map<String, String> values;
    private final Map<String, JTextField> fields = new LinkedHashMap<>();
    private String scenarioId;
    private List<Shown> shown = List.of();

    /**
     * @param values
     *         the entered values by scenario id and parameter name, see {@link #key}
     */
    ParametersPanel(final Map<String, String> values) {
        super(new GridBagLayout());
        this.values = values;
    }

    void show(final Scenario scenario) {
        final List<Shown> parameters = scenario.parameters().stream().map(Shown::of).toList();
        if (scenario.id().equals(scenarioId) && parameters.equals(shown)) {
            refreshValues();
            return;
        }
        scenarioId = scenario.id();
        shown = parameters;
        removeAll();
        fields.clear();

        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(2, 0, 2, 8);
        constraints.anchor = GridBagConstraints.LINE_START;
        constraints.gridy = 0;
        if (scenario.parameters().isEmpty()) {
            add(new JLabel("This scenario has no parameters."), constraints);
        }
        for (final ScenarioParameter parameter : scenario.parameters()) {
            final JTextField field = new JTextField(value(scenario.id(), parameter), 28);
            field.setToolTipText(parameter.description());
            final String key = key(scenario.id(), parameter.name());
            field.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(final DocumentEvent e) {
                    values.put(key, field.getText());
                }

                @Override
                public void removeUpdate(final DocumentEvent e) {
                    values.put(key, field.getText());
                }

                @Override
                public void changedUpdate(final DocumentEvent e) {
                    values.put(key, field.getText());
                }
            });
            fields.put(parameter.name(), field);

            constraints.gridx = 0;
            constraints.weightx = 0;
            constraints.fill = GridBagConstraints.NONE;
            final JLabel label = new JLabel(parameter.name() + (parameter.required() ? " *" : ""));
            label.setLabelFor(field);
            label.setToolTipText(parameter.description());
            add(label, constraints);

            constraints.gridx = 1;
            constraints.weightx = 1;
            constraints.fill = GridBagConstraints.HORIZONTAL;
            add(field, constraints);

            constraints.gridx = 2;
            constraints.weightx = 0;
            constraints.fill = GridBagConstraints.NONE;
            add(hint(parameter.description()), constraints);
            constraints.gridy++;
        }
        revalidate();
        repaint();
    }

    boolean shows(final String id) {
        return id.equals(scenarioId);
    }

    /**
     * Shows a message instead of fields, e.g. while the scenario cannot be read.
     */
    void showMessage(final String message) {
        scenarioId = null;
        shown = List.of();
        removeAll();
        fields.clear();
        add(new JLabel(message));
        revalidate();
        repaint();
    }

    /**
     * @return the non-blank values entered for the scenario by parameter name, also if it is
     *         not the one shown
     */
    Map<String, String> valuesFor(final Scenario scenario) {
        final Map<String, String> entered = new LinkedHashMap<>();
        for (final ScenarioParameter parameter : scenario.parameters()) {
            final String value = value(scenario.id(), parameter);
            if (!value.isBlank()) {
                entered.put(parameter.name(), value.strip());
            }
        }
        return entered;
    }

    @Override
    public void setEnabled(final boolean enabled) {
        super.setEnabled(enabled);
        fields.values().forEach(field -> field.setEnabled(enabled));
    }

    /**
     * Takes over values another panel entered for the same scenario.
     */
    private void refreshValues() {
        fields.forEach((name, field) -> {
            final String value = values.get(key(scenarioId, name));
            if (value != null && !value.equals(field.getText())) {
                field.setText(value);
            }
        });
    }

    private String value(final String id, final ScenarioParameter parameter) {
        return values.getOrDefault(key(id, parameter.name()),
                parameter.defaultValue() == null ? "" : parameter.defaultValue());
    }

    private static String key(final String scenarioId, final String parameterName) {
        return scenarioId + "." + parameterName;
    }

    private static JLabel hint(final String text) {
        final JLabel hint = new JLabel(text);
        hint.setEnabled(false);
        return hint;
    }
}
