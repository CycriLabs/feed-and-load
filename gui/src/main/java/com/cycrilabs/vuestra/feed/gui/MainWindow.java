package com.cycrilabs.vuestra.feed.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.SpinnerNumberModel;
import javax.swing.Timer;
import javax.swing.filechooser.FileNameExtensionFilter;

import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import com.cycrilabs.vuestra.feed.core.config.Environment;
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
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.Scenarios;

import io.quarkiverse.desktop.awt.DesktopStartupEvent;
import io.quarkiverse.desktop.awt.EdtExecutor;

@Singleton
public class MainWindow extends JFrame {
    private static final int LOGGED_FAILURES = 50;
    private static final int PROGRESS_REFRESH_MILLIS = 100;
    private static final DateTimeFormatter REPORT_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    @Inject
    FeedConfig config;

    @Inject
    EdtExecutor edt;

    private final FeedRunner runner = new FeedRunner();

    private final JComboBox<String> environments = new JComboBox<>();
    private final JLabel environmentDetails = hint();
    private final JComboBox<Scenario> scenarios = new JComboBox<>();
    private final JLabel scenarioDescription = hint();
    private final JSpinner count = new JSpinner(new SpinnerNumberModel(100, 1, 1_000_000, 10));
    private final JSpinner concurrency = new JSpinner(new SpinnerNumberModel(10, 1, 500, 1));
    private final JSpinner rate = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 10_000.0, 1.0));
    private final ParametersPanel parameters = new ParametersPanel();
    private final JButton start = new JButton("Start");
    private final JButton cancel = new JButton("Cancel");
    private final JButton saveReport = new JButton("Save report…");
    private final JProgressBar progressBar = new JProgressBar(0, 1000);
    private final JTextArea log = new JTextArea(14, 80);
    private final Timer progressTimer = new Timer(PROGRESS_REFRESH_MILLIS, event -> showProgress());

    private final AtomicReference<Progress> latestProgress = new AtomicReference<>();
    private RunHandle running;
    private RunReport lastReport;

    void open(@Observes final DesktopStartupEvent event) {
        setTitle("Feed and Load");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent e) {
                if (running != null) {
                    running.cancel();
                }
            }
        });

        final JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(form(), BorderLayout.NORTH);
        content.add(output(), BorderLayout.CENTER);
        setContentPane(content);

        config.environmentNames().forEach(environments::addItem);
        environments.setSelectedItem(config.defaultEnvironment());
        environments.addActionListener(e -> showEnvironment());
        showEnvironment();

        Scenarios.all().forEach(scenarios::addItem);
        scenarios.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(final JList<?> list, final Object value,
                    final int index, final boolean selected, final boolean focused) {
                return super.getListCellRendererComponent(list,
                        value instanceof final Scenario scenario ? scenario.id() : value, index,
                        selected, focused);
            }
        });
        scenarios.addActionListener(e -> showScenario());
        showScenario();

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

    private JPanel form() {
        final JPanel form = new JPanel(new GridBagLayout());
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(3, 0, 3, 8);
        constraints.anchor = GridBagConstraints.LINE_START;

        row(form, constraints, 0, "Environment", environments, environmentDetails);
        row(form, constraints, 1, "Scenario", scenarios, scenarioDescription);
        row(form, constraints, 2, "Records", count, hint("number of records to create"));
        row(form, constraints, 3, "Concurrency", concurrency, hint("requests in flight at most"));
        row(form, constraints, 4, "Rate / s", rate, hint("requests started per second, 0 = no limit"));

        constraints.gridx = 0;
        constraints.gridy = 5;
        constraints.anchor = GridBagConstraints.FIRST_LINE_START;
        form.add(new JLabel("Parameters"), constraints);
        constraints.gridx = 1;
        constraints.gridwidth = 2;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        form.add(parameters, constraints);
        return form;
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
        final Environment environment = selectedEnvironment();
        environmentDetails.setText(environment.apiUrl() + " as " + environment.username());
    }

    private void showScenario() {
        final Scenario scenario = (Scenario) scenarios.getSelectedItem();
        scenarioDescription.setText(scenario.description());
        parameters.show(scenario);
        pack();
    }

    private void startRun() {
        final Scenario scenario = (Scenario) scenarios.getSelectedItem();
        final RunRequest request;
        final RunHandle handle;
        final AtomicInteger loggedFailures = new AtomicInteger();
        try {
            request = new RunRequest(selectedEnvironment(), scenario,
                    ((Number) count.getValue()).intValue(),
                    ((Number) concurrency.getValue()).intValue(),
                    ((Number) rate.getValue()).doubleValue(), parameters.values());
            handle = runner.start(request, listener(loggedFailures));
        } catch (final IllegalArgumentException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Cannot start",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        running = handle;
        latestProgress.set(new Progress(request.count(), 0, 0, 0));
        append("Feeding %d %s into %s…".formatted(request.count(), scenario.id(),
                request.environment().name()));
        setRunning(true);
        progressTimer.start();
        handle.completion().whenCompleteAsync((report, error) -> finished(report, error), edt);
    }

    private RunListener listener(final AtomicInteger loggedFailures) {
        return (result, progress) -> {
            latestProgress.accumulateAndGet(progress,
                    (current, next) -> next.completed() > current.completed() ? next : current);
            if (!result.successful()) {
                final int failures = loggedFailures.incrementAndGet();
                if (failures <= LOGGED_FAILURES) {
                    edt.execute(() -> append(describeFailure(result)));
                } else if (failures == LOGGED_FAILURES + 1) {
                    edt.execute(() -> append("Further failures are only in the report."));
                }
            }
        };
    }

    private void finished(final RunReport report, final Throwable error) {
        progressTimer.stop();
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
        showProgress();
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
        progressBar.setValue((int) (progress.fraction() * progressBar.getMaximum()));
        progressBar.setString("%d / %d   ok %d   failed %d".formatted(progress.completed(),
                progress.total(), progress.succeeded(), progress.failed()));
    }

    private void setRunning(final boolean isRunning) {
        environments.setEnabled(!isRunning);
        scenarios.setEnabled(!isRunning);
        count.setEnabled(!isRunning);
        concurrency.setEnabled(!isRunning);
        rate.setEnabled(!isRunning);
        parameters.setEnabled(!isRunning);
        start.setEnabled(!isRunning);
        cancel.setEnabled(isRunning);
    }

    private Environment selectedEnvironment() {
        return config.environment((String) environments.getSelectedItem());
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

    private static void row(final JPanel form, final GridBagConstraints constraints,
            final int y, final String label, final Component field, final Component hint) {
        constraints.gridy = y;
        constraints.gridx = 0;
        constraints.weightx = 0;
        constraints.fill = GridBagConstraints.NONE;
        final JLabel name = new JLabel(label);
        name.setLabelFor(field);
        form.add(name, constraints);

        constraints.gridx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        form.add(field, constraints);

        constraints.gridx = 2;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.NONE;
        form.add(hint, constraints);
    }

    private static JLabel hint() {
        return hint("");
    }

    private static JLabel hint(final String text) {
        final JLabel hint = new JLabel(text);
        hint.setEnabled(false);
        return hint;
    }
}
