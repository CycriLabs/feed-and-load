package com.cycrilabs.vuestra.feed.gui;

import java.awt.Component;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntPredicate;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListSelectionModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.ListModel;
import javax.swing.ListSelectionModel;

import com.cycrilabs.vuestra.feed.core.scenario.ScenarioRepository;

/**
 * Group headings between the items of a list or a combo box. The headings cannot be selected:
 * selecting one selects the first item of its group instead, or, when moving up with the
 * keyboard, the last item of the group above.
 */
final class GroupHeadings {
    /**
     * A row of a list or combo box that names the group of the items below it.
     */
    record Heading(String group) {
        String label() {
            return group.equals(ScenarioRepository.UNGROUPED) ? "Ungrouped" : group;
        }
    }

    private GroupHeadings() {
    }

    /**
     * @param items
     *         ordered by group
     * @return the items with a heading before each group; without headings if no item has a
     *         group
     */
    static <T> List<Object> rows(final List<T> items, final Function<T, String> group) {
        if (items.stream().map(group).allMatch(ScenarioRepository.UNGROUPED::equals)) {
            return List.copyOf(items);
        }
        final List<Object> rows = new ArrayList<>();
        String current = null;
        for (final T item : items) {
            if (!group.apply(item).equals(current)) {
                current = group.apply(item);
                rows.add(new Heading(current));
            }
            rows.add(item);
        }
        return rows;
    }

    /**
     * A selection model for a single selection that skips the headings of the list's model.
     */
    static DefaultListSelectionModel selectionModel(final ListModel<?> model) {
        final DefaultListSelectionModel selection = new DefaultListSelectionModel() {
            @Override
            public void setSelectionInterval(final int index0, final int index1) {
                final int index = skip(index1, getLeadSelectionIndex(), model.getSize(),
                        i -> model.getElementAt(i) instanceof Heading);
                if (index >= 0) {
                    super.setSelectionInterval(index, index);
                }
            }

            @Override
            public void addSelectionInterval(final int index0, final int index1) {
                setSelectionInterval(index0, index1);
            }
        };
        selection.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        return selection;
    }

    /**
     * A combo box model that skips headings when they are selected.
     */
    static DefaultComboBoxModel<Object> comboBoxModel() {
        return new DefaultComboBoxModel<>() {
            @Override
            public void setSelectedItem(final Object item) {
                if (!(item instanceof Heading)) {
                    super.setSelectedItem(item);
                    return;
                }
                final int index = skip(getIndexOf(item), getIndexOf(getSelectedItem()), getSize(),
                        i -> getElementAt(i) instanceof Heading);
                if (index >= 0) {
                    super.setSelectedItem(getElementAt(index));
                }
            }
        };
    }

    /**
     * Shows headings in bold and not as selected, and indents the items below headings.
     *
     * @param label
     *         the text of an item
     */
    static DefaultListCellRenderer renderer(final Function<Object, String> label) {
        return new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(final JList<?> list, final Object value,
                    final int index, final boolean selected, final boolean focused) {
                if (value instanceof final Heading heading) {
                    final JLabel component = (JLabel) super.getListCellRendererComponent(list,
                            heading.label(), index, false, false);
                    component.setFont(component.getFont().deriveFont(Font.BOLD));
                    return component;
                }
                final JLabel component = (JLabel) super.getListCellRendererComponent(list,
                        value == null ? null : label.apply(value), index, selected, focused);
                // Index -1 is the selected item shown in a combo box itself
                if (index >= 0 && list.getModel().getSize() > 0
                        && list.getModel().getElementAt(0) instanceof Heading) {
                    component.setBorder(BorderFactory.createCompoundBorder(component.getBorder(),
                            BorderFactory.createEmptyBorder(0, 12, 0, 0)));
                }
                return component;
            }
        };
    }

    /**
     * @return the index to select instead of a heading, or -1 to keep the selection
     */
    private static int skip(final int index, final int current, final int size,
            final IntPredicate heading) {
        if (index < 0 || index >= size || !heading.test(index)) {
            return index;
        }
        // Moving up by one, as with the arrow key, goes on up; anything else goes down into the
        // group of the heading
        final int step = index == current - 1 ? -1 : 1;
        for (int i = index + step; i >= 0 && i < size; i += step) {
            if (!heading.test(i)) {
                return i;
            }
        }
        return -1;
    }
}
