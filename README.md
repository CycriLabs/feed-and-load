# feed-and-load

Feeds generated data into the Vuestra platform, e.g. to fill a local installation with persons,
projects and transactions.

## Modules

| Module | What it is |
|---|---|
| `core` | The runner: Keycloak login, scenarios that generate the requests (with [Datafaker](https://www.datafaker.net/)), concurrency and rate limiting on virtual threads, and the run report. Plain Java, uses the DTOs of the Vuestra `*-api` modules. |
| `cli` | Quarkus + picocli command line around the core. |
| `gui` | Quarkus + [Quarkus Desktop](https://github.com/quarkiverse/quarkus-desktop) Swing window around the core. |

## Building

The Vuestra API artifacts (`999-SNAPSHOT`) must be installed locally, so build `vuestra` first
(`mvn install` there). Then:

```shell
mvn install
```

This produces two executable jars:

- `cli/target/feed-and-load-cli-1.0.0-SNAPSHOT-runner.jar`
- `gui/target/feed-and-load-gui-1.0.0-SNAPSHOT-runner.jar`

## Command line

```shell
alias feed-and-load='java -jar cli/target/feed-and-load-cli-1.0.0-SNAPSHOT-runner.jar'

feed-and-load list                                    # scenarios, their parameters, environments
feed-and-load run persons -n 200                      # 200 persons, 10 requests in flight
feed-and-load run projects -n 50 -c 2 -r 5            # at most 2 in flight and 5 per second
feed-and-load run transactions -n 100 -P account-id=<uuid> -P from=2025-01-01 -P to=2025-03-31 \
  --report target/reports/transactions.json
```

The exit code is `0` when all requests succeeded, `3` when some failed, `2` for invalid arguments
and `1` when the run could not start (e.g. the login failed). Ctrl+C stops starting new requests,
waits for those in flight and still prints the summary.

## GUI

```shell
java -jar gui/target/feed-and-load-gui-1.0.0-SNAPSHOT-runner.jar
```

Pick the environment and scenario, the number of records, concurrency, rate and the scenario
parameters, then start. Failures are listed as they happen; after the run the summary is shown
and the full report can be saved as JSON.

## Scenarios

| Scenario | Endpoint | Parameters |
|---|---|---|
| `persons` | `POST /business/command/persons` | `email-domain` (default `cycrilabs.com`) |
| `projects` | `POST /business/command/projects` | – |
| `transactions` | `POST /business/command/accounting/accounts/{account-id}/transactions` | `account-id` (required), `category-id`, `from`, `to` (default: the last 90 days) |

Each run has a random four-character run tag. Combined with the record number it makes values
that must be unique, such as emails (`ada.lovelace.k3f912@cycrilabs.com`) and project identifier
patterns (`ACMK3F912`), unique across runs.

A new scenario implements `core/.../scenario/Scenario` and is added to `Scenarios`.

## Configuration

The `local` environment is configured by default (API `http://localhost:3333`, Keycloak
`http://localhost:8080`, realm `eam`, client `eam-js`, user `alice@maildrop.cc`). Further
environments, or overrides, go into `config/application.properties` in the working directory, or
into environment variables:

```properties
feed.default-environment=staging
feed.environments.staging.api-url=https://api.staging.example.com
feed.environments.staging.auth-url=https://login.staging.example.com
feed.environments.staging.realm=eam
feed.environments.staging.client-id=eam-js
feed.environments.staging.username=feeder@example.com
feed.environments.staging.password=${FEED_STAGING_PASSWORD}
```

Select an environment with `-e staging` on the command line, or in the GUI.

## Reports

`--report FILE` (CLI) or *Save report…* (GUI) writes the run as JSON: the request, the summary
(counts, duration, throughput, latency min/mean/p50/p95/p99/max), the counts per HTTP status and
every single request with its start time, status, duration and error. Further reports can be built
from that file.
