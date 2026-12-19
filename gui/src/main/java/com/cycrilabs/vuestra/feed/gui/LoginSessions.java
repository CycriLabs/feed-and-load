package com.cycrilabs.vuestra.feed.gui;

import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;

import com.cycrilabs.vuestra.feed.core.auth.AuthenticationException;
import com.cycrilabs.vuestra.feed.core.auth.BrowserLoginTokenProvider;
import com.cycrilabs.vuestra.feed.core.auth.KeycloakTokenProvider;
import com.cycrilabs.vuestra.feed.core.auth.SystemBrowser;
import com.cycrilabs.vuestra.feed.core.auth.TokenProvider;
import com.cycrilabs.vuestra.feed.core.config.AuthMethod;
import com.cycrilabs.vuestra.feed.core.config.Environment;

/**
 * The logins of the window, one per environment. A login is kept until the window closes, so the
 * browser login, or entering a password that is not stored, is needed once only. Changing the
 * environment starts a new login; a rejected login is forgotten, so the next one asks again.
 * <p>
 * Used on the event dispatch thread only; the token providers it hands out are used anywhere.
 */
final class LoginSessions {
    /**
     * @param environment
     *         the environment with the password that was entered, if any
     */
    record Login(Environment environment, TokenProvider tokenProvider) {
    }

    /**
     * @param configured
     *         the environment as stored, without an entered password; when it changes, the login
     *         is no longer used
     */
    private record Session(Environment configured, Login login) {
    }

    private final HttpClient httpClient =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Executor edt;
    private final Consumer<String> notices;
    private final Map<String, Session> sessions = new HashMap<>();
    // Entered passwords that are not stored, by environment name
    private final Map<String, String> passwords = new HashMap<>();

    /**
     * @param notices
     *         shows what happens with a login, e.g. that the browser was opened; called on the
     *         event dispatch thread
     */
    LoginSessions(final Executor edt, final Consumer<String> notices) {
        this.edt = edt;
        this.notices = notices;
    }

    /**
     * Returns the login of the environment, asking for its password if it has none and none was
     * entered before. The login itself happens with the first token.
     *
     * @return empty if asking for the password was cancelled
     */
    Optional<Login> login(final Component parent, final Environment environment) {
        final Session session = sessions.get(environment.name());
        if (session != null && session.configured().equals(environment)) {
            return Optional.of(session.login());
        }

        final Environment complete;
        if (environment.authMethod() == AuthMethod.PASSWORD && !environment.hasPassword()) {
            String password = passwords.get(environment.name());
            if (password == null) {
                password = askPassword(parent, environment);
                if (password == null) {
                    return Optional.empty();
                }
                passwords.put(environment.name(), password);
            }
            complete = environment.withPassword(password);
        } else {
            complete = environment;
        }
        final Login login = new Login(complete, forgettingRejected(environment.name(),
                complete.authMethod() == AuthMethod.PASSWORD
                        ? new KeycloakTokenProvider(httpClient, complete)
                        : new BrowserLoginTokenProvider(httpClient, complete,
                        url -> openBrowser(complete, url))));
        sessions.put(environment.name(), new Session(environment, login));
        return Optional.of(login);
    }

    /**
     * Keeps a password that was entered for the environment but is not stored.
     */
    void rememberPassword(final String name, final String password) {
        if (!password.equals(passwords.put(name, password))) {
            sessions.remove(name);
        }
    }

    /**
     * Forgets the entered passwords, e.g. when another workspace is opened: its environments may
     * have the same names but other servers. Logins stay as long as their environment is the
     * same.
     */
    void forgetPasswords() {
        passwords.clear();
    }

    /**
     * Forgets the login and the entered password, e.g. to log in as someone else.
     */
    void forget(final String name) {
        sessions.remove(name);
        passwords.remove(name);
    }

    private TokenProvider forgettingRejected(final String name, final TokenProvider provider) {
        return new TokenProvider() {
            @Override
            public String accessToken() {
                try {
                    return provider.accessToken();
                } catch (final AuthenticationException e) {
                    if (e.isRejected()) {
                        final TokenProvider self = this;
                        edt.execute(() -> {
                            final Session session = sessions.get(name);
                            if (session != null && session.login().tokenProvider() == self) {
                                forget(name);
                            }
                        });
                    }
                    throw e;
                }
            }

            @Override
            public void invalidate() {
                provider.invalidate();
            }
        };
    }

    /**
     * Called on the thread that needs the token.
     */
    private void openBrowser(final Environment environment, final URI url) {
        final boolean opened = SystemBrowser.open(url);
        edt.execute(() -> {
            if (opened) {
                notices.accept("Opened the browser to log in to %s; waiting up to %d minutes…"
                        .formatted(environment.name(),
                                BrowserLoginTokenProvider.LOGIN_TIMEOUT.toMinutes()));
                return;
            }
            final JTextField address = new JTextField(url.toString(), 40);
            address.setEditable(false);
            address.selectAll();
            JOptionPane.showMessageDialog(null, new Object[] {
                            "The browser could not be opened. Open this address to log in to "
                                    + environment.name() + ":", address },
                    "Browser login", JOptionPane.INFORMATION_MESSAGE);
        });
    }

    private static String askPassword(final Component parent, final Environment environment) {
        final JPasswordField password = new JPasswordField(24);
        password.addAncestorListener(new AncestorListener() {
            @Override
            public void ancestorAdded(final AncestorEvent event) {
                SwingUtilities.invokeLater(password::requestFocusInWindow);
            }

            @Override
            public void ancestorRemoved(final AncestorEvent event) {
            }

            @Override
            public void ancestorMoved(final AncestorEvent event) {
            }
        });
        final JPanel panel = new JPanel(new GridBagLayout());
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.anchor = GridBagConstraints.LINE_START;
        constraints.insets = new Insets(2, 0, 2, 0);
        constraints.gridx = 0;
        panel.add(new JLabel("Password of %s for %s:".formatted(environment.username(),
                environment.name())), constraints);
        panel.add(password, constraints);
        panel.add(Form.hint("Kept until the window closes. To store it, check "
                + "\"Remember\" in the Environments tab."), constraints);

        final int option = JOptionPane.showConfirmDialog(parent, panel,
                "Log in to " + environment.name(), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE);
        if (option != JOptionPane.OK_OPTION || password.getPassword().length == 0) {
            return null;
        }
        return new String(password.getPassword());
    }
}
