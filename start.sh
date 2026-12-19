#!/usr/bin/env bash
# Starts the feed-and-load GUI or CLI from this repository, building it first if needed.
# Works from any directory: relative paths given to the CLI stay relative to the current one.
set -euo pipefail

readonly REQUIRED_JAVA=25
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
readonly ROOT

usage() {
    cat <<'EOF'
Usage: ./start.sh [--build] --gui
       ./start.sh [--build] --cli [ARGS...]

  --gui        Start the GUI.
  --cli ARGS   Run the CLI; everything after --cli is passed to it, e.g. --cli list.
  --build      Build first, even if the jar exists. Without it, the jar is built only if
               it is missing.
  -h, --help   Show this help.

The jars are built with ./mvnw. JAVA_HOME, or else java on the PATH, must be Java 25 or
newer. JAVA_OPTS is passed to java, and the environment to the application, e.g.
FEED_WORKSPACE=~/feed ./start.sh --gui

Examples:
  ./start.sh --gui
  ./start.sh --cli list
  ./start.sh --cli run persons -n 200
  ./start.sh --build --gui
EOF
}

fail() {
    echo "start.sh: $1" >&2
    exit "${2:-1}"
}

java_command() {
    if [ -n "${JAVA_HOME:-}" ]; then
        [ -x "$JAVA_HOME/bin/java" ] || fail "JAVA_HOME is $JAVA_HOME, but it has no bin/java"
        echo "$JAVA_HOME/bin/java"
    elif command -v java >/dev/null 2>&1; then
        echo java
    else
        fail "Java $REQUIRED_JAVA or newer is needed: install it, or set JAVA_HOME"
    fi
}

# The major version of the java command, e.g. 25 for "25.0.4", 8 for "1.8.0_402"
java_version() {
    local version
    version="$("$1" -version 2>&1 | sed -n 's/.* version "\([^"]*\)".*/\1/p' | head -n 1)"
    case "$version" in
        1.*) version="${version#1.}" ;;
    esac
    echo "${version%%[.+-]*}"
}

# The newest runner jar of the module, empty if there is none; the version is matched by
# pattern, so a version bump does not break it
find_jar() {
    local jar newest=""
    for jar in "$ROOT/$1/target/feed-and-load-$1-"*-runner.jar; do
        if [ -f "$jar" ] && { [ -z "$newest" ] || [ "$jar" -nt "$newest" ]; }; then
            newest="$jar"
        fi
    done
    echo "$newest"
}

build() {
    echo "Building the $1 with ./mvnw…" >&2
    "$ROOT/mvnw" -q -f "$ROOT/pom.xml" install -DskipTests -pl "$1" -am \
        || fail "The build failed, see the output above"
}

mode=""
force_build=false
while [ $# -gt 0 ]; do
    case "$1" in
        --gui) mode=gui; shift ;;
        --cli) mode=cli; shift; break ;;
        --build) force_build=true; shift ;;
        -h | --help) usage; exit 0 ;;
        *) usage >&2; fail "Unknown option: $1" 2 ;;
    esac
done
if [ -z "$mode" ]; then
    usage
    exit 0
fi

java="$(java_command)"
version="$(java_version "$java")"
if ! [ "$version" -ge "$REQUIRED_JAVA" ] 2>/dev/null; then
    fail "Java $REQUIRED_JAVA or newer is needed, but $java is ${version:-unknown}: install it, \
or set JAVA_HOME"
fi

jar="$(find_jar "$mode")"
if [ "$force_build" = true ] || [ -z "$jar" ]; then
    build "$mode"
    jar="$(find_jar "$mode")"
    [ -n "$jar" ] || fail "The build made no jar in $ROOT/$mode/target"
fi

# JAVA_OPTS is split into words on purpose, e.g. JAVA_OPTS="-Xmx1g -Dfeed.workspace=/data"
# shellcheck disable=SC2086
exec "$java" ${JAVA_OPTS:-} -jar "$jar" "$@"
