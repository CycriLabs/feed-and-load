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
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;

import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.cycrilabs.vuestra.feed.core.http.ApiClient;
import com.cycrilabs.vuestra.feed.core.run.Calls;
import com.cycrilabs.vuestra.feed.core.run.ScenarioSession;
import com.cycrilabs.vuestra.feed.core.scenario.Catalog;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioRepository;

/**
 * Lists the scenarios and edits their {@code .http} files.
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
         * @return the environment of the run tab, which the preview starts with
         * @throws IllegalArgumentException
         *         if none is selected
         */
        String selectedEnvironment();

        /**
         * @return the names of the valid environments
         */
        List<String> environmentNames();

        /**
         * @param parent
         *         the window to ask for the password over
         * @return the login to the environment, empty if the user cancelled it
         * @throws IllegalArgumentException
         *         if the environment is unknown or invalid
         */
        Optional<LoginSessions.Login> login(Component parent, String environment);
    }

    /**
     * A row of the list below the heading of its group: a valid scenario, or a file that could
     * not be read.
     */
    private record Entry(String id, String group, Scenario scenario, Catalog.Problem problem) {
        String label() {
            return problem != null ? id + "  ⚠ invalid" : id;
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

    private ScenarioRepository repository;
    private final Host host;
    private final Executor edt;

    // Entries under group headings, see GroupHeadings
    private final DefaultListModel<Object> entries = new DefaultListModel<>();
    private final JList<Object> list = new JList<>(entries);
    private final JTextArea source = new JTextArea(24, 80);
    private final JTextArea status = new JTextArea(3, 80);
    private final JLabel title = new JLabel(" ");
    private final JButton save = new JButton("Save");
    private final JButton delete = new JButton("Delete");
    private final JButton move = new JButton("Move…");
    private final JButton export = new JButton("Export…");
    private final JButton preview = new JButton("Preview");
    private final ParametersPanel parameters;
    // Parses the file a moment after typing stopped, to show the parameters it declares
    private final Timer parseTimer = new Timer(PARSE_DELAY_MILLIS, event -> showParameters());

    private String editingId;
    private String editingGroup;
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

        list.setSelectionModel(GroupHeadings.selectionModel(entries));
        list.setCellRenderer(GroupHeadings.renderer(value -> ((Entry) value).label()));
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
        move.addActionListener(e -> move());
        move.setToolTipText("Moves the scenario file to another group, i.e. folder");
        preview.addActionListener(e -> preview());
        preview.setToolTipText("Fills in one request with the parameters below, in the "
                + "environment of the run tab or another one, to look at and send; setup "
                + "requests are sent");

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        List.of(create, importFile, export, save, move, delete, preview).forEach(buttons::add);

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
     * Shows the scenario files of another workspace. Unsaved changes are dropped: ask with
     * {@link #confirmDiscard()} first.
     */
    void use(final ScenarioRepository scenarios) {
        repository = scenarios;
        editingId = null;
        editingGroup = null;
        dirty = false;
        loading = true;
        try {
            source.setText("");
        } finally {
            loading = false;
        }
        parseTimer.stop();
        showInfo("Files in " + scenarios.directory().toAbsolutePath());
        reload(null);
        updateState();
    }

    /**
     * Reads the scenario files again, e.g. after they were changed with another editor.
     */
    void reload(final String selectId) {
        final Catalog catalog = repository.load();
        final List<Entry> loaded = new ArrayList<>();
        catalog.scenarios().forEach(scenario -> loaded.add(
                new Entry(scenario.id(), catalog.group(scenario), scenario, null)));
        catalog.problems().forEach(problem -> loaded.add(
                new Entry(problem.id(), problem.group(), null, problem)));
        // Like the catalog: by group, the ungrouped last, then by id
        loaded.sort(Comparator.comparing(
                        (Entry entry) -> entry.group().equals(ScenarioRepository.UNGROUPED))
                .thenComparing(Entry::group)
                .thenComparing(Entry::id));

        loading = true;
        try {
            entries.clear();
            entries.addAll(GroupHeadings.rows(loaded, Entry::group));
        } finally {
            loading = false;
        }
        final int index = entryIndex(selectId != null ? selectId : editingId, editingGroup);
        if (index >= 0) {
            list.setSelectedIndex(index);
        } else if (!loaded.isEmpty() && editingId == null) {
            list.setSelectedValue(loaded.getFirst(), true);
        }
    }

    private void open(final Object selected) {
        if (!(selected instanceof final Entry entry)
                || entry.id().equals(editingId) && entry.group().equals(editingGroup)) {
            return;
        }
        if (!confirmDiscard()) {
            reselectEditing();
            return;
        }
        final String text;
        try {
            text = entry.scenario() != null ? entry.scenario().source()
                    : Files.readString(Path.of(entry.problem().origin()));
        } catch (final IOException e) {
            showError("Cannot read " + entry.problem().origin() + ": " + e.getMessage());
            return;
        }
        edit(entry.id(), entry.group(), text, false);
        if (entry.problem() != null) {
            showError(entry.problem().message());
        } else {
            showInfo("File " + entry.scenario().origin());
        }
    }

    private void edit(final String id, final String group, final String text,
            final boolean modified) {
        editingId = id;
        editingGroup = group;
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
        final JTextField idField = new JTextField(24);
        final JComboBox<String> groupField = groupChooser(currentGroup());
        final JPanel panel = new JPanel();
        final Form form = Form.on(panel);
        form.row("Id", idField, Form.hint("e.g. contracts"));
        form.row("Group", groupField, Form.hint("empty for none; a new one is created"));
        if (JOptionPane.showConfirmDialog(this, panel, "New scenario",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION
                || idField.getText().isBlank()) {
            return;
        }
        final String id = idField.getText().strip();
        final String group = chosenGroup(groupField);
        final Path file;
        try {
            file = repository.file(id, group);
        } catch (final IllegalArgumentException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "New scenario",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (repository.exists(id)) {
            JOptionPane.showMessageDialog(this, "Scenario '%s' exists already.".formatted(id),
                    "New scenario", JOptionPane.WARNING_MESSAGE);
            return;
        }
        list.clearSelection();
        edit(id, group, NEW_SCENARIO, true);
        showInfo("New scenario, not saved yet. It will be saved as " + file);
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
        final String group;
        try {
            if (repository.exists(id)) {
                // Replaces the file where it is
                if (JOptionPane.showConfirmDialog(this,
                        "Replace the scenario file %s?".formatted(repository.file(id)), "Import",
                        JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
                    return;
                }
                group = repository.group(id);
            } else {
                final JComboBox<String> groupField = groupChooser(currentGroup());
                final JPanel panel = new JPanel();
                Form.on(panel).row("Group", groupField,
                        Form.hint("empty for none; a new one is created"));
                if (JOptionPane.showConfirmDialog(this, panel, "Import " + id,
                        JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                        != JOptionPane.OK_OPTION) {
                    return;
                }
                group = chosenGroup(groupField);
            }
            repository.importFile(file, group);
        } catch (final IllegalArgumentException | IOException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Cannot import",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        dirty = false;
        editingId = null;
        editingGroup = group;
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
            repository.save(editingId, editingGroup, source.getText());
        } catch (final IllegalArgumentException e) {
            showError(e.getMessage());
            return;
        } catch (final IOException e) {
            showError("Cannot save " + repository.file(editingId, editingGroup) + ": "
                    + e.getMessage());
            return;
        }
        dirty = false;
        final String id = editingId;
        editingId = null;
        reload(id);
        showInfo("Saved to " + repository.file(id, editingGroup));
        host.scenariosChanged(id);
    }

    private void delete() {
        if (JOptionPane.showConfirmDialog(this,
                "Delete %s?".formatted(repository.file(editingId, editingGroup)), "Delete",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        try {
            repository.delete(editingId, editingGroup);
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
        final String environment;
        try {
            scenario = Scenario.parse(editingId, "editor", source.getText());
            parameters.show(scenario);
            if (scenario.isPlaybook()) {
                showError("'%s' is a playbook: it has no request for records to preview"
                        .formatted(scenario.id()));
                return;
            }
            values = scenario.resolveParameters(parameters.valuesFor(scenario));
            environment = host.selectedEnvironment();
        } catch (final IllegalArgumentException e) {
            showError(e.getMessage());
            return;
        }
        final RequestDialog.Opener opener =
                (parent, name) -> openRequests(parent, scenario, values, name);
        preview.setEnabled(false);
        showInfo("Filling in a request for %s…".formatted(environment));
        opener.open(this, environment).whenCompleteAsync((opened, error) -> {
            preview.setEnabled(true);
            final Throwable failure = error instanceof CompletionException
                    && error.getCause() != null ? error.getCause() : error;
            if (failure instanceof CancellationException) {
                showInfo("Preview cancelled.");
                return;
            }
            if (failure != null) {
                showError(failure.getMessage());
                return;
            }
            final RequestDialog dialog;
            try {
                dialog = new RequestDialog(this, scenario.id(), host.environmentNames(), opened,
                        opener, source.getFont(), edt);
            } catch (final RuntimeException e) {
                showError(e.getMessage());
                return;
            }
            showInfo("Preview of a request for " + environment + skipped(opened));
            dialog.setVisible(true);
        }, edt);
    }

    private static String skipped(final RequestDialog.Requests opened) {
        return opened.skippedCalls().isEmpty() ? "" : "; not run: " + opened.skippedCalls()
                .stream()
                .map(call -> "the call of '%s' in line %d".formatted(call.scenario(), call.line()))
                .collect(Collectors.joining(", "));
    }

    /**
     * Logs in to the environment, here, and sends the setup requests of the scenario, in the
     * background. Calls of other scenarios are not run, as they create data.
     */
    private CompletableFuture<RequestDialog.Requests> openRequests(final Component parent,
            final Scenario scenario, final Map<String, String> values, final String name) {
        final LoginSessions.Login login;
        try {
            final Optional<LoginSessions.Login> chosen = host.login(parent, name);
            if (chosen.isEmpty()) {
                return CompletableFuture.failedFuture(new CancellationException("Cancelled"));
            }
            login = chosen.get();
        } catch (final IllegalArgumentException e) {
            return CompletableFuture.failedFuture(e);
        }
        final Environment environment = login.environment();
        final HttpClient httpClient =
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        final ApiClient apiClient =
                new ApiClient(httpClient, environment, login.tokenProvider());
        return CompletableFuture.supplyAsync(() -> {
            try {
                final ScenarioSession session =
                        ScenarioSession.open(scenario, values, apiClient, Calls.SKIP);
                return new RequestDialog.Requests(environment.name(), session::next, apiClient,
                        session.skippedCalls());
            } catch (final IOException e) {
                throw new IllegalStateException(e.getMessage(), e);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted", e);
            }
        }, Thread.ofVirtual()::start);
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
                : (editingGroup.equals(ScenarioRepository.UNGROUPED) ? "" : editingGroup + " / ")
                        + editingId + ScenarioRepository.EXTENSION
                        + (dirty ? "  (modified)" : ""));
        final boolean editing = editingId != null;
        parameters.setVisible(editing);
        source.setEnabled(editing);
        save.setEnabled(editing && dirty);
        export.setEnabled(editing);
        preview.setEnabled(editing);
        final boolean saved = editing && Files.exists(repository.file(editingId, editingGroup));
        delete.setEnabled(saved);
        move.setEnabled(saved);
    }

    /**
     * @return whether there are no unsaved changes, or the user agreed to drop them
     */
    boolean confirmDiscard() {
        return !dirty || JOptionPane.showConfirmDialog(this,
                "Discard the changes to %s?".formatted(editingId), "Unsaved changes",
                JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION;
    }

    private void reselectEditing() {
        loading = true;
        try {
            final int index = entryIndex(editingId, editingGroup);
            if (index >= 0) {
                list.setSelectedIndex(index);
            } else {
                list.clearSelection();
            }
        } finally {
            loading = false;
        }
    }

    /**
     * @return the index of the scenario's entry, preferably in the group, since a scenario in
     *         several groups has several
     */
    private int entryIndex(final String id, final String group) {
        int found = -1;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i) instanceof final Entry entry && entry.id().equals(id)) {
                if (entry.group().equals(group)) {
                    return i;
                }
                if (found < 0) {
                    found = i;
                }
            }
        }
        return found;
    }

    private void move() {
        final JComboBox<String> groupField = groupChooser(editingGroup);
        final JPanel panel = new JPanel();
        Form.on(panel).row("Group", groupField, Form.hint("empty for none; a new one is created"));
        if (JOptionPane.showConfirmDialog(this, panel, "Move " + editingId,
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        final String group = chosenGroup(groupField);
        if (group.equals(editingGroup)) {
            return;
        }
        try {
            repository.move(editingId, editingGroup, group);
        } catch (final IllegalArgumentException | IOException e) {
            showError(e.getMessage());
            return;
        }
        // Unsaved changes stay in the editor and are saved to the new place
        editingGroup = group;
        reload(editingId);
        updateState();
        showInfo("Moved to " + repository.file(editingId, group));
        host.scenariosChanged(editingId);
    }

    /**
     * @return the group to offer for a new scenario: the one of the scenario being edited
     */
    private String currentGroup() {
        return editingGroup == null ? ScenarioRepository.UNGROUPED : editingGroup;
    }

    /**
     * An editable list of the groups, so a new one can be typed in; empty for none.
     */
    private JComboBox<String> groupChooser(final String selected) {
        final List<String> groups = new ArrayList<>();
        groups.add(ScenarioRepository.UNGROUPED);
        groups.addAll(repository.groups());
        final JComboBox<String> chooser = new JComboBox<>(groups.toArray(String[]::new));
        chooser.setEditable(true);
        chooser.setSelectedItem(selected);
        return chooser;
    }

    private static String chosenGroup(final JComboBox<String> chooser) {
        // The text typed last, also if the editor has not committed it yet
        final Object item = chooser.getEditor().getItem();
        return item == null ? ScenarioRepository.UNGROUPED : item.toString().strip();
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
