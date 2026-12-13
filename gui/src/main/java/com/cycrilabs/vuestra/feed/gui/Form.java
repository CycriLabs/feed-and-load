package com.cycrilabs.vuestra.feed.gui;

import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * Lays out a panel as a form: a row per field, with its label, the field and a hint next to it.
 */
final class Form {
    private final JPanel panel;
    private final boolean growFields;
    private int row;

    private Form(final JPanel panel, final boolean growFields) {
        this.panel = panel;
        this.growFields = growFields;
        panel.setLayout(new GridBagLayout());
    }

    /**
     * @return a form whose fields keep their preferred width, the hints take the rest
     */
    static Form on(final JPanel panel) {
        return new Form(panel, false);
    }

    /**
     * @return a form whose fields take the width the panel has to spare
     */
    static Form withGrowingFields(final JPanel panel) {
        return new Form(panel, true);
    }

    /**
     * @return the label, e.g. for a tooltip
     */
    JLabel row(final String label, final Component field, final Component hint) {
        final JLabel name = new JLabel(label);
        name.setLabelFor(field);
        panel.add(name, constraints(0, 0, GridBagConstraints.NONE));
        panel.add(field, constraints(1, growFields ? 1 : 0, GridBagConstraints.HORIZONTAL));
        panel.add(hint, constraints(2, growFields ? 0 : 1, GridBagConstraints.NONE));
        row++;
        return name;
    }

    /**
     * Adds a row whose component takes the place of the field and its hint, with the label at its
     * top, e.g. for a nested form.
     */
    void wideRow(final String label, final Component component) {
        final GridBagConstraints labelConstraints = constraints(0, 0, GridBagConstraints.NONE);
        labelConstraints.anchor = GridBagConstraints.FIRST_LINE_START;
        panel.add(new JLabel(label), labelConstraints);
        final GridBagConstraints componentConstraints =
                constraints(1, 1, GridBagConstraints.HORIZONTAL);
        componentConstraints.gridwidth = 2;
        panel.add(component, componentConstraints);
        row++;
    }

    /**
     * Adds a row of a single component, e.g. a message instead of the fields.
     */
    void line(final Component component) {
        final GridBagConstraints constraints = constraints(0, 0, GridBagConstraints.NONE);
        constraints.gridwidth = 3;
        panel.add(component, constraints);
        row++;
    }

    /**
     * @return an empty hint, for a text that is set later
     */
    static JLabel hint() {
        return hint("");
    }

    static JLabel hint(final String text) {
        final JLabel hint = new JLabel(text);
        hint.setEnabled(false);
        return hint;
    }

    private GridBagConstraints constraints(final int x, final double weightx, final int fill) {
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = x;
        constraints.gridy = row;
        constraints.weightx = weightx;
        constraints.fill = fill;
        constraints.anchor = GridBagConstraints.LINE_START;
        constraints.insets = new Insets(3, 0, 3, 8);
        return constraints;
    }
}
