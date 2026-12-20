package com.cycrilabs.vuestra.feed.core.scenario;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.cycrilabs.vuestra.feed.core.scenario.RequestTemplate.Header;
import com.cycrilabs.vuestra.feed.core.scenario.RequestTemplate.Let;
import com.cycrilabs.vuestra.feed.core.scenario.template.Template;
import com.cycrilabs.vuestra.feed.core.scenario.template.TemplateException;

/**
 * Reads scenarios written in the format of the IntelliJ HTTP client, so that they can be edited
 * and tried out there as well:
 *
 * <pre>
 * # @description Creates final purchase transactions
 * # @param account-id required uuid ID of the account to book into
 * # @param to date default={{$today}} Last issue date
 *
 * ### Categories to pick from, requested once
 * # @setup categories
 * GET /accounting/categories
 *
 * ### Created for every record
 * # @let amount = {{$random.float(30, 130) | round(2)}}
 * POST /business/command/accounting/accounts/{{account-id}}/transactions
 * Content-Type: application/json
 *
 * {"amount": {{amount}}, "categoryId": "{{categories | path('$[*].id') | pick}}"}
 * </pre>
 * <p>
 * Requests are separated by lines starting with {@code ###}. The tags are comments, so IntelliJ
 * ignores them: {@code @description} and {@code @param} describe the scenario, {@code @setup}
 * marks a request sent once before the first record whose JSON response is bound to the name,
 * and {@code @let} defines a value per record. A block with {@code @call SCENARIO [-n N]
 * [NAME=VALUE …]} instead of a request runs another scenario once before the first record; with
 * {@code @setup} its responses are bound to the name. At most one request is not a setup request;
 * it is sent for every record. A scenario without one is a playbook.
 * <p>
 * The called scenarios are not checked here, as only the file is known; see
 * {@link Catalog#check(Scenario)}.
 */
final class ScenarioParser {
    /**
     * Available to every template.
     */
    static final String API_URL = "apiUrl";

    private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_-]*");
    private static final Pattern TAG = Pattern.compile("^(?:#|//)\\s*@([A-Za-z-]+)\\s*(.*)$");
    private static final Pattern REQUEST_LINE = Pattern.compile(
            "^(GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS)\\s+(.+?)(?:\\s+HTTP/[0-9.]+)?$");
    private static final Pattern HEADER = Pattern.compile("^([A-Za-z0-9!#$%&'*+.^_`|~-]+):\\s*(.*)$");
    private static final Pattern LET = Pattern.compile("^(\\S+)\\s*=\\s*(.*)$");
    private static final Pattern ARGUMENT = Pattern.compile("^([^=\\s]+)=(.*)$", Pattern.DOTALL);

    private enum State {
        COMMENTS, HEADERS, BODY
    }

    /**
     * A request while it is being read.
     */
    private static final class Block {
        String setupName;
        final List<Let> lets = new ArrayList<>();
        final Set<String> letNames = new LinkedHashSet<>();
        int line;
        String method;
        Template url;
        final List<Header> headers = new ArrayList<>();
        final StringBuilder body = new StringBuilder();
        int bodyLine;
        int callLine;
        String callScenario;
        OptionalInt callCount = OptionalInt.empty();
        final Map<String, String> callArguments = new LinkedHashMap<>();
    }

    private final String id;
    private final List<String> lines;
    private String description = "";
    private final List<ScenarioParameter> parameters = new ArrayList<>();
    private final Map<String, Template> defaults = new LinkedHashMap<>();
    private final List<Step> setups = new ArrayList<>();
    private final List<RequestTemplate> requests = new ArrayList<>();
    /**
     * Parameters, setups and the API URL, i.e. what all requests can refer to.
     */
    private final Set<String> globals = new LinkedHashSet<>(Set.of(API_URL));

    private ScenarioParser(final String id, final String source) {
        this.id = id;
        this.lines = source.lines().toList();
    }

    /**
     * @throws IllegalArgumentException
     *         if the id cannot be a file name, e.g. because it contains a path
     */
    static void requireValidId(final String id) {
        if (!ID.matcher(id).matches()) {
            throw new IllegalArgumentException(
                    "Invalid scenario id '%s', use letters, digits, '.', '_' and '-'".formatted(id));
        }
    }

    static Scenario parse(final String id, final String origin, final String source) {
        requireValidId(id);
        final ScenarioParser parser = new ScenarioParser(id, source);
        try {
            parser.parse();
        } catch (final IllegalArgumentException e) {
            throw new TemplateException("Scenario '%s' (%s): %s".formatted(id, origin,
                    e.getMessage()), e);
        }
        return new Scenario(id, parser.description, origin, source, parser.parameters,
                parser.defaults, parser.setups,
                parser.requests.isEmpty() ? null : parser.requests.getFirst());
    }

    private void parse() {
        Block block = new Block();
        State state = State.COMMENTS;
        for (int index = 0; index < lines.size(); index++) {
            final String line = lines.get(index);
            final int number = index + 1;
            final String stripped = line.strip();

            if (stripped.startsWith("###")) {
                finish(block);
                block = new Block();
                state = State.COMMENTS;
                continue;
            }
            switch (state) {
                case COMMENTS -> {
                    if (stripped.isEmpty()) {
                        continue;
                    }
                    if (isComment(stripped)) {
                        tag(block, stripped, number);
                        continue;
                    }
                    requestLine(block, stripped, number);
                    state = State.HEADERS;
                }
                case HEADERS -> {
                    if (stripped.isEmpty()) {
                        state = State.BODY;
                    } else if (!isComment(stripped)) {
                        header(block, stripped, number);
                    }
                }
                case BODY -> body(block, line, stripped, number);
            }
        }
        finish(block);

        if (requests.size() > 1) {
            throw new IllegalArgumentException(("A scenario has at most one request without "
                    + "@setup, sent for every record, but has %d: in lines %s").formatted(
                    requests.size(), requests.stream()
                            .map(request -> String.valueOf(request.line()))
                            .collect(Collectors.joining(", "))));
        }
        if (requests.isEmpty() && setups.isEmpty()) {
            throw new IllegalArgumentException(
                    "A scenario needs a request, sent for every record, or a @call");
        }
    }

    private void tag(final Block block, final String line, final int number) {
        final Matcher matcher = TAG.matcher(line);
        if (!matcher.matches()) {
            return;
        }
        final String value = matcher.group(2).strip();
        switch (matcher.group(1)) {
            case "description" -> description = value;
            case "param" -> parameter(value, number);
            case "setup" -> {
                requireName(value, "@setup", number);
                requireUnused(value, block, number);
                block.setupName = value;
            }
            case "let" -> let(block, value, number);
            case "call" -> call(block, value, number);
            // Other tags, e.g. IntelliJ's @name or @no-log, do not matter here
            default -> {
            }
        }
    }

    /**
     * {@code # @param NAME [required] [uuid|date] [default=VALUE] DESCRIPTION}; a default may be
     * a template like {@code {{$today | minusDays(90)}}} or quoted.
     */
    private void parameter(final String declaration, final int number) {
        final ParameterReader reader = new ParameterReader(declaration);
        final String name = reader.word();
        requireName(name, "@param", number);
        requireUnused(name, null, number);

        boolean required = false;
        String type = null;
        String defaultValue = null;
        while (true) {
            if (reader.keyword("required")) {
                required = true;
            } else if (reader.keyword("optional")) {
                required = false;
            } else if (reader.keyword("uuid")) {
                type = "uuid";
            } else if (reader.keyword("date")) {
                type = "date";
            } else if (reader.startsWith("default=")) {
                defaultValue = reader.value(number);
            } else {
                break;
            }
        }
        if (required && defaultValue != null) {
            throw new IllegalArgumentException(
                    "Line %d: parameter '%s' is required, so it cannot have a default".formatted(
                            number, name));
        }

        ScenarioParameter parameter = required
                ? ScenarioParameter.required(name, reader.rest())
                : ScenarioParameter.optional(name, reader.rest(), defaultValue);
        if ("uuid".equals(type)) {
            parameter = parameter.uuid();
        } else if ("date".equals(type)) {
            parameter = parameter.date();
        }
        if (defaultValue != null) {
            final Template template = Template.parse(defaultValue, number);
            // Defaults are resolved before the run, so only the parameters before are known
            template.validate(parameters.stream().map(ScenarioParameter::name)
                    .collect(Collectors.toSet()));
            defaults.put(name, template);
        }
        parameters.add(parameter);
        globals.add(name);
    }

    /**
     * {@code # @call SCENARIO [-n N] [NAME=VALUE …]}; a value is a word, quoted, or may contain
     * {@code {{…}}} placeholders with spaces.
     */
    private void call(final Block block, final String declaration, final int number) {
        if (block.callScenario != null) {
            throw new IllegalArgumentException(
                    "Line %d: a block can only have one @call, separate them with ###".formatted(
                            number));
        }
        final ParameterReader reader = new ParameterReader(declaration);
        final String scenario = reader.word();
        if (scenario.isEmpty()) {
            throw new IllegalArgumentException(
                    "Line %d: expected '@call SCENARIO [-n N] [NAME=VALUE …]'".formatted(number));
        }
        try {
            requireValidId(scenario);
        } catch (final IllegalArgumentException e) {
            throw new IllegalArgumentException("Line %d: %s".formatted(number, e.getMessage()), e);
        }
        block.callScenario = scenario;
        block.callLine = number;
        while (!reader.rest().isEmpty()) {
            if (reader.keyword("-n")) {
                block.callCount = OptionalInt.of(count(reader.word(), number));
                continue;
            }
            final String argument = reader.argument(number);
            final Matcher matcher = ARGUMENT.matcher(argument);
            if (!matcher.matches()) {
                throw new IllegalArgumentException(
                        "Line %d: expected an argument like 'name=value' but got '%s'".formatted(
                                number, argument));
            }
            if (block.callArguments.put(matcher.group(1), unquote(matcher.group(2))) != null) {
                throw new IllegalArgumentException("Line %d: the argument '%s' is given twice"
                        .formatted(number, matcher.group(1)));
            }
        }
    }

    private static int count(final String value, final int number) {
        try {
            final int count = Integer.parseInt(value);
            if (count >= 1) {
                return count;
            }
        } catch (final NumberFormatException e) {
            // Reported below
        }
        throw new IllegalArgumentException(
                "Line %d: -n needs a number of records of at least 1, got '%s'".formatted(number,
                        value));
    }

    private static String unquote(final String value) {
        if (value.length() >= 2 && (value.startsWith("\"") && value.endsWith("\"")
                || value.startsWith("'") && value.endsWith("'"))) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private void let(final Block block, final String definition, final int number) {
        final Matcher matcher = LET.matcher(definition);
        if (!matcher.matches()) {
            throw new IllegalArgumentException(
                    "Line %d: expected '@let name = value' but got '@let %s'".formatted(number,
                            definition));
        }
        final String name = matcher.group(1);
        requireName(name, "@let", number);
        requireUnused(name, block, number);
        final Template value = Template.parse(matcher.group(2), number);
        value.validate(visible(block));
        block.lets.add(new Let(name, value));
        block.letNames.add(name);
    }

    private void requestLine(final Block block, final String line, final int number) {
        if (block.callScenario != null) {
            throw new IllegalArgumentException(("Line %d: a block with @call has no request, "
                    + "separate the request with ###").formatted(number));
        }
        final Matcher matcher = REQUEST_LINE.matcher(line);
        if (matcher.matches()) {
            block.method = matcher.group(1);
            block.url = Template.parse(matcher.group(2), number);
        } else if (line.startsWith("/") || line.startsWith("http") || line.startsWith("{{")) {
            block.method = "GET";
            block.url = Template.parse(line, number);
        } else {
            throw new IllegalArgumentException(
                    "Line %d: expected a request like 'POST /business/command/persons' but got '%s'"
                            .formatted(number, line));
        }
        block.line = number;
        block.url.validate(visible(block));
    }

    private void header(final Block block, final String line, final int number) {
        final Matcher matcher = HEADER.matcher(line);
        if (!matcher.matches()) {
            throw new IllegalArgumentException(("Line %d: expected a header like 'Content-Type: "
                    + "application/json' or an empty line before the body, but got '%s'").formatted(
                    number, line));
        }
        final Template value = Template.parse(matcher.group(2), number);
        value.validate(visible(block));
        block.headers.add(new Header(matcher.group(1), value));
    }

    private void body(final Block block, final String line, final String stripped,
            final int number) {
        if (stripped.startsWith("> ") || stripped.startsWith(">{%")) {
            throw new IllegalArgumentException(("Line %d: response handler scripts are not "
                    + "supported, use a @setup request and the path filter instead").formatted(
                    number));
        }
        if (stripped.startsWith("< ")) {
            throw new IllegalArgumentException(
                    "Line %d: bodies read from files are not supported, write the body inline"
                            .formatted(number));
        }
        if (stripped.startsWith("<> ")) {
            // A reference to a response IntelliJ saved
            return;
        }
        if (block.body.isEmpty()) {
            if (stripped.isEmpty()) {
                return;
            }
            block.bodyLine = number;
        }
        block.body.append(line).append('\n');
    }

    private void finish(final Block block) {
        if (block.callScenario != null) {
            finishCall(block);
            return;
        }
        if (block.method == null) {
            if (block.setupName != null || !block.lets.isEmpty()) {
                throw new IllegalArgumentException(
                        "@setup '%s' and @let need a request or @call after them".formatted(
                                block.setupName == null ? "" : block.setupName));
            }
            return;
        }
        final String bodyText = block.body.toString().stripTrailing();
        final Template body = bodyText.isEmpty() ? null : Template.parse(bodyText, block.bodyLine);
        if (body != null) {
            body.validate(visible(block));
        }
        final RequestTemplate request = new RequestTemplate(block.setupName, block.line,
                block.lets, block.method, block.url, block.headers, body);
        if (request.isSetup()) {
            setups.add(request);
            globals.add(block.setupName);
        } else {
            requests.add(request);
        }
    }

    private void finishCall(final Block block) {
        final Map<String, Template> arguments = new LinkedHashMap<>();
        block.callArguments.forEach((name, value) -> {
            final Template template = Template.parse(value, block.callLine);
            template.validate(visible(block));
            arguments.put(name, template);
        });
        setups.add(new ScenarioCall(block.setupName, block.callLine, block.lets,
                block.callScenario, block.callCount, arguments));
        if (block.setupName != null) {
            globals.add(block.setupName);
        }
    }

    private Set<String> visible(final Block block) {
        final Set<String> names = new HashSet<>(globals);
        names.addAll(block.letNames);
        return names;
    }

    private static void requireName(final String name, final String tag, final int number) {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException(
                    "Line %d: %s needs a name of letters, digits, '_' and '-', got '%s'".formatted(
                            number, tag, name));
        }
    }

    private void requireUnused(final String name, final Block block, final int number) {
        if (globals.contains(name) || block != null && block.letNames.contains(name)) {
            throw new IllegalArgumentException(
                    "Line %d: '%s' is already defined".formatted(number, name));
        }
    }

    private static boolean isComment(final String line) {
        return line.startsWith("#") || line.startsWith("//");
    }

    /**
     * Reads the words of a {@code @param} declaration.
     */
    private static final class ParameterReader {
        private final String text;
        private int position;

        ParameterReader(final String text) {
            this.text = text;
        }

        String word() {
            skipSpaces();
            final int start = position;
            while (position < text.length() && !Character.isWhitespace(text.charAt(position))) {
                position++;
            }
            return text.substring(start, position);
        }

        boolean keyword(final String keyword) {
            skipSpaces();
            final int end = position + keyword.length();
            if (text.startsWith(keyword, position)
                    && (end == text.length() || Character.isWhitespace(text.charAt(end)))) {
                position = end;
                return true;
            }
            return false;
        }

        boolean startsWith(final String prefix) {
            skipSpaces();
            if (text.startsWith(prefix, position)) {
                position += prefix.length();
                return true;
            }
            return false;
        }

        /**
         * @return a {@code {{…}}} template, a quoted value or a single word
         */
        String value(final int number) {
            if (text.startsWith("{{", position)) {
                final int end = text.indexOf("}}", position);
                if (end < 0) {
                    throw new IllegalArgumentException(
                            "Line %d: the default is not closed with '}}'".formatted(number));
                }
                final String value = text.substring(position, end + 2);
                position = end + 2;
                return value;
            }
            if (position < text.length()
                    && (text.charAt(position) == '"' || text.charAt(position) == '\'')) {
                final char quote = text.charAt(position);
                final int end = text.indexOf(quote, position + 1);
                if (end < 0) {
                    throw new IllegalArgumentException(
                            "Line %d: the default is missing its closing %s".formatted(number,
                                    quote));
                }
                final String value = text.substring(position + 1, end);
                position = end + 1;
                return value;
            }
            return word();
        }

        /**
         * @return a word, or text up to the next space outside quotes and {@code {{…}}}
         */
        String argument(final int number) {
            skipSpaces();
            final int start = position;
            char quote = 0;
            while (position < text.length()) {
                final char c = text.charAt(position);
                if (quote != 0) {
                    if (c == quote) {
                        quote = 0;
                    }
                    position++;
                } else if (text.startsWith("{{", position)) {
                    final int end = text.indexOf("}}", position);
                    if (end < 0) {
                        throw new IllegalArgumentException(
                                "Line %d: '{{' is not closed with '}}'".formatted(number));
                    }
                    position = end + 2;
                } else if (Character.isWhitespace(c)) {
                    break;
                } else {
                    if (c == '"' || c == '\'') {
                        quote = c;
                    }
                    position++;
                }
            }
            if (quote != 0) {
                throw new IllegalArgumentException(
                        "Line %d: the value is missing its closing %s".formatted(number, quote));
            }
            return text.substring(start, position);
        }

        String rest() {
            skipSpaces();
            return text.substring(position).strip();
        }

        private void skipSpaces() {
            while (position < text.length() && Character.isWhitespace(text.charAt(position))) {
                position++;
            }
        }
    }
}
