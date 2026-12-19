# CLAUDE.md

Guidance for Claude Code in this repository. The README is the user documentation: scenario
file format, placeholders, filters, configuration and CLI usage are described there, not here.

## Commands

Java 25 is required. Always use the Maven wrapper, never a local `mvn`.

```shell
./mvnw install                                   # build and test everything
./mvnw install -DskipTests                       # build the runner jars only
./mvnw -pl core test                             # test one module
./mvnw -pl cli test -Dtest=FeedCommandTest       # one test class (-Dtest=Class#method for one test)
./mvnw -o -q install                             # offline and quiet, once the dependencies are there

./start.sh --cli list                            # run the CLI, building the jar if missing
./start.sh --build --cli run persons -n 5        # rebuild first
./start.sh --gui                                 # start the GUI (opens a window)

./mvnw install -DskipTests -pl core && ./mvnw -f gui/pom.xml quarkus:dev   # GUI in dev mode
```

`cli` and `gui` depend on the installed `core` jar: after changing `core`, run `./mvnw install`
(or `-pl core`) before testing them on their own.

## Modules

| Module | What it is | Package `com.cycrilabs.vuestra.feed.…` |
|---|---|---|
| `core` | Plain Java, no Quarkus: everything the CLI and GUI share | `core.*` |
| `cli` | Quarkus + picocli around `core` | `cli` |
| `gui` | Quarkus + Quarkus Desktop (Swing, FlatLaf) around `core` | `gui` |

`core` packages:

- `config`: `FeedConfig` (SmallRye `@ConfigMapping`, prefix `feed`), `Environment`,
  `EnvironmentRepository` (configured environments overlaid by `.properties` files).
- `scenario`: `.http` files in the IntelliJ HTTP client format. `ScenarioParser` reads them,
  `ScenarioRepository` keeps them in a directory whose folders are groups, `Catalog` is one listing.
- `scenario.template`: the `{{…}}` placeholder language: `ExpressionParser`, `Functions`
  (`$random.*` via Datafaker), `Filters`, `JsonPath`, `Escaping` (JSON-safe insertion).
- `run`: `FeedRunner` (dispatcher thread, virtual threads for requests, concurrency and rate
  limits), `ScenarioSession` (setup requests sent, then fills in record requests),
  `ThroughputEstimator`.
- `auth`: Keycloak password grant (`KeycloakTokenProvider`) and browser login with PKCE
  (`BrowserLoginTokenProvider`).
- `http`, `report`: `ApiClient`; `RunReport`, written as JSON by `ReportWriter`.

## Things that are not obvious

- **Configuration defaults** live in `core/src/main/resources/META-INF/microprofile-config.properties`
  (ordinal 100): `feed.workspace=${user.home}/.feed-and-load` and the `local` environment.
  `core` builds a Jandex index (`jandex-maven-plugin`) so Quarkus finds `FeedConfig` in the jar.
- **Workspace**: scenarios and environments live in `<workspace>/scenarios` and
  `<workspace>/environments`. `feed.scenarios-dir` / `feed.environments-dir` are optional and win
  over the workspace. Use `config.scenarioRepository(workspace)` /
  `config.environmentRepository(workspace)`, not the paths directly.
- **CLI `--workspace`**: Quarkus reads the configuration before picocli parses the arguments, so
  the option cannot set `feed.workspace`. Commands resolve it with
  `FeedCommand.workspace(spec, config)`; the option is `ScopeType.INHERIT`, so it works before and
  after the subcommand.
- **GUI workspace**: the last opened one is kept in `java.util.prefs` (`Workspaces`) and wins over
  the default, but not over an explicitly set `feed.workspace` (config source ordinal > 100).
- **Logins in the GUI** (`LoginSessions`) are cached per environment name and reused only while
  the environment is unchanged; entered passwords are forgotten when the workspace changes.
- **Threads in the GUI**: Swing state is touched on the EDT only. Network work runs on virtual
  threads (`Thread.ofVirtual()::start`) and comes back with `whenCompleteAsync(…, edt)`, where `edt`
  is Quarkus Desktop's `EdtExecutor`.

## Tests

- JUnit 5 + AssertJ. `core` tests run against `FakeVuestra`, an in-process stand-in for Keycloak
  and the API; no network or running server is needed.
- `cli` tests are `@QuarkusMainTest`s launching the real commands. The `test` profile
  (`cli/src/main/resources/application.properties`) sets `feed.workspace=target/test-workspace`;
  tests must never read or write `~/.feed-and-load`.
- `gui` tests cover window-free classes only: Swing components cannot be created in the headless
  test run. Changes to windows and dialogs need a manual check with `./start.sh --build --gui`;
  say so in the PR.
- Tests that need preferences use an in-memory `AbstractPreferences` (see `WorkspacesTest`), never
  the user's.

## Code style

- Lines at most 100 characters; 4 spaces; `final` on parameters and local variables.
- Imports grouped: `java.*`, `javax.*`, `jakarta.*`, `org.*`, `com.cycrilabs.*`, then
  `io.*` / `picocli.*`.
- Javadoc says what a class is for and documents `@param`, `@return` and `@throws` that are not
  obvious. Comments explain why, not what.
- Records for values; small package-private classes over large ones.
- User-facing texts (CLI output, GUI labels and messages) are short English sentences; error
  messages say what is wrong and what to do.

## Workflow

- Branch off `develop`; PRs go to `develop`. `main` is for releases (semantic-release, see
  `.releaserc`), which also set the version in the `pom.xml` files.
- Commit messages: `<type>(<scope>): <subject> (#<issue>)`, Angular types (`feat`, `fix`,
  `refactor`, `build`, `docs`, `chore`, …) and the scopes `core`, `cli`, `gui` or `*` for
  several. Put `Closes #<issue>` in the body.
- PR descriptions follow `.github/PULL_REQUEST_TEMPLATE.md`.
- Update the README with every user-visible change.
