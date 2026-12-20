package com.cycrilabs.vuestra.feed.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.prefs.Preferences;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.Timer;
import javax.swing.filechooser.FileNameExtensionFilter;

import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.eclipse.microprofile.config.ConfigProvider;

import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.cycrilabs.vuestra.feed.core.config.EnvironmentRepository;
import com.cycrilabs.vuestra.feed.core.config.FeedConfig;
import com.cycrilabs.vuestra.feed.core.report.ReportFormatter;
import com.cycrilabs.vuestra.feed.core.report.ReportWriter;
import com.cycrilabs.vuestra.feed.core.report.RunReport;
import com.cycrilabs.vuestra.feed.core.run.FeedRunner;
import com.cycrilabs.vuestra.feed.core.run.Progress;
import com.cycrilabs.vuestra.feed.core.run.RequestResult;
import com.cycrilabs.vuestra.feed.core.run.RunHandle;
import com.cycrilabs.vuestra.feed.core.run.RunListener;
import com.cycrilabs.vuestra.feed.core.run.RunRequest;
import com.cycrilabs.vuestra.feed.core.scenario.Catalog;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioRepository;

import io.quarkiverse.desktop.awt.DesktopStartupEvent;
import io.quarkiverse.desktop.awt.EdtExecutor;

@Singleton
public class MainWindow extends JFrame {
    private static final int LOGGED_FAILURES = 50;
    private static final String RECORDS_HINT = "number of records to create";
    private static final int PROGRESS_REFRESH_MILLIS = 100;
    private static final DateTimeFormatter REPORT_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    // Ordinal of META-INF/microprofile-config.properties, which has the default feed.workspace
    private static final int DEFAULTS_ORDINAL = 100;

    @Inject
    FeedConfig config;

    @Inject
    EdtExecutor edt;

    private final FeedRunner runner = new FeedRunner();

    private final JComboBox<String> environments = new JComboBox<>();
    private final JLabel environmentDetails = Form.hint();
    // Scenarios under group headings, see GroupHeadings
    private final DefaultComboBoxModel<Object> scenarioRows = GroupHeadings.comboBoxModel();
    private final JComboBox<Object> scenarios = new JComboBox<>(scenarioRows);
    private final JLabel scenarioDescription = Form.hint();
    private final JSpinner count = new JSpinner(new SpinnerNumberModel(100, 1, 1_000_000, 10));
    private final JLabel countHint = Form.hint(RECORDS_HINT);
    private final JSpinner concurrency = new JSpinner(new SpinnerNumberModel(10, 1, 500, 1));
    private final JSpinner rate = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 10_000.0, 1.0));
    // Shared with the scenario editor, which previews with the same values
    private final Map<String, String> parameterValues = new HashMap<>();
    private final ParametersPanel parameters = new ParametersPanel(parameterValues);
    private final JButton start = new JButton("Start");
    private final JButton cancel = new JButton("Cancel");
    private final JButton saveReport = new JButton("Save report…");
    private final JProgressBar progressBar = new JProgressBar(0, 1000);
    private final JTextArea log = new JTextArea(14, 80);
    private final Timer progressTimer = new Timer(PROGRESS_REFRESH_MILLIS, event -> showProgress());

    private final JMenuItem openWorkspace = new JMenuItem("Open workspace…");
    private final Workspaces workspaces =
            new Workspaces(Preferences.userNodeForPackage(MainWindow.class));

    private final AtomicReference<Progress> latestProgress = new AtomicReference<>();
    private Path workspace;
    private ScenarioRepository repository;
    private EnvironmentRepository environmentRepository;
    private ScenarioEditor editor;
    private EnvironmentEditor environmentEditor;
    private LoginSessions sessions;
    private RunHandle running;
    private RunReport lastReport;
    private boolean reloadingScenarios;
    private boolean reloadingEnvironments;
    private final Set<String> reportedProblems = new HashSet<>();

    void open(@Observes final DesktopStartupEvent event) {
        setTitle("Feed and Load");
        AppIcon.apply(this);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent e) {
                if (running != null) {
                    running.cancel();
                }
            }
        });

        workspace = workspaces.initial(Path.of(config.workspace()).toAbsolutePath().normalize(),
                isWorkspaceConfigured());
        repository = config.scenarioRepository(workspace);
        environmentRepository = config.environmentRepository(workspace);
        sessions = new LoginSessions(edt, this::append);

        final JPanel run = new JPanel(new BorderLayout(0, 8));
        run.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        run.add(form(), BorderLayout.NORTH);
        run.add(output(), BorderLayout.CENTER);
        editor = new ScenarioEditor(repository, editorHost(),
                new ParametersPanel(parameterValues), edt);
        editor.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        environmentEditor = new EnvironmentEditor(environmentRepository,
                sessions, environmentEditorHost(), edt);
        environmentEditor.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        final JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Run", run);
        tabs.addTab("Scenarios", editor);
        tabs.addTab("Environments", environmentEditor);
        // Pick up files changed with another editor, e.g. IntelliJ
        tabs.addChangeListener(e -> {
            if (tabs.getSelectedComponent() == run && running == null) {
                reloadScenarios(null);
                reloadEnvironments(null);
            }
        });
        setContentPane(tabs);
        setJMenuBar(menuBar());
        showWorkspace();

        environments.addActionListener(e -> {
            if (!reloadingEnvironments) {
                showEnvironment();
            }
        });
        reloadEnvironments(config.defaultEnvironment());

        scenarios.setRenderer(GroupHeadings.renderer(value -> ((Scenario) value).id()));
        scenarios.addActionListener(e -> {
            if (!reloadingScenarios) {
                showScenario();
            }
        });
        reloadScenarios(null);

        rate.setToolTipText("Maximum requests per second, 0 for no limit");
        start.addActionListener(e -> startRun());
        cancel.addActionListener(e -> cancelRun());
        saveReport.addActionListener(e -> saveReport());
        progressBar.setStringPainted(true);
        progressBar.setString("Idle");
        log.setEditable(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, log.getFont().getSize()));
        setRunning(false);
        saveReport.setEnabled(false);
        getRootPane().setDefaultButton(start);

        pack();
        setMinimumSize(new Dimension(720, 520));
        setLocationRelativeTo(null);
        setVisible(true);
    }

    /**
     * @return whether {@code feed.workspace} is set, e.g. with {@code FEED_WORKSPACE}, rather than
     *         being the default; then it takes precedence over the workspace opened last
     */
    private static boolean isWorkspaceConfigured() {
        return ConfigProvider.getConfig().getConfigValue("feed.workspace").getSourceOrdinal()
                > DEFAULTS_ORDINAL;
    }

    private JMenuBar menuBar() {
        final int shortcut = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        openWorkspace.setMnemonic(KeyEvent.VK_O);
        openWorkspace.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_O, shortcut));
        openWorkspace.setToolTipText("Opens another directory with scenarios and environments");
        openWorkspace.addActionListener(e -> openWorkspace());
        final JMenuItem quit = new JMenuItem("Quit");
        quit.setMnemonic(KeyEvent.VK_Q);
        quit.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Q, shortcut));
        // Like closing the window, which cancels a run
        quit.addActionListener(
                e -> dispatchEvent(new WindowEvent(this, WindowEvent.WINDOW_CLOSING)));

        final JMenu file = new JMenu("File");
        file.setMnemonic(KeyEvent.VK_F);
        file.add(openWorkspace);
        file.addSeparator();
        file.add(quit);
        final JMenuBar bar = new JMenuBar();
        bar.add(file);
        return bar;
    }

    /**
     * Shows the workspace in the title, as the window works with its files.
     */
    private void showWorkspace() {
        setTitle("Feed and Load – " + display(workspace));
    }

    /**
     * @return the path, with {@code ~} for the home directory
     */
    private static String display(final Path path) {
        final Path home = Path.of(System.getProperty("user.home"));
        return path.startsWith(home) ? Path.of("~").resolve(home.relativize(path)).toString()
                : path.toString();
    }

    private void openWorkspace() {
        final JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Open workspace");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);
        if (Files.isDirectory(workspace)) {
            chooser.setCurrentDirectory(workspace.toFile());
        }
        if (chooser.showDialog(this, "Open") != JFileChooser.APPROVE_OPTION) {
            return;
        }
        final Path chosen = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
        if (chosen.equals(workspace) || running != null
                || !editor.confirmDiscard() || !environmentEditor.confirmDiscard()) {
            return;
        }
        useWorkspace(chosen);
    }

    private void useWorkspace(final Path chosen) {
        workspace = chosen;
        repository = config.scenarioRepository(workspace);
        environmentRepository = config.environmentRepository(workspace);
        sessions.forgetPasswords();
        reportedProblems.clear();
        editor.use(repository);
        environmentEditor.use(environmentRepository);
        reloadEnvironments(null);
        reloadScenarios(null);
        workspaces.opened(workspace);
        showWorkspace();
        append("Opened the workspace " + workspace);
    }

    private JPanel form() {
        final JPanel panel = new JPanel();
        final Form form = Form.on(panel);
        form.row("Environment", environments, environmentDetails);
        form.row("Scenario", scenarios, scenarioDescription);
        form.row("Records", count, countHint);
        form.row("Concurrency", concurrency, Form.hint("requests in flight at most"));
        form.row("Rate / s", rate, Form.hint("requests started per second, 0 = no limit"));
        form.wideRow("Parameters", parameters);
        return panel;
    }

    private JPanel output() {
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        buttons.add(start);
        buttons.add(cancel);
        buttons.add(saveReport);

        final JPanel top = new JPanel(new BorderLayout(8, 0));
        top.add(buttons, BorderLayout.WEST);
        top.add(progressBar, BorderLayout.CENTER);

        final JPanel output = new JPanel(new BorderLayout(0, 8));
        output.add(top, BorderLayout.NORTH);
        output.add(new JScrollPane(log), BorderLayout.CENTER);
        return output;
    }

    private void showEnvironment() {
        try {
            environmentDetails.setText(selectedEnvironment().describe());
        } catch (final IllegalArgumentException e) {
            environmentDetails.setText(e.getMessage());
        }
    }

    /**
     * Reads the environment files again and keeps the selection, unless another environment is
     * given.
     */
    private void reloadEnvironments(final String selectName) {
        final String name = selectName != null ? selectName
                : (String) environments.getSelectedItem();
        final EnvironmentRepository.Listing listing = environmentRepository.load();
        reloadingEnvironments = true;
        try {
            environments.removeAllItems();
            listing.names().forEach(environments::addItem);
            if (listing.names().contains(name)) {
                environments.setSelectedItem(name);
            }
        } finally {
            reloadingEnvironments = false;
        }
        showEnvironment();
        for (final EnvironmentRepository.Problem problem : listing.problems()) {
            if (reportedProblems.add(problem.message())) {
                append("Invalid environment file %s: %s".formatted(problem.file(),
                        problem.message()));
            }
        }
    }

    private void showScenario() {
        final Scenario scenario = (Scenario) scenarios.getSelectedItem();
        if (scenario == null) {
            return;
        }
        scenarioDescription.setText(scenario.isPlaybook()
                ? "Playbook: " + scenario.description() : scenario.description());
        count.setEnabled(running == null && !scenario.isPlaybook());
        countHint.setText(scenario.isPlaybook() ? "a playbook runs once" : RECORDS_HINT);
        parameters.show(scenario);
        revalidate();
    }

    /**
     * Reads the scenario files again and keeps the selection, unless another scenario is given.
     */
    private void reloadScenarios(final String selectId) {
        final Scenario selected = (Scenario) scenarios.getSelectedItem();
        final String id = selectId != null ? selectId : selected == null ? null : selected.id();
        final Catalog catalog = repository.load();
        reloadingScenarios = true;
        try {
            scenarioRows.removeAllElements();
            scenarioRows.addAll(GroupHeadings.rows(catalog.scenarios(), catalog::group));
            catalog.find(id).or(() -> catalog.scenarios().stream().findFirst())
                    .ifPresent(scenarioRows::setSelectedItem);
        } finally {
            reloadingScenarios = false;
        }
        showScenario();
        for (final Catalog.Problem problem : catalog.problems()) {
            if (reportedProblems.add(problem.message())) {
                append("Invalid scenario file %s: %s".formatted(problem.origin(),
                        problem.message()));
            }
        }
    }

    private ScenarioEditor.Host editorHost() {
        return new ScenarioEditor.Host() {
            @Override
            public void scenariosChanged(final String id) {
                if (running == null) {
                    reloadScenarios(id);
                }
            }

            @Override
            public String selectedEnvironment() {
                return MainWindow.this.selectedEnvironment().name();
            }

            @Override
            public List<String> environmentNames() {
                return environmentRepository.load().names();
            }

            @Override
            public Optional<LoginSessions.Login> login(final Component parent,
                    final String environment) {
                return sessions.login(parent, environmentRepository.get(environment));
            }
        };
    }

    private EnvironmentEditor.Host environmentEditorHost() {
        return new EnvironmentEditor.Host() {
            @Override
            public void environmentsChanged(final String name) {
                if (running == null) {
                    reloadEnvironments(name);
                }
            }

            @Override
            public String defaultEnvironment() {
                return config.defaultEnvironment();
            }
        };
    }

    private void startRun() {
        final Scenario selected = (Scenario) scenarios.getSelectedItem();
        final RunRequest request;
        final RunHandle handle;
        final AtomicInteger loggedFailures = new AtomicInteger();
        final Scenario scenario;
        try {
            // The files may have been changed since they were listed
            final Catalog catalog = repository.load();
            scenario = catalog.get(selected.id());
            final Optional<LoginSessions.Login> login =
                    sessions.login(this, selectedEnvironment());
            if (login.isEmpty()) {
                return;
            }
            request = new RunRequest(login.get().environment(), scenario,
                    ((Number) count.getValue()).intValue(),
                    ((Number) concurrency.getValue()).intValue(),
                    ((Number) rate.getValue()).doubleValue(), parameters.valuesFor(scenario),
                    catalog);
            handle = runner.start(request, login.get().tokenProvider(),
                    listener(loggedFailures));
        } catch (final IllegalArgumentException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Cannot start",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        running = handle;
        latestProgress.set(new Progress(request.count(), 0, 0, 0));
        append(scenario.isPlaybook()
                ? "Running the playbook %s in %s…".formatted(scenario.id(),
                        request.environment().name())
                : "Feeding %d %s into %s…".formatted(request.count(), scenario.id(),
                        request.environment().name()));
        setRunning(true);
        // A playbook has no records to count, only calls and setup requests
        progressBar.setIndeterminate(scenario.isPlaybook());
        progressTimer.start();
        handle.completion().whenCompleteAsync((report, error) -> finished(report, error), edt);
    }

    private RunListener listener(final AtomicInteger loggedFailures) {
        return new RunListener() {
            @Override
            public void onResult(final RequestResult result, final Progress progress) {
                latestProgress.accumulateAndGet(progress, (current, next) ->
                        next.completed() > current.completed() ? next : current);
                if (!result.successful()) {
                    final int failures = loggedFailures.incrementAndGet();
                    if (failures <= LOGGED_FAILURES) {
                        edt.execute(() -> append(describeFailure(result)));
                    } else if (failures == LOGGED_FAILURES + 1) {
                        edt.execute(() -> append("Further failures are only in the report."));
                    }
                }
            }

            @Override
            public void onCallStarted(final RunRequest call) {
                final String message = call.scenario().isPlaybook()
                        ? "Calling the playbook %s…".formatted(call.scenario().id())
                        : "Calling %s for %d record%s…".formatted(call.scenario().id(),
                                call.count(), call.count() == 1 ? "" : "s");
                edt.execute(() -> append(message));
            }

            @Override
            public void onCallFinished(final RunReport report) {
                edt.execute(() -> append("Called " + ReportFormatter.call(report)));
            }
        };
    }

    private void finished(final RunReport report, final Throwable error) {
        progressTimer.stop();
        progressBar.setIndeterminate(false);
        running = null;
        setRunning(false);
        if (error != null) {
            final Throwable cause = error.getCause() == null ? error : error.getCause();
            progressBar.setString("Failed");
            append("Run failed: " + cause.getMessage());
            return;
        }
        lastReport = report;
        saveReport.setEnabled(true);
        if (report.playbook()) {
            progressBar.setValue(report.cancelled() ? 0 : progressBar.getMaximum());
            progressBar.setString(report.cancelled() ? "Cancelled" : "Done");
        } else {
            showProgress();
        }
        append(ReportFormatter.summary(report));
    }

    private void cancelRun() {
        if (running != null) {
            running.cancel();
            cancel.setEnabled(false);
            append("Cancelling, waiting for the requests in flight…");
        }
    }

    private void saveReport() {
        final JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("JSON", "json"));
        chooser.setSelectedFile(new File("feed-%s-%s.json".formatted(lastReport.scenario(),
                LocalDateTime.now().format(REPORT_TIMESTAMP))));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        try {
            ReportWriter.writeJson(lastReport, chooser.getSelectedFile().toPath());
            append("Report written to " + chooser.getSelectedFile().getAbsolutePath());
        } catch (final IOException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Cannot save the report",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void showProgress() {
        final Progress progress = latestProgress.get();
        if (progress == null) {
            return;
        }
        if (progress.total() == 0) {
            progressBar.setString("Running the playbook");
            return;
        }
        progressBar.setValue((int) (progress.fraction() * progressBar.getMaximum()));
        progressBar.setString("%d / %d   ok %d   failed %d%s".formatted(progress.completed(),
                progress.total(), progress.succeeded(), progress.failed(),
                progress.estimate().map(estimate -> "   " + estimate.describe()).orElse("")));
    }

    private void setRunning(final boolean isRunning) {
        environments.setEnabled(!isRunning);
        scenarios.setEnabled(!isRunning);
        final Object selected = scenarios.getSelectedItem();
        count.setEnabled(!isRunning
                && !(selected instanceof final Scenario scenario && scenario.isPlaybook()));
        concurrency.setEnabled(!isRunning);
        rate.setEnabled(!isRunning);
        parameters.setEnabled(!isRunning);
        start.setEnabled(!isRunning);
        cancel.setEnabled(isRunning);
        openWorkspace.setEnabled(!isRunning);
    }

    /**
     * @throws IllegalArgumentException
     *         if the environment's file has become invalid
     */
    private Environment selectedEnvironment() {
        final String name = (String) environments.getSelectedItem();
        if (name == null) {
            throw new IllegalArgumentException("No environment selected");
        }
        return environmentRepository.get(name);
    }

    private void append(final String text) {
        log.append(text.endsWith("\n") ? text : text + "\n");
        log.setCaretPosition(log.getDocument().getLength());
    }

    private static String describeFailure(final RequestResult result) {
        return "#%d %s: %s".formatted(result.sequence(),
                result.responded() ? "HTTP " + result.status() : "no response",
                result.error().replace('\n', ' '));
    }
}
