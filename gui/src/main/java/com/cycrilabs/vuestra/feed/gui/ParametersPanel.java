package com.cycrilabs.vuestra.feed.gui;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;

import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioParameter;

/**
 * Text fields for the parameters of the selected scenario. Values are kept per scenario, so
 * switching back and forth does not lose them.
 */
final class ParametersPanel extends JPanel {
    private final Map<String, String> remembered = new HashMap<>();
    private final Map<String, JTextField> fields = new LinkedHashMap<>();
    private Scenario scenario;

    ParametersPanel() {
        super(new GridBagLayout());
    }

    void show(final Scenario newScenario) {
        rememberValues();
        scenario = newScenario;
        removeAll();
        fields.clear();

        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(2, 0, 2, 8);
        constraints.anchor = GridBagConstraints.LINE_START;
        constraints.gridy = 0;
        if (newScenario.parameters().isEmpty()) {
            add(new JLabel("This scenario has no parameters."), constraints);
        }
        for (final ScenarioParameter parameter : newScenario.parameters()) {
            final JTextField field = new JTextField(
                    remembered.getOrDefault(key(parameter), valueOrEmpty(parameter.defaultValue())),
                    28);
            field.setToolTipText(parameter.description());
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

    /**
     * @return the non-blank values entered, by parameter name
     */
    Map<String, String> values() {
        final Map<String, String> values = new LinkedHashMap<>();
        fields.forEach((name, field) -> {
            if (!field.getText().isBlank()) {
                values.put(name, field.getText().strip());
            }
        });
        return values;
    }

    @Override
    public void setEnabled(final boolean enabled) {
        super.setEnabled(enabled);
        fields.values().forEach(field -> field.setEnabled(enabled));
    }

    private void rememberValues() {
        if (scenario == null) {
            return;
        }
        for (final ScenarioParameter parameter : scenario.parameters()) {
            final JTextField field = fields.get(parameter.name());
            if (field != null) {
                remembered.put(key(parameter), field.getText());
            }
        }
    }

    private String key(final ScenarioParameter parameter) {
        return scenario.id() + "." + parameter.name();
    }

    private static JLabel hint(final String text) {
        final JLabel hint = new JLabel(text);
        hint.setEnabled(false);
        return hint;
    }

    private static String valueOrEmpty(final String value) {
        return value == null ? "" : value;
    }
}
