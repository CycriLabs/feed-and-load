# feed-and-load

Feeds generated data via a REST API, e.g. to fill a local installation with persons, projects and transactions.

## Modules

| Module | What it is |
|---|---|
| `core` | The runner: Keycloak login, `.http` scenario files whose placeholders are filled in with [Datafaker](https://www.datafaker.net/) and data from the server, concurrency and rate limiting on virtual threads, and the run report. Plain Java. |
| `cli` | Quarkus + picocli command line around the core. |
| `gui` | Quarkus + [Quarkus Desktop](https://github.com/quarkiverse/quarkus-desktop) Swing window around the core. |

## Building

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
feed-and-load run ./contracts.http -n 10              # a scenario file that is not imported

feed-and-load render persons -n 3                     # print the requests instead of sending them
feed-and-load scenario import contracts.http          # copy into the scenarios directory
feed-and-load scenario export persons -o persons.http # also works for bundled scenarios
feed-and-load scenario delete contracts
```

`render` sends only the setup requests of a scenario (see below), so it needs no login for a
scenario without them.

The exit code is `0` when all requests succeeded, `3` when some failed, `2` for invalid arguments
and `1` when the run could not start (e.g. the login failed). Ctrl+C stops starting new requests,
waits for those in flight and still prints the summary.

## GUI

```shell
java -jar gui/target/feed-and-load-gui-1.0.0-SNAPSHOT-runner.jar
```

During development, start it in Quarkus dev mode instead, which reloads changes to the `gui`
sources. `core` is taken from the local Maven repository, so install it first and again after
changing it:

```shell
mvn install -DskipTests -pl core
mvn -f gui/pom.xml quarkus:dev                        # q in the terminal quits
```

Pick the environment and scenario, the number of records, concurrency, rate and the scenario
parameters, then start. Failures are listed as they happen; after the run the summary is shown
and the full report can be saved as JSON.

The *Scenarios* tab lists the scenarios and edits their files: new, import, export, save, delete,
and *Preview*, which fills in one request with the environment and parameters of the *Run* tab.
Saving checks the file first; invalid files are listed with their error.

The *Environments* tab lists the environments and edits their files (see
[Environments](#environments)): new, duplicate, save, delete, *Test login*, which logs in with the
values in the form, saved or not, and *Log out*. A login is kept until the window closes, so the
browser login, or a password that is not stored, is needed once per environment only. A rejected
login is forgotten, so the next run asks for the password again.

## Scenarios

A scenario is a `.http` file in the format of the
[IntelliJ HTTP client](https://www.jetbrains.com/help/idea/http-client-in-product-code-editor.html),
so it can be written and tried out there as well. Three come with the tool:

| Scenario | Endpoint | Parameters |
|---|---|---|
| `persons` | `POST /business/command/persons` | `email-domain` (default `cycrilabs.com`) |
| `projects` | `POST /business/command/projects` | – |
| `transactions` | `POST /business/command/accounting/accounts/{account-id}/transactions` | `account-id` (required), `category-id`, `to` (default: today), `from` (default: 90 days before `to`) |

Further scenarios are files in `~/.feed-and-load/scenarios` (see [Configuration](#configuration)),
the scenario id is the file name. A file named like a bundled scenario replaces it; deleting the
file brings the bundled one back. The files are read for every command, so changes made in
IntelliJ need no restart.

### Format

```http
# @description Creates contracts for random natural persons
# @param account-id required uuid ID of the account
# @param to date default={{$today}} Last start date
# @param from date default={{to | minusDays(30)}} First start date

### Persons to pick from, requested once before the first record
# @setup persons
GET /business/query/persons?size=200

### The request sent for every record
# @let holder = {{persons | path('$.content[?(@.type == "NATURAL")]') | pick}}
# @let amount = {{$random.float(100, 5000) | round(2)}}
POST /business/command/accounts/{{account-id}}/contracts
Content-Type: application/json

{
  "data": {
    "holderId": "{{holder | path('$.id')}}",
    "holderName": "{{holder | path('$.lastName') | upper}}",
    "reference": "C-{{$unique | upper}}",
    "amount": {{amount}},
    "start": "{{$random.date(from, to)}}",
    "note": {{$random.oneOf('urgent', null) | json}}
  },
  "metadata": {}
}
```

(The endpoints are made up.) Requests are separated by `###`. The `@` tags are comments, so
IntelliJ ignores them:

| Tag | Meaning |
|---|---|
| `@description TEXT` | Shown by `list` and in the GUI |
| `@param NAME [required] [uuid\|date] [default=VALUE] DESCRIPTION` | A parameter, given with `-P NAME=VALUE`. A default may be a placeholder and refer to the parameters before it; quote it if it has spaces. |
| `@setup NAME` | The request is sent once before the first record; its JSON response is available as `NAME`. A failing setup request stops the run before the first record. |
| `@let NAME = VALUE` | A value per record, e.g. to use the same generated name twice |

Exactly one request has no `@setup`: it is sent for every record. Its URL is a path of the API,
or an absolute URL, e.g. `{{apiUrl}}/…`. JSON is the default content type, and placeholders
within a JSON body are escaped, so `"{{name}}"` stays valid JSON when the name has quotes.

### Placeholders

| Placeholder | Value |
|---|---|
| `{{name}}` | A parameter, `@let`, `@setup` response or `apiUrl` |
| `{{$random.name.firstName}}`, `{{$random.company.name}}`, `{{$random.number.numberBetween(1, 10)}}` | Any [Datafaker](https://www.datafaker.net/documentation/providers/) provider and method, as in IntelliJ |
| `{{$random.expression("#{Name.first_name} #{numerify '###'}")}}` | A Datafaker expression |
| `{{$random.integer(from, to)}}`, `{{$random.float(from, to)}}` | A number from `from` (inclusive) to `to` (exclusive) |
| `{{$random.oneOf('A', 'B', 'C')}}` | One of the values |
| `{{$random.date(from, to)}}`, `{{$random.dateTime(from, to)}}` | A date, or a date and time in UTC, between two dates (inclusive) |
| `{{$random.uuid}}`, `{{$random.alphabetic(n)}}`, `{{$random.alphanumeric(n)}}`, `{{$random.hexadecimal(n)}}`, `{{$random.email}}` | As in IntelliJ |
| `{{$uuid}}`, `{{$timestamp}}`, `{{$isoTimestamp}}`, `{{$randomInt}}`, `{{$today}}` | As in IntelliJ, plus today's date |
| `{{$unique}}`, `{{$runTag}}`, `{{$sequence}}` | Each run has a random four-character run tag; with the record number it makes values that must be unique, such as emails (`ada.lovelace.k3f912@cycrilabs.com`), unique across runs |

Filters are applied with `|`:

| Filter | Result |
|---|---|
| `path('$.content[*].id')` | Selects from JSON with JSONPath: `.name`, `['name']`, `[0]`, `[-1]`, `[*]`, `.*` and filters like `[?(@.type == 'X')]` or `!=`. A wildcard or filter gives an array. |
| `pick`, `pick(0)`, `pick(-1)` | A random element of an array, or the one at the index |
| `json` | The value as JSON: strings quoted, `null` for nothing, objects as they are |
| `slug`, `upper`, `lower`, `trim`, `urlencode` | Text conversions; `slug` keeps ASCII letters and digits |
| `letters(3, 'PRJ')` | Up to three leading letters, uppercase, or the fallback |
| `round(2)` | A number with two decimals |
| `plusDays(n)`, `minusDays(n)` | Date arithmetic |
| `default('x')` | The value, or `x` if it is empty |

Typos in variable, function and filter names are reported with their line when a scenario is
loaded. IntelliJ's JavaScript response handlers (`> {% … %}`) are not supported; use `@setup` and
`path` instead.

## Configuration

The scenario files are read from `~/.feed-and-load/scenarios`; `feed.scenarios-dir` (or
`FEED_SCENARIOS_DIR`) points elsewhere, e.g. to a directory in a Git repository.

### Environments

The `local` environment is configured by default (API `http://localhost:3333`, Keycloak
`http://localhost:8080`, realm `eam`, client `eam-js`, user `alice@maildrop.cc`). Further
environments are created in the GUI's *Environments* tab, which writes one file per environment to
`~/.feed-and-load/environments` (`feed.environments-dir`), e.g. `staging.properties`:

```properties
api-url=https://api.staging.example.com
auth-url=https://login.staging.example.com
realm=eam
client-id=eam-js
auth=browser
```

The CLI reads the same files: `-e staging`. A file named like a configured environment replaces
it; deleting the file brings the configured one back. The files are readable by their owner only,
as they may contain a password.

Environments can also be configured, or overridden, in `config/application.properties` in the
working directory, or with environment variables, using the same keys:

```properties
feed.default-environment=staging
feed.environments.staging.api-url=https://api.staging.example.com
feed.environments.staging.auth-url=https://login.staging.example.com
feed.environments.staging.realm=eam
feed.environments.staging.client-id=eam-js
feed.environments.staging.username=feeder@example.com
feed.environments.staging.password=${FEED_STAGING_PASSWORD}
```

### Login

| `auth` | How the tool logs in | Keycloak client |
|---|---|---|
| `password` (default) | Sends `username` and `password` to Keycloak (resource owner password grant). Without a stored `password`, the GUI asks for it at the first login and keeps it until the window closes; the CLI asks on the terminal. | *Direct access grants* enabled |
| `browser` | Opens Keycloak's login page in the browser (authorization code grant with PKCE) and receives the redirect on a local port. No password is known to the tool; `username` is optional and filled into the login form. The tokens are renewed with the refresh token while the Keycloak session lasts. The CLI also prints the login URL, in case the browser does not open. | Valid redirect URI `http://localhost/*`, which Keycloak accepts for any port, or `http://localhost:<port>/*` with a fixed `redirect-port` |

In the GUI, *Remember* decides whether the password goes into the environment file, in plain text,
or is asked for once per session.

## Reports

`--report FILE` (CLI) or *Save report…* (GUI) writes the run as JSON: the request, the summary
(counts, duration, throughput, latency min/mean/p50/p95/p99/max), the counts per HTTP status and
every single request with its start time, status, duration and error. Further reports can be built
from that file.
