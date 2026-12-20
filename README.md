# feed-and-load

Feeds generated data via a REST API, e.g. to fill a local installation with persons, projects and transactions.

## Modules

| Module | What it is |
|---|---|
| `core` | The runner: Keycloak login, `.http` scenario files whose placeholders are filled in with [Datafaker](https://www.datafaker.net/) and data from the server, concurrency and rate limiting on virtual threads, and the run report. Plain Java. |
| `cli` | Quarkus + picocli command line around the core. |
| `gui` | Quarkus + [Quarkus Desktop](https://github.com/quarkiverse/quarkus-desktop) Swing window around the core. |

## Building

Java 25 is needed; Maven comes with the Maven wrapper, which downloads it on first use:

```shell
./mvnw install
```

This produces two executable jars:

- `cli/target/feed-and-load-cli-<version>-runner.jar`
- `gui/target/feed-and-load-gui-<version>-runner.jar`

## Starting

`start.sh` starts the GUI or the CLI, and builds the jar first if it is missing (Linux and macOS;
on Windows, use `mvnw.cmd install` and `java -jar`):

```shell
./start.sh --gui                       # the GUI
./start.sh --cli list                  # the CLI; everything after --cli goes to it
./start.sh --build --gui               # build first, e.g. after pulling changes
```

It works from any directory, so relative paths given to the CLI stay relative to the current one.
It checks for Java 25 (`JAVA_HOME`, or else `java` on the `PATH`), and passes `JAVA_OPTS` to
`java` and the environment, e.g. `FEED_WORKSPACE`, to the application.

## Command line

```shell
alias feed-and-load="$PWD/start.sh --cli"

feed-and-load list                                    # scenarios, their parameters, environments
feed-and-load run persons -n 200                      # 200 persons, 10 requests in flight
feed-and-load run projects -n 50 -c 2 -r 5            # at most 2 in flight and 5 per second
feed-and-load run transactions -n 100 -P account-id=<uuid> -P from=2025-01-01 -P to=2025-03-31 \
  --report target/reports/transactions.json
feed-and-load run ./contracts.http -n 10              # a scenario file that is not imported
feed-and-load run seed-all                            # a playbook runs once, without -n

feed-and-load render persons -n 3                     # print the requests instead of sending them
feed-and-load scenario import contracts.http          # copy into the scenarios directory
feed-and-load scenario import -g policies policy.http # into a group, i.e. a folder
feed-and-load scenario export persons -o persons.http # write a scenario to a file
feed-and-load scenario delete contracts
feed-and-load --workspace ./feed list                 # scenarios and environments of another workspace
```

`render` sends only the setup requests of a scenario (see below), so it needs no login for a
scenario without them. It does not run the calls of a scenario, as they create data; the
placeholders using their responses are left as they are, and it says which calls it left out.

While a run goes on, the progress shows the throughput of the last 20 seconds and the time left
at that throughput, e.g. `4200/10000 (42%)  ok 4198  failed 2  85/s, about 1m08s left`. The GUI
shows the same in its progress bar. The estimate appears after a few seconds, once the run has
warmed up.

The exit code is `0` when all requests succeeded, `3` when some failed, `2` for invalid arguments
and `1` when the run could not start (e.g. the login failed). Ctrl+C stops starting new requests,
waits for those in flight and still prints the summary.

## GUI

```shell
./start.sh --gui
```

During development, start it in Quarkus dev mode instead, which reloads changes to the `gui`
sources. `core` is taken from the local Maven repository, so install it first and again after
changing it:

```shell
./mvnw install -DskipTests -pl core
./mvnw -f gui/pom.xml quarkus:dev                     # q in the terminal quits
```

Pick the environment and scenario, the number of records, concurrency, rate and the scenario
parameters, then start. Failures are listed as they happen, and so are the calls of other
scenarios; after the run the summary is shown and the full report can be saved as JSON. For a
playbook the number of records is disabled, as it runs once.

The *Scenarios* tab lists the scenarios by group and edits their files: new, import, export, save,
*Move…* to another group, delete, and *Preview*, which fills in one request with the environment
and parameters of the *Run* tab. Like `render`, it does not run the calls of the scenario; a
request with placeholders left from them cannot be sent.
*Refresh* in the preview fills in the request of the next record, with new generated values,
without sending the setup requests again. Choosing another *Environment* in the preview logs in
there and sends the setup requests again before filling in the request; if that fails or the
login is cancelled, the preview stays on its environment. The *Run* tab keeps its own.
Saving checks the file first; invalid files are listed with their error.

The *Environments* tab lists the environments and edits their files (see
[Environments](#environments)): new, duplicate, save, delete, *Test login*, which logs in with the
values in the form, saved or not, and *Log out*. A login is kept until the window closes, so the
browser login, or a password that is not stored, is needed once per environment only. A rejected
login is forgotten, so the next run asks for the password again.

The window title shows the workspace (see [Configuration](#configuration)). *File › Open
workspace…* (Ctrl+O, ⌘O on macOS) switches to another directory, which all tabs then show, and
the GUI opens it again at the next start. A workspace set
with `feed.workspace` or `FEED_WORKSPACE` takes precedence over the one opened last. Switching is
not possible during a run, and unsaved changes in the editors are asked about first. Logins are
kept for environments that are the same in both workspaces; entered passwords are forgotten, as an
environment of the same name may be another server.

## Scenarios

A scenario is a `.http` file in the format of the
[IntelliJ HTTP client](https://www.jetbrains.com/help/idea/http-client-in-product-code-editor.html),
so it can be written and tried out there as well. No scenarios come with the tool: they are the
files in `scenarios` in the workspace, `~/.feed-and-load` by default (see
[Configuration](#configuration)), and the scenario id is the file name. The files are read for
every command, so changes made in IntelliJ need no restart.

The folders in the scenarios directory are groups, which the GUI and `list` show the scenarios
under; files directly in the directory are ungrouped, and deeper folders are ignored. The id does
not include the group, so `run policy-1000` works in whatever group the file is, and moving it to
another folder keeps its id. Files of the same name in two groups are reported as invalid until
one of them is removed.

```text
~/.feed-and-load/scenarios
├── policies
│   ├── policy-1000.http
│   └── task-1000.http
└── read-project.http
```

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
| `@call SCENARIO [-n N] [NAME=VALUE …]` | Instead of a request: runs another scenario before the first record, see [Calls and playbooks](#calls-and-playbooks) |

At most one request has no `@setup`: it is sent for every record. A file without one is a
playbook, see below. Its URL is a path of the API,
or an absolute URL, e.g. `{{apiUrl}}/…`. JSON is the default content type, and placeholders
within a JSON body are escaped, so `"{{name}}"` stays valid JSON when the name has quotes.

### Calls and playbooks

A block with `@call` instead of a request runs another scenario once, before the first record,
e.g. to seed the data the records refer to. With `@setup NAME` the response is available as
`NAME`:

```http
# @description Contracts for freshly seeded persons and an account
# @param currency default=EUR

### Seeds the persons
# @setup persons
# @call create-person -n 20

### Seeds an account owned by one of them
# @setup account
# @call create-account owner-id={{persons | pick | path('$.id')}} currency={{currency}}

### Sent for every record
POST /business/command/accounts/{{account | path('$.id')}}/contracts

{"holderId": "{{persons | pick | path('$.id')}}"}
```

- `SCENARIO` is a scenario id, in any group. The arguments are its parameters and may use
  placeholders of the calling scenario: its parameters, `@let`s of the block and earlier setup
  requests and calls. Quote a value with spaces, unless they are within `{{…}}`.
- The response is that of the request for the records of the called scenario. Without `-n` one
  record is created and its JSON response is the value; with `-n N` the value is the array of the
  responses of all records, in their order, so `pick` and `path('$[*].id')` work on it.
- Setup requests and calls run in the order of the file. The called scenarios use the login,
  concurrency and rate of the run. If a call fails, i.e. one of its setup requests or records, the
  run stops before its first record.
- Called scenarios may call others. Unknown scenarios, unknown or missing parameters and calls
  that come back to a scenario are reported with their line when the scenario is loaded.
- The summary and the JSON report include the report of each call.

A scenario without a request for the records is a playbook: it runs its setup requests and
calls once, so `run` takes no `-n` for it. Called by another scenario, its value is that of its
last setup request or call, and `-n` is not allowed there either:

```http
# @description Seeds everything the contracts need

### Seeds the persons
# @setup persons
# @call create-person -n 20

### Its account is the value of the playbook
# @call create-account owner-id={{persons | pick | path('$.id')}}
```

IntelliJ ignores the `@call` blocks, as they are comments; its `run` command is not used, as it
cannot hand responses on and its relative paths break when a file moves to another group.

### Placeholders

| Placeholder | Value |
|---|---|
| `{{name}}` | A parameter, `@let`, `@setup` response or `apiUrl` |
| `{{$random.name.firstName}}`, `{{$random.company.name}}`, `{{$random.number.numberBetween(1, 10)}}` | Any [Datafaker](https://www.datafaker.net/documentation/providers/) provider and method, as in IntelliJ |
| `{{$random.expression("#{Name.first_name} #{numerify '###'}")}}` | A Datafaker expression |
| `{{$random.integer(from, to)}}`, `{{$random.float(from, to)}}` | A number from `from` (inclusive) to `to` (exclusive) |
| `{{$random.oneOf('A', 'B', 'C')}}` | One of the values |
| `{{$random.date(from, to)}}`, `{{$random.dateTime(from, to)}}` | A date, or a date and time in UTC in whole seconds, between two dates (inclusive) |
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

The scenario and environment files are kept in the workspace, `~/.feed-and-load` by default:

```text
~/.feed-and-load
├── scenarios      the .http scenario files, see Scenarios
└── environments   the environment files, see Environments
```

`feed.workspace` (or `FEED_WORKSPACE`) points elsewhere, e.g. to a directory in a Git repository
that the team shares, and the CLI's `--workspace` (`-w`) overrides it for one command:

```shell
feed-and-load --workspace ~/projects/policies/feed list
FEED_WORKSPACE=~/projects/policies/feed ./start.sh --gui
```

`list` and the GUI show the workspace in use; the GUI can also switch to another one (see
[GUI](#gui)). The directories are created when the first file is written.
`feed.scenarios-dir` (`FEED_SCENARIOS_DIR`) and `feed.environments-dir` (`FEED_ENVIRONMENTS_DIR`)
put one of the two directories elsewhere; they take precedence over the workspace, also over
`--workspace`.

### Environments

The `local` environment is configured by default (API `http://localhost:3333`, Keycloak
`http://localhost:8080`, realm `eam`, client `eam-js`, user `alice@maildrop.cc`). Further
environments are created in the GUI's *Environments* tab, which writes one file per environment to
`environments` in the workspace, e.g. `staging.properties`:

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
