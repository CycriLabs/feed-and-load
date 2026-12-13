package com.cycrilabs.vuestra.feed.gui;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListModel;
import javax.swing.DefaultListSelectionModel;

import org.junit.jupiter.api.Test;

import com.cycrilabs.vuestra.feed.gui.GroupHeadings.Heading;

class GroupHeadingsTest {
    private static final Map<String, String> GROUPS =
            Map.of("x", "a", "y", "a", "z", "b", "u", "");
    // 0: a, 1: x, 2: y, 3: b, 4: z, 5: Ungrouped, 6: u
    private static final List<Object> ROWS =
            GroupHeadings.rows(List.of("x", "y", "z", "u"), GROUPS::get);

    @Test
    void putsAHeadingBeforeEachGroup() {
        assertThat(ROWS).containsExactly(new Heading("a"), "x", "y", new Heading("b"), "z",
                new Heading(""), "u");
        assertThat(new Heading("").label()).isEqualTo("Ungrouped");
    }

    @Test
    void hasNoHeadingsWithoutGroups() {
        assertThat(GroupHeadings.rows(List.of("u", "v"), item -> "")).containsExactly("u", "v");
    }

    @Test
    void listSelectionSkipsHeadings() {
        final DefaultListModel<Object> model = new DefaultListModel<>();
        model.addAll(ROWS);
        final DefaultListSelectionModel selection = GroupHeadings.selectionModel(model);

        // Clicking a heading selects the first item of its group
        selection.setSelectionInterval(0, 0);
        assertThat(selection.getLeadSelectionIndex()).isEqualTo(1);
        selection.setSelectionInterval(5, 5);
        assertThat(selection.getLeadSelectionIndex()).isEqualTo(6);
        selection.setSelectionInterval(3, 3);
        assertThat(selection.getLeadSelectionIndex()).isEqualTo(4);

        // The arrow keys move over headings, up into the group above
        selection.setSelectionInterval(3, 3);
        assertThat(selection.getLeadSelectionIndex()).isEqualTo(2);
        selection.setSelectionInterval(3, 3);
        assertThat(selection.getLeadSelectionIndex()).isEqualTo(4);

        // Up from the first item stays there
        selection.setSelectionInterval(1, 1);
        selection.setSelectionInterval(0, 0);
        assertThat(selection.getLeadSelectionIndex()).isEqualTo(1);
    }

    @Test
    void comboBoxSelectionSkipsHeadings() {
        final DefaultComboBoxModel<Object> model = GroupHeadings.comboBoxModel();
        model.addAll(ROWS);

        // Adding the first row would select it, but it is a heading
        assertThat(model.getSelectedItem()).isNull();

        model.setSelectedItem(new Heading("b"));
        assertThat(model.getSelectedItem()).isEqualTo("z");
        model.setSelectedItem(new Heading("b"));
        assertThat(model.getSelectedItem()).isEqualTo("y");
        model.setSelectedItem("u");
        assertThat(model.getSelectedItem()).isEqualTo("u");
    }
}
