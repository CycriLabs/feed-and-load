package com.cycrilabs.vuestra.feed.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.LongFunction;

import javax.swing.BorderFactory;
import javax.swing.JButton;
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

/**
 * Shows a filled-in request and, once it was sent, the response. Refreshing fills in the request
 * of the next record, e.g. to see other generated values.
 */
final class RequestDialog extends JDialog {
    private static final String NOT_SENT = "Not sent yet. Sending it creates the data.";

    private final LongFunction<FeedRequest> requests;
    private final ApiClient apiClient;
    private final Executor edt;

    private final JTextArea requestText = new JTextArea(14, 80);
    private final TitledBorder requestBorder = BorderFactory.createTitledBorder("Request");
    private final JTextArea response = new JTextArea(14, 80);
    private final JLabel status = new JLabel(NOT_SENT);
    private final JButton refresh = new JButton("Refresh");
    private final JButton send = new JButton("Send");
    private FeedRequest request;
    private long sequence;

    /**
     * @param requests
     *         fills in the request of a record by its number, starting with 0
     * @throws RuntimeException
     *         if the request of the first record cannot be filled in
     */
    RequestDialog(final Component owner, final String title,
            final LongFunction<FeedRequest> requests, final ApiClient apiClient, final Font font,
            final Executor edt) {
        super(SwingUtilities.getWindowAncestor(owner), title, ModalityType.APPLICATION_MODAL);
        this.requests = requests;
        this.apiClient = apiClient;
        this.edt = edt;

        requestText.setEditable(false);
        requestText.setFont(font);
        response.setEditable(false);
        response.setFont(font);
        show(requests.apply(0));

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
        content.add(split, BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().setDefaultButton(close);
        pack();
        setLocationRelativeTo(owner);
    }

    private void refresh() {
        final FeedRequest next;
        try {
            next = requests.apply(sequence + 1);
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
        status.setText(NOT_SENT);
        send.setText("Send");
        send.setToolTipText("Sends the request to " + apiClient.resolve(shown.url()));
    }

    private void send() {
        send.setEnabled(false);
        refresh.setEnabled(false);
        status.setText("Sending…");
        response.setText("");
        final long start = System.nanoTime();
        CompletableFuture.supplyAsync(() -> {
            try {
                return apiClient.send(request);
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
            send.setEnabled(true);
            refresh.setEnabled(true);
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
