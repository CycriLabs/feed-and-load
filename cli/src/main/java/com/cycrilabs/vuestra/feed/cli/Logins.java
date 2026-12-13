package com.cycrilabs.vuestra.feed.cli;

import java.io.Console;
import java.io.PrintWriter;
import java.net.http.HttpClient;

import com.cycrilabs.vuestra.feed.core.auth.AuthenticationException;
import com.cycrilabs.vuestra.feed.core.auth.BrowserLoginTokenProvider;
import com.cycrilabs.vuestra.feed.core.auth.SystemBrowser;
import com.cycrilabs.vuestra.feed.core.auth.TokenProvider;
import com.cycrilabs.vuestra.feed.core.config.AuthMethod;
import com.cycrilabs.vuestra.feed.core.config.Environment;

/**
 * Logs in on the command line: asks for passwords that are not stored, and opens the browser for
 * the browser login, printing its URL in case that does not work.
 */
final class Logins {
    private Logins() {
    }

    /**
     * @return the login to the environment; the password is asked for when the first token is
     * needed, so commands that send no request need none
     */
    static TokenProvider tokenProvider(final HttpClient httpClient,
            final Environment environment, final PrintWriter err) {
        return new TokenProvider() {
            private TokenProvider login;

            @Override
            public synchronized String accessToken() {
                if (login == null) {
                    login = create(httpClient, environment, err);
                }
                return login.accessToken();
            }

            @Override
            public synchronized void invalidate() {
                if (login != null) {
                    login.invalidate();
                }
            }
        };
    }

    private static TokenProvider create(final HttpClient httpClient,
            final Environment environment, final PrintWriter err) {
        Environment complete = environment;
        if (environment.authMethod() == AuthMethod.PASSWORD && !environment.hasPassword()) {
            complete = environment.withPassword(askPassword(environment));
        }
        return TokenProvider.of(httpClient, complete, loginUrl -> {
            err.printf("Log in to %s in the browser (waiting up to %d minutes):%n  %s%n",
                    environment.name(), BrowserLoginTokenProvider.LOGIN_TIMEOUT.toMinutes(),
                    loginUrl);
            err.flush();
            SystemBrowser.open(loginUrl);
        });
    }

    private static String askPassword(final Environment environment) {
        final Console console = System.console();
        if (console == null || !console.isTerminal()) {
            throw new AuthenticationException(("Environment '%s' has no stored password. Run "
                    + "in a terminal to enter it, store it with the GUI, or set "
                    + "feed.environments.%s.password.").formatted(environment.name(),
                    environment.name()));
        }
        final char[] password = console.readPassword("Password of %s for %s: ",
                environment.username(), environment.name());
        if (password == null || password.length == 0) {
            throw new AuthenticationException("No password entered");
        }
        return new String(password);
    }
}
