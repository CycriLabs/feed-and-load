package com.cycrilabs.vuestra.feed.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;

import com.cycrilabs.vuestra.feed.core.auth.BrowserLoginTokenProvider;
import com.cycrilabs.vuestra.feed.core.config.AuthMethod;
import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.cycrilabs.vuestra.feed.core.config.EnvironmentRepository;
import com.cycrilabs.vuestra.feed.core.http.Json;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Lists the environments and edits their files. Saving an environment of the configuration creates
 * a file that replaces it; deleting that file brings the configured one back.
 */
final class EnvironmentEditor extends JPanel {
    /**
     * What the editor needs from the window around it.
     */
    interface Host {
        /**
         * The environment files changed; the environment with the name should be selected for
         * runs.
         */
        void environmentsChanged(String name);

        String defaultEnvironment();
    }

    /**
     * A row of the list: a valid environment, or a file that could not be read.
     */
    private record Entry(String name, Environment environment,
            EnvironmentRepository.Problem problem, List<String> tags) {
        String label() {
            return tags.isEmpty() ? name : name + "  (" + String.join(", ", tags) + ")";
        }
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Color ERROR = new Color(0xB0, 0x20, 0x20);

    private final EnvironmentRepository repository;
    private final LoginSessions sessions;
    private final Host host;
    private final Executor edt;

    private final DefaultListModel<Entry> entries = new DefaultListModel<>();
    private final JList<Entry> list = new JList<>(entries);
    private final JLabel title = new JLabel(" ");
    private final JTextField apiUrl = new JTextField(26);
    private final JTextField authUrl = new JTextField(26);
    private final JTextField realm = new JTextField(16);
    private final JTextField clientId = new JTextField(16);
    private final JComboBox<AuthMethod> authMethod = new JComboBox<>(AuthMethod.values());
    private final JLabel authMethodHint = hint();
    private final JTextField username = new JTextField(24);
    private final JLabel usernameHint = hint();
    private final JPasswordField password = new JPasswordField(24);
    private final JCheckBox remember = new JCheckBox("Remember");
    private final JLabel passwordHint = hint();
    private final JSpinner redirectPort = new JSpinner(new SpinnerNumberModel(0, 0, 65535, 1));
    private final JLabel redirectPortHint = hint();
    private final JTextArea status = new JTextArea(3, 60);
    private final JButton save = new JButton("Save");
    private final JButton duplicate = new JButton("Duplicate…");
    private final JButton delete = new JButton("Delete");
    private final JButton testLogin = new JButton("Test login");
    private final JButton logout = new JButton("Log out");
    private final List<Component> fields = List.of(apiUrl, authUrl, realm, clientId, authMethod,
            username, password, remember, redirectPort);

    private String editingName;
    private boolean editingValid;
    private boolean dirty;
    private boolean loading;
    private boolean testing;

    EnvironmentEditor(final EnvironmentRepository repository, final LoginSessions sessions,
            final Host host, final Executor edt) {
        super(new BorderLayout(0, 8));
        this.repository = repository;
        this.sessions = sessions;
        this.host = host;
        this.edt = edt;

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

        authMethod.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(final JList<?> list, final Object value,
                    final int index, final boolean selected, final boolean focused) {
                return super.getListCellRendererComponent(list,
                        value instanceof final AuthMethod method ? method.label() : value, index,
                        selected, focused);
            }
        });
        List.of(apiUrl, authUrl, realm, clientId, username, password)
                .forEach(field -> onChange(field, this::changed));
        authMethod.addActionListener(e -> changed());
        remember.addActionListener(e -> changed());
        redirectPort.addChangeListener(e -> changed());
        redirectPort.setEditor(new JSpinner.NumberEditor(redirectPort, "#"));

        status.setEditable(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        status.setOpaque(false);
        status.setFont(new Font(Font.MONOSPACED, Font.PLAIN, status.getFont().getSize()));

        final JButton create = new JButton("New…");
        create.addActionListener(e -> create());
        duplicate.addActionListener(e -> duplicate());
        save.addActionListener(e -> save());
        delete.addActionListener(e -> delete());
        testLogin.addActionListener(e -> testLogin());
        testLogin.setToolTipText("Logs in with the values below, saved or not");
        logout.addActionListener(e -> logout());
        logout.setToolTipText("Forgets the login and the entered password of this window");
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        List.of(create, duplicate, save, delete, testLogin, logout).forEach(buttons::add);

        final JPanel editor = new JPanel(new BorderLayout(0, 6));
        editor.add(title, BorderLayout.NORTH);
        final JPanel form = form();
        final JPanel formTop = new JPanel(new BorderLayout());
        formTop.add(form, BorderLayout.NORTH);
        editor.add(new JScrollPane(formTop), BorderLayout.CENTER);
        editor.add(status, BorderLayout.SOUTH);

        final JScrollPane listScroller = new JScrollPane(list);
        listScroller.setPreferredSize(new Dimension(200, 0));
        listScroller.setMinimumSize(new Dimension(100, 0));
        editor.setMinimumSize(new Dimension(200, 0));
        final JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, true, listScroller,
                editor);
        split.setResizeWeight(0);
        split.setDividerLocation(220);
        split.setBorder(BorderFactory.createEmptyBorder());

        add(buttons, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        reload(host.defaultEnvironment());
    }

    /**
     * Reads the environment files again, e.g. after they were changed with another editor.
     */
    void reload(final String selectName) {
        final EnvironmentRepository.Listing listing = repository.load();
        final List<Entry> loaded = new ArrayList<>();
        listing.environments().forEach(environment -> loaded.add(new Entry(environment.name(),
                environment, null, tags(environment.name()))));
        listing.problems().forEach(problem -> loaded.add(
                new Entry(problem.name(), null, problem, List.of("⚠ invalid"))));
        loaded.sort((a, b) -> a.name().compareTo(b.name()));

        loading = true;
        try {
            entries.clear();
            loaded.forEach(entries::addElement);
        } finally {
            loading = false;
        }
        final String name = selectName != null ? selectName : editingName;
        final int index = entryIndex(name);
        if (index >= 0) {
            list.setSelectedIndex(index);
        } else if (!entries.isEmpty() && editingName == null) {
            list.setSelectedIndex(0);
        }
        updateState();
    }

    private List<String> tags(final String name) {
        final List<String> tags = new ArrayList<>();
        if (!repository.exists(name)) {
            tags.add("config");
        } else if (repository.isConfigured(name)) {
            tags.add("replaces config");
        }
        if (name.equals(host.defaultEnvironment())) {
            tags.add("default");
        }
        return tags;
    }

    private JPanel form() {
        final JPanel form = new JPanel(new GridBagLayout());
        final JPanel passwordRow = new JPanel(new BorderLayout(6, 0));
        passwordRow.add(password, BorderLayout.CENTER);
        passwordRow.add(remember, BorderLayout.EAST);
        int row = 0;
        row(form, row++, "API URL", apiUrl, hint("e.g. https://api.example.com"));
        row(form, row++, "Keycloak URL", authUrl, hint("without /realms/…"));
        row(form, row++, "Realm", realm, hint());
        row(form, row++, "Client ID", clientId, hint("a public client, e.g. eam-js"));
        row(form, row++, "Login", authMethod, authMethodHint);
        row(form, row++, "Username", username, usernameHint);
        row(form, row++, "Password", passwordRow, passwordHint);
        row(form, row, "Redirect port", redirectPort, redirectPortHint);
        return form;
    }

    private void open(final Entry entry) {
        if (entry == null || entry.name().equals(editingName)) {
            return;
        }
        if (!confirmDiscard()) {
            reselectEditing();
            return;
        }
        editingName = entry.name();
        editingValid = entry.problem() == null;
        fill(entry.environment());
        dirty = false;
        updateState();
        if (entry.problem() != null) {
            showError("%s is invalid: %s%nFix it in another editor, or delete it.".formatted(
                    entry.problem().file(), entry.problem().message()));
        } else if (!repository.exists(entry.name())) {
            showInfo("From the configuration. Saving it creates %s, which replaces it.".formatted(
                    repository.file(entry.name())));
        } else {
            showInfo("File " + repository.file(entry.name())
                    + (repository.isConfigured(entry.name())
                    ? ", replaces the environment of the same name in the configuration." : ""));
        }
    }

    private void fill(final Environment environment) {
        loading = true;
        try {
            apiUrl.setText(environment == null ? "" : environment.apiUrl().toString());
            authUrl.setText(environment == null ? "" : environment.authUrl().toString());
            realm.setText(environment == null ? "" : environment.realm());
            clientId.setText(environment == null ? "" : environment.clientId());
            authMethod.setSelectedItem(
                    environment == null ? AuthMethod.PASSWORD : environment.authMethod());
            username.setText(environment == null || environment.username() == null ? ""
                    : environment.username());
            password.setText(environment == null || !environment.hasPassword() ? ""
                    : environment.password());
            remember.setSelected(environment != null && environment.hasPassword());
            redirectPort.setValue(environment == null ? 0 : environment.redirectPort());
        } finally {
            loading = false;
        }
    }

    /**
     * @throws IllegalArgumentException
     *         if the values are not a valid environment
     */
    private Environment formEnvironment() {
        final AuthMethod method = (AuthMethod) authMethod.getSelectedItem();
        return new Environment(editingName, uri(apiUrl, "API URL"), uri(authUrl, "Keycloak URL"),
                realm.getText(), clientId.getText(), method, username.getText(),
                method == AuthMethod.PASSWORD ? new String(password.getPassword()) : null,
                ((Number) redirectPort.getValue()).intValue());
    }

    private void create() {
        if (!confirmDiscard()) {
            return;
        }
        final String name = askName("New environment", "");
        if (name == null) {
            return;
        }
        list.clearSelection();
        editingName = name;
        editingValid = true;
        fill(null);
        loading = true;
        try {
            realm.setText("eam");
            clientId.setText("eam-js");
            authMethod.setSelectedItem(AuthMethod.BROWSER);
        } finally {
            loading = false;
        }
        dirty = true;
        updateState();
        showInfo("New environment, not saved yet. It will be saved as " + repository.file(name));
        apiUrl.requestFocusInWindow();
    }

    private void duplicate() {
        if (editingName == null || !editingValid) {
            return;
        }
        final String name = askName("Duplicate " + editingName, editingName + "-copy");
        if (name == null) {
            return;
        }
        list.clearSelection();
        editingName = name;
        dirty = true;
        updateState();
        showInfo("Copy, not saved yet. It will be saved as " + repository.file(name));
    }

    private String askName(final String title, final String initial) {
        final Object input = JOptionPane.showInputDialog(this,
                "Name of the environment, e.g. staging:", title, JOptionPane.QUESTION_MESSAGE,
                null, null, initial);
        if (input == null || input.toString().isBlank()) {
            return null;
        }
        final String name = input.toString().strip();
        if (!EnvironmentRepository.isValidName(name)) {
            JOptionPane.showMessageDialog(this, "Use letters, digits, '.', '-' and '_', starting "
                    + "with a letter or digit.", title, JOptionPane.WARNING_MESSAGE);
            return null;
        }
        if (entryIndex(name) >= 0) {
            JOptionPane.showMessageDialog(this, "Environment '%s' exists already.".formatted(name),
                    title, JOptionPane.WARNING_MESSAGE);
            return null;
        }
        return name;
    }

    private void save() {
        final Environment environment;
        try {
            environment = formEnvironment();
            repository.save(environment, remember.isSelected());
        } catch (final IllegalArgumentException e) {
            showError(e.getMessage());
            return;
        } catch (final IOException e) {
            showError("Cannot save " + repository.file(editingName) + ": " + e.getMessage());
            return;
        }
        final boolean passwordKept = !remember.isSelected() && environment.hasPassword();
        if (passwordKept) {
            sessions.rememberPassword(environment.name(), environment.password());
        }
        dirty = false;
        final String name = editingName;
        editingName = null;
        reload(name);
        showInfo("Saved to " + repository.file(name) + (passwordKept
                ? ". The password is not stored; it is kept until the window closes." : ""));
        host.environmentsChanged(name);
    }

    private void delete() {
        final boolean configured = repository.isConfigured(editingName);
        if (JOptionPane.showConfirmDialog(this, "Delete %s?%s".formatted(
                        repository.file(editingName),
                        configured ? "\nThe environment of the configuration comes back." : ""),
                "Delete", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        try {
            repository.delete(editingName);
        } catch (final IllegalArgumentException | IOException e) {
            showError(e.getMessage());
            return;
        }
        final String name = editingName;
        sessions.forget(name);
        dirty = false;
        editingName = null;
        reload(configured ? name : null);
        if (!configured) {
            showInfo("Deleted " + repository.file(name));
        }
        host.environmentsChanged(configured ? name : null);
    }

    private void testLogin() {
        Environment environment;
        try {
            environment = formEnvironment();
        } catch (final IllegalArgumentException e) {
            showError(e.getMessage());
            return;
        }
        // An entered password that is not to be stored is kept for the runs of this window
        if (!remember.isSelected() && environment.hasPassword()) {
            sessions.rememberPassword(environment.name(), environment.password());
            environment = environment.withPassword(null);
        }
        final Optional<LoginSessions.Login> login = sessions.login(this, environment);
        if (login.isEmpty()) {
            showInfo("Login cancelled.");
            return;
        }
        final String name = environment.name();
        testing = true;
        updateState();
        showInfo(environment.authMethod() == AuthMethod.BROWSER
                ? "Logging in to %s with the browser, waiting up to %d minutes…".formatted(name,
                BrowserLoginTokenProvider.LOGIN_TIMEOUT.toMinutes())
                : "Logging in to %s as %s…".formatted(name, environment.username()));
        CompletableFuture.supplyAsync(() -> login.get().tokenProvider().accessToken(),
                Thread.ofVirtual()::start).whenCompleteAsync((token, error) -> {
            testing = false;
            updateState();
            if (error != null) {
                final Throwable cause = error.getCause() == null ? error : error.getCause();
                showError("Login to %s failed: %s".formatted(name, cause.getMessage()));
                return;
            }
            showInfo("Logged in to %s%s. The login is kept until the window closes."
                    .formatted(name, describeToken(token)));
        }, edt);
    }

    private void logout() {
        sessions.forget(editingName);
        showInfo(("Logged out of %s. The next run logs in again; a browser login may be "
                + "remembered by Keycloak in the browser.").formatted(editingName));
    }

    private void changed() {
        updateHints();
        if (loading) {
            return;
        }
        if (!dirty) {
            dirty = true;
            updateState();
        }
    }

    private void updateState() {
        title.setText(editingName == null ? " "
                : editingName + EnvironmentRepository.EXTENSION + (dirty ? "  (modified)" : ""));
        final boolean editing = editingName != null && editingValid;
        fields.forEach(field -> field.setEnabled(editing));
        if (editing) {
            final boolean passwordLogin = authMethod.getSelectedItem() == AuthMethod.PASSWORD;
            password.setEnabled(passwordLogin);
            remember.setEnabled(passwordLogin);
            redirectPort.setEnabled(!passwordLogin);
        }
        save.setEnabled(editing && dirty);
        duplicate.setEnabled(editing);
        delete.setEnabled(editingName != null && repository.exists(editingName));
        testLogin.setEnabled(editing && !testing);
        logout.setEnabled(editing && !testing);
        updateHints();
    }

    private void updateHints() {
        final boolean passwordLogin = authMethod.getSelectedItem() == AuthMethod.PASSWORD;
        final int port = ((Number) redirectPort.getValue()).intValue();
        final String redirectUri = port == 0 ? "http://localhost/*"
                : "http://localhost:%d/*".formatted(port);
        authMethodHint.setText(passwordLogin ? "client needs direct access grants"
                : "Keycloak's login page, with PKCE");
        authMethod.setToolTipText(passwordLogin
                ? "Sends username and password to Keycloak (resource owner password grant). "
                + "The client needs \"Direct access grants\" enabled."
                : "Opens Keycloak's login page in the browser (authorization code grant with "
                + "PKCE). The client needs the valid redirect URI " + redirectUri + ".");
        usernameHint.setText(passwordLogin ? "" : "optional, filled into the login form");
        passwordHint.setText(!passwordLogin ? ""
                : remember.isSelected() ? "stored in the file, readable by you only"
                : "asked once, kept until the window closes");
        remember.setToolTipText(remember.isSelected()
                ? "The password is stored in plain text in the environment file, which only "
                + "you can read"
                : "The password is asked for at the first login and kept until the window "
                + "closes");
        redirectPortHint.setText(passwordLogin ? ""
                : (port == 0 ? "any port; " : "") + "client needs " + redirectUri);
        redirectPort.setToolTipText("The local port Keycloak redirects the browser to after the "
                + "login, 0 for any free port. The client needs the valid redirect URI "
                + redirectUri + ".");
    }

    private boolean confirmDiscard() {
        return !dirty || JOptionPane.showConfirmDialog(this,
                "Discard the changes to %s?".formatted(editingName), "Unsaved changes",
                JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION;
    }

    private void reselectEditing() {
        loading = true;
        try {
            final int index = entryIndex(editingName);
            if (index >= 0) {
                list.setSelectedIndex(index);
            } else {
                list.clearSelection();
            }
        } finally {
            loading = false;
        }
    }

    private int entryIndex(final String name) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).name().equals(name)) {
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
        status.setForeground(ERROR);
        status.setText(message);
    }

    /**
     * @return who the token is for and until when it is valid, e.g. {@code  as alice, token valid
     * until 14:30:00}, read from the JWT without checking it
     */
    private static String describeToken(final String token) {
        final String[] parts = token.split("\\.");
        if (parts.length != 3) {
            return "";
        }
        try {
            final JsonNode claims = Json.MAPPER.readTree(new String(
                    Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
            final String user = claims.path("preferred_username").asText("");
            final long expiry = claims.path("exp").asLong(0);
            return (user.isEmpty() ? "" : " as " + user) + (expiry == 0 ? ""
                    : ", token valid until " + TIME.format(
                    Instant.ofEpochSecond(expiry).atZone(ZoneId.systemDefault())));
        } catch (final IOException | IllegalArgumentException e) {
            return "";
        }
    }

    private static URI uri(final JTextField field, final String what) {
        final String text = field.getText().strip();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return new URI(text);
        } catch (final URISyntaxException e) {
            throw new IllegalArgumentException(
                    "The %s is invalid: %s".formatted(what, e.getMessage()), e);
        }
    }

    private static void onChange(final JTextComponent field, final Runnable action) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                action.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                action.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                action.run();
            }
        });
    }

    private static void row(final JPanel form, final int y, final String label,
            final Component field, final Component hint) {
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(3, 0, 3, 8);
        constraints.anchor = GridBagConstraints.LINE_START;
        constraints.gridy = y;
        constraints.gridx = 0;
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
