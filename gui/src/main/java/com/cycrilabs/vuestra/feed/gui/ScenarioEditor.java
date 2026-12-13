package com.cycrilabs.vuestra.feed.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.io.File;
import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;

import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.cycrilabs.vuestra.feed.core.http.ApiClient;
import com.cycrilabs.vuestra.feed.core.run.ScenarioSession;
import com.cycrilabs.vuestra.feed.core.scenario.Catalog;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioRepository;

/**
 * Lists the scenarios and edits their {@code .http} files. Saving a bundled scenario creates a
 * file that replaces it; deleting that file brings the bundled one back.
 */
final class ScenarioEditor extends JPanel {
    /**
     * What the editor needs from the window around it.
     */
    interface Host {
        /**
         * The scenario files changed; the scenario with the id should be selected for runs.
         */
        void scenariosChanged(String id);

        /**
         * @return the login to the environment of the run tab, empty if the user cancelled it
         * @throws IllegalArgumentException
         *         if the environment is invalid
         */
        Optional<LoginSessions.Login> login();
    }

    /**
     * A row of the list: a valid scenario, or a file that could not be read.
     */
    private record Entry(String id, Scenario scenario, Catalog.Problem problem) {
        String label() {
            if (problem != null) {
                return id + "  ⚠ invalid";
            }
            return scenario.isBundled() ? id + "  (bundled)" : id;
        }
    }

    private static final String NEW_SCENARIO = """
            # @description What the scenario creates
            # @param example-id uuid An example parameter

            ### The request sent for every record
            # @let firstName = {{$random.name.firstName}}
            POST /business/command/…
            Content-Type: application/json

            {
              "data": {
                "firstName": "{{firstName}}"
              },
              "metadata": {}
            }
            """;
    private static final int PARSE_DELAY_MILLIS = 500;

    private final ScenarioRepository repository;
    private final Host host;
    private final Executor edt;

    private final DefaultListModel<Entry> entries = new DefaultListModel<>();
    private final JList<Entry> list = new JList<>(entries);
    private final JTextArea source = new JTextArea(24, 80);
    private final JTextArea status = new JTextArea(3, 80);
    private final JLabel title = new JLabel(" ");
    private final JButton save = new JButton("Save");
    private final JButton delete = new JButton("Delete");
    private final JButton export = new JButton("Export…");
    private final JButton preview = new JButton("Preview");
    private final ParametersPanel parameters;
    // Parses the file a moment after typing stopped, to show the parameters it declares
    private final Timer parseTimer = new Timer(PARSE_DELAY_MILLIS, event -> showParameters());

    private String editingId;
    private boolean dirty;
    private boolean loading;

    ScenarioEditor(final ScenarioRepository repository, final Host host,
            final ParametersPanel parameters, final Executor edt) {
        super(new BorderLayout(0, 8));
        this.repository = repository;
        this.host = host;
        this.parameters = parameters;
        this.edt = edt;
        parseTimer.setRepeats(false);

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(final JList<?> list, final Object value,
                    final int index, final boolean selected, final boolean focused) {
                return super.getListCellRendererComponent(list,
                        value instanceof final Entry entry ? entry.label() : value, index,
                        selected, focused);
            }
        });
        list.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && !loading) {
                open(list.getSelectedValue());
            }
        });

        source.setFont(new Font(Font.MONOSPACED, Font.PLAIN, source.getFont().getSize()));
        source.setTabSize(2);
        source.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                changed();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                changed();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                changed();
            }
        });
        status.setEditable(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        status.setOpaque(false);
        status.setFont(new Font(Font.MONOSPACED, Font.PLAIN, status.getFont().getSize()));

        final JButton create = new JButton("New…");
        final JButton importFile = new JButton("Import…");
        create.addActionListener(e -> create());
        importFile.addActionListener(e -> importFile());
        export.addActionListener(e -> export());
        save.addActionListener(e -> save());
        delete.addActionListener(e -> delete());
        preview.addActionListener(e -> preview());
        preview.setToolTipText("Fills in one request with the parameters below and the "
                + "environment of the run tab, to look at and send; setup requests are sent");

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        List.of(create, importFile, export, save, delete, preview).forEach(buttons::add);

        final JPanel editor = new JPanel(new BorderLayout(0, 6));
        editor.add(title, BorderLayout.NORTH);
        editor.add(new JScrollPane(source), BorderLayout.CENTER);
        parameters.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("Parameters for the preview"),
                BorderFactory.createEmptyBorder(2, 6, 2, 6)));
        final JPanel bottom = new JPanel(new BorderLayout(0, 6));
        bottom.add(parameters, BorderLayout.NORTH);
        bottom.add(status, BorderLayout.SOUTH);
        editor.add(bottom, BorderLayout.SOUTH);

        final JScrollPane listScroller = new JScrollPane(list);
        listScroller.setPreferredSize(new Dimension(200, 0));
        listScroller.setMinimumSize(new Dimension(100, 0));
        // Otherwise the minimum width of the parameter fields and text areas pushes the divider
        // into the list when the window shrinks, and keeps it from being dragged
        editor.setMinimumSize(new Dimension(200, 0));
        final JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, true, listScroller,
                editor);
        // Window size changes go to the editor; the list keeps the width it was dragged to
        split.setResizeWeight(0);
        split.setBorder(BorderFactory.createEmptyBorder());

        add(buttons, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        reload(null);
    }

    /**
     * Reads the scenario files again, e.g. after they were changed with another editor.
     */
    void reload(final String selectId) {
        final Catalog catalog = repository.load();
        final List<Entry> loaded = new ArrayList<>();
        catalog.scenarios().forEach(scenario -> loaded.add(new Entry(scenario.id(), scenario, null)));
        catalog.problems().forEach(problem -> loaded.add(new Entry(problem.id(), null, problem)));
        loaded.sort((a, b) -> a.id().compareTo(b.id()));

        loading = true;
        try {
            entries.clear();
            loaded.forEach(entries::addElement);
        } finally {
            loading = false;
        }
        final String id = selectId != null ? selectId : editingId;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id().equals(id)) {
                list.setSelectedIndex(i);
                return;
            }
        }
        if (!entries.isEmpty() && editingId == null) {
            list.setSelectedIndex(0);
        }
    }

    private void open(final Entry entry) {
        if (entry == null || entry.id().equals(editingId)) {
            return;
        }
        if (!confirmDiscard()) {
            reselectEditing();
            return;
        }
        final String text;
        try {
            text = entry.scenario() != null ? entry.scenario().source()
                    : Files.readString(repository.file(entry.id()));
        } catch (final IOException e) {
            showError("Cannot read " + repository.file(entry.id()) + ": " + e.getMessage());
            return;
        }
        edit(entry.id(), text, false);
        if (entry.problem() != null) {
            showError(entry.problem().message());
        } else {
            showInfo(entry.scenario().isBundled()
                    ? "Bundled scenario. Saving it creates " + repository.file(entry.id())
                    + ", which replaces it."
                    : "File " + entry.scenario().origin());
        }
    }

    private void edit(final String id, final String text, final boolean modified) {
        editingId = id;
        loading = true;
        try {
            source.setText(text);
            source.setCaretPosition(0);
        } finally {
            loading = false;
        }
        dirty = modified;
        updateState();
        parseTimer.stop();
        showParameters();
    }

    /**
     * Shows the parameters the file declares. While it is invalid, the last ones stay.
     */
    private void showParameters() {
        if (editingId == null) {
            return;
        }
        try {
            parameters.show(Scenario.parse(editingId, "editor", source.getText()));
        } catch (final IllegalArgumentException e) {
            if (!parameters.shows(editingId)) {
                parameters.showMessage("The parameters show up once the file is valid.");
            }
        }
    }

    private void create() {
        if (!confirmDiscard()) {
            return;
        }
        final String id = JOptionPane.showInputDialog(this,
                "Id of the new scenario, e.g. contracts:", "New scenario",
                JOptionPane.QUESTION_MESSAGE);
        if (id == null || id.isBlank()) {
            return;
        }
        if (entryIndex(id.strip()) >= 0) {
            JOptionPane.showMessageDialog(this, "Scenario '%s' exists already.".formatted(id),
                    "New scenario", JOptionPane.WARNING_MESSAGE);
            return;
        }
        list.clearSelection();
        edit(id.strip(), NEW_SCENARIO, true);
        showInfo("New scenario, not saved yet. It will be saved as " + repository.file(id.strip()));
    }

    private void importFile() {
        if (!confirmDiscard()) {
            return;
        }
        final JFileChooser chooser = chooser();
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        final Path file = chooser.getSelectedFile().toPath();
        final String id = Scenario.idOf(file);
        if (repository.exists(id) && JOptionPane.showConfirmDialog(this,
                "Replace the scenario file %s?".formatted(repository.file(id)), "Import",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        try {
            repository.importFile(file);
        } catch (final IllegalArgumentException | IOException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Cannot import",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        dirty = false;
        editingId = null;
        reload(id);
        host.scenariosChanged(id);
    }

    private void export() {
        final JFileChooser chooser = chooser();
        chooser.setSelectedFile(new File(editingId + ScenarioRepository.EXTENSION));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        try {
            Files.writeString(chooser.getSelectedFile().toPath(), source.getText());
            showInfo("Exported to " + chooser.getSelectedFile().getAbsolutePath());
        } catch (final IOException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Cannot export",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void save() {
        try {
            repository.save(editingId, source.getText());
        } catch (final IllegalArgumentException e) {
            showError(e.getMessage());
            return;
        } catch (final IOException e) {
            showError("Cannot save " + repository.file(editingId) + ": " + e.getMessage());
            return;
        }
        dirty = false;
        final String id = editingId;
        editingId = null;
        reload(id);
        showInfo("Saved to " + repository.file(id));
        host.scenariosChanged(id);
    }

    private void delete() {
        if (JOptionPane.showConfirmDialog(this, "Delete %s?%s".formatted(repository.file(editingId),
                        repository.isBundled(editingId) ? "\nThe bundled scenario comes back." : ""),
                "Delete", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        try {
            repository.delete(editingId);
        } catch (final IllegalArgumentException | IOException e) {
            showError(e.getMessage());
            return;
        }
        final String id = editingId;
        dirty = false;
        editingId = null;
        reload(id);
        host.scenariosChanged(null);
    }

    private void preview() {
        final Scenario scenario;
        final Map<String, String> values;
        try {
            scenario = Scenario.parse(editingId, "editor", source.getText());
            parameters.show(scenario);
            values = scenario.resolveParameters(parameters.valuesFor(scenario));
        } catch (final IllegalArgumentException e) {
            showError(e.getMessage());
            return;
        }
        final LoginSessions.Login login;
        try {
            final Optional<LoginSessions.Login> chosen = host.login();
            if (chosen.isEmpty()) {
                showInfo("Preview cancelled.");
                return;
            }
            login = chosen.get();
        } catch (final IllegalArgumentException e) {
            showError(e.getMessage());
            return;
        }
        final Environment environment = login.environment();
        final HttpClient httpClient =
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        final ApiClient apiClient =
                new ApiClient(httpClient, environment, login.tokenProvider());
        preview.setEnabled(false);
        showInfo("Filling in a request for %s…".formatted(environment.name()));
        CompletableFuture.supplyAsync(() -> {
            try {
                return ScenarioSession.open(scenario, values, apiClient).next(0);
            } catch (final IOException e) {
                throw new IllegalStateException(e.getMessage(), e);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted", e);
            }
        }, Thread.ofVirtual()::start).whenCompleteAsync((request, error) -> {
            preview.setEnabled(true);
            if (error != null) {
                final Throwable cause = error.getCause() == null ? error : error.getCause();
                showError(cause.getMessage());
                return;
            }
            showInfo("Preview of a request for " + environment.name());
            new RequestDialog(this, "Preview of %s on %s".formatted(scenario.id(),
                    environment.name()), request, apiClient, source.getFont(), edt)
                    .setVisible(true);
        }, edt);
    }

    private void changed() {
        if (loading) {
            return;
        }
        parseTimer.restart();
        if (!dirty) {
            dirty = true;
            updateState();
        }
    }

    private void updateState() {
        title.setText(editingId == null ? " "
                : editingId + ScenarioRepository.EXTENSION + (dirty ? "  (modified)" : ""));
        final boolean editing = editingId != null;
        parameters.setVisible(editing);
        source.setEnabled(editing);
        save.setEnabled(editing && dirty);
        export.setEnabled(editing);
        preview.setEnabled(editing);
        delete.setEnabled(editing && repository.exists(editingId));
    }

    private boolean confirmDiscard() {
        return !dirty || JOptionPane.showConfirmDialog(this,
                "Discard the changes to %s?".formatted(editingId), "Unsaved changes",
                JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION;
    }

    private void reselectEditing() {
        loading = true;
        try {
            final int index = entryIndex(editingId);
            if (index >= 0) {
                list.setSelectedIndex(index);
            } else {
                list.clearSelection();
            }
        } finally {
            loading = false;
        }
    }

    private int entryIndex(final String id) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    private void showInfo(final String message) {
        status.setForeground(list.getForeground());
        status.setText(message);
    }

    private void showError(final String message) {
        status.setForeground(new Color(0xB0, 0x20, 0x20));
        status.setText(message);
    }

    private static JFileChooser chooser() {
        final JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("HTTP requests (*.http)", "http"));
        return chooser;
    }
}
