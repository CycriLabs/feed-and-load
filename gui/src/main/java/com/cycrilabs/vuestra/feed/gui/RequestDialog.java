package com.cycrilabs.vuestra.feed.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.LongFunction;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.border.TitledBorder;

import com.cycrilabs.vuestra.feed.core.http.ApiClient;
import com.cycrilabs.vuestra.feed.core.http.Json;
import com.cycrilabs.vuestra.feed.core.scenario.FeedRequest;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioCall;

/**
 * Shows a filled-in request and, once it was sent, the response. Refreshing fills in the request
 * of the next record, e.g. to see other generated values. Choosing another environment fills in
 * the request there, after sending the setup requests again.
 */
final class RequestDialog extends JDialog {
    private static final String NOT_SENT = "Not sent yet. Sending it creates the data.";

    /**
     * The requests of a scenario in an environment, after its setup requests were sent.
     *
     * @param requests
     *         fills in the request of a record by its number, starting with 0
     * @param skippedCalls
     *         the calls of the scenario that were not run, so their placeholders are left
     */
    record Requests(String environment, LongFunction<FeedRequest> requests, ApiClient apiClient,
            List<ScenarioCall> skippedCalls) {
    }

    /**
     * Opens the requests of the scenario in another environment.
     */
    @FunctionalInterface
    interface Opener {
        /**
         * Called on the event dispatch thread, where it logs in, which may ask for a password.
         *
         * @return the requests, or a failure: a {@link CancellationException} if the login was
         *         cancelled
         */
        CompletableFuture<Requests> open(Component parent, String environment);
    }

    private final String scenarioId;
    private final Opener opener;
    private final Executor edt;

    private final JComboBox<String> environments;
    private final JTextArea requestText = new JTextArea(14, 80);
    private final TitledBorder requestBorder = BorderFactory.createTitledBorder("Request");
    private final JTextArea response = new JTextArea(14, 80);
    private final JLabel status = new JLabel(NOT_SENT);
    private final JButton refresh = new JButton("Refresh");
    private final JButton send = new JButton("Send");
    private Requests requests;
    private FeedRequest request;
    private long sequence;
    private boolean switching;

    /**
     * @param environmentNames
     *         the environments to choose from
     * @param opened
     *         the requests in the environment to start with
     * @throws RuntimeException
     *         if the request of the first record cannot be filled in
     */
    RequestDialog(final Component owner, final String scenarioId,
            final List<String> environmentNames, final Requests opened, final Opener opener,
            final Font font, final Executor edt) {
        super(SwingUtilities.getWindowAncestor(owner), "", ModalityType.APPLICATION_MODAL);
        this.scenarioId = scenarioId;
        this.opener = opener;
        this.edt = edt;

        requestText.setEditable(false);
        requestText.setFont(font);
        response.setEditable(false);
        response.setFont(font);
        use(opened, opened.requests().apply(0));

        environments = new JComboBox<>(environmentNames.toArray(String[]::new));
        environments.setSelectedItem(opened.environment());
        environments.setToolTipText("Fills in the request in another environment; its setup "
                + "requests are sent first");
        environments.addActionListener(e -> {
            if (!switching && !requests.environment().equals(environments.getSelectedItem())) {
                switchTo((String) environments.getSelectedItem());
            }
        });
        final JPanel top = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        top.add(new JLabel("Environment"));
        top.add(environments);

        final JPanel requestPanel = new JPanel(new BorderLayout());
        requestPanel.setBorder(requestBorder);
        requestPanel.add(new JScrollPane(requestText), BorderLayout.CENTER);
        final JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, true, requestPanel,
                titled("Response", new JScrollPane(response)));
        split.setResizeWeight(0.5);
        split.setBorder(BorderFactory.createEmptyBorder());

        final JButton close = new JButton("Close");
        refresh.addActionListener(e -> refresh());
        refresh.setToolTipText("Fills in the request of the next record, with new generated "
                + "values; setup requests are not sent again");
        send.addActionListener(e -> send());
        close.addActionListener(e -> dispose());
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        List.of(refresh, send, close).forEach(buttons::add);
        final JPanel bottom = new JPanel(new BorderLayout(8, 0));
        bottom.add(status, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.EAST);

        final JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        content.add(top, BorderLayout.NORTH);
        content.add(split, BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().setDefaultButton(close);
        pack();
        setLocationRelativeTo(owner);
    }

    /**
     * Shows the first request of the environment.
     */
    private void use(final Requests opened, final FeedRequest first) {
        requests = opened;
        sequence = 0;
        setTitle("Preview of %s on %s".formatted(scenarioId, opened.environment()));
        show(first);
    }

    /**
     * Fills in the request in another environment. If that fails, the previous one stays.
     */
    private void switchTo(final String name) {
        setBusy(true);
        response.setText("");
        status.setText("Sending the setup requests in %s…".formatted(name));
        opener.open(this, name).whenCompleteAsync((opened, error) -> {
            setBusy(false);
            Throwable failure = error instanceof CompletionException && error.getCause() != null
                    ? error.getCause() : error;
            FeedRequest first = null;
            if (failure == null) {
                try {
                    first = opened.requests().apply(0);
                } catch (final RuntimeException e) {
                    failure = e;
                }
            }
            if (failure instanceof CancellationException) {
                keepEnvironment("Login to %s cancelled".formatted(name));
            } else if (failure != null) {
                keepEnvironment("Cannot fill in the request in %s: %s".formatted(name,
                        failure.getMessage()));
            } else {
                use(opened, first);
            }
        }, edt);
    }

    private void keepEnvironment(final String message) {
        switching = true;
        try {
            environments.setSelectedItem(requests.environment());
        } finally {
            switching = false;
        }
        status.setText("%s; still on %s.".formatted(message, requests.environment()));
    }

    private void setBusy(final boolean busy) {
        environments.setEnabled(!busy);
        refresh.setEnabled(!busy);
        // An incomplete request still has placeholders of calls the preview does not run
        send.setEnabled(!busy && request != null && request.complete());
    }

    private void refresh() {
        final FeedRequest next;
        try {
            next = requests.requests().apply(sequence + 1);
        } catch (final RuntimeException e) {
            status.setText("Cannot fill in the next request: " + e.getMessage());
            return;
        }
        sequence++;
        show(next);
    }

    private void show(final FeedRequest shown) {
        request = shown;
        requestText.setText(shown.format());
        requestText.setCaretPosition(0);
        requestBorder.setTitle("Request of record " + sequence);
        repaint();
        response.setText("");
        send.setText("Send");
        if (shown.complete()) {
            status.setText(NOT_SENT);
            send.setEnabled(true);
            send.setToolTipText("Sends the request to "
                    + requests.apiClient().resolve(shown.url()));
        } else {
            status.setText("Not complete: the preview does not run the calls of the scenario, "
                    + "so the placeholders using their responses are left as they are.");
            send.setEnabled(false);
            send.setToolTipText("The request cannot be sent, it is not complete");
        }
    }

    private void send() {
        setBusy(true);
        status.setText("Sending…");
        response.setText("");
        final long start = System.nanoTime();
        CompletableFuture.supplyAsync(() -> {
            try {
                return requests.apiClient().send(request);
            } catch (final IOException e) {
                throw new IllegalStateException(e.getMessage(), e);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted", e);
            }
        }, Thread.ofVirtual()::start).whenCompleteAsync((result, error) -> {
            final long millis = (System.nanoTime() - start) / 1_000_000;
            // Sending again is allowed, e.g. after a failure; it creates the data once more
            send.setText("Send again");
            setBusy(false);
            if (error != null) {
                final Throwable cause = error.getCause() == null ? error : error.getCause();
                status.setText("Failed after %d ms".formatted(millis));
                response.setText(String.valueOf(cause.getMessage()));
                return;
            }
            status.setText("HTTP %d in %d ms".formatted(result.statusCode(), millis));
            response.setText(format(result));
            response.setCaretPosition(0);
        }, edt);
    }

    private static String format(final HttpResponse<String> response) {
        final StringBuilder text = new StringBuilder();
        text.append("HTTP ").append(response.statusCode()).append('\n');
        response.headers().map().forEach((name, values) -> values.forEach(
                value -> text.append(name).append(": ").append(value).append('\n')));
        if (!response.body().isEmpty()) {
            text.append('\n').append(Json.pretty(response.body())).append('\n');
        }
        return text.toString();
    }

    private static JPanel titled(final String title, final Component component) {
        final JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createTitledBorder(title));
        panel.add(component, BorderLayout.CENTER);
        return panel;
    }
}
