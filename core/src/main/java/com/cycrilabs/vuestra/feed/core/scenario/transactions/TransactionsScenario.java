package com.cycrilabs.vuestra.feed.core.scenario.transactions;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.cycrilabs.vuestra.accounting.api.transactions.entity.CreateTransactionDTO;
import com.cycrilabs.vuestra.accounting.api.transactions.entity.CreateTransactionItemDTO;
import com.cycrilabs.vuestra.accounting.api.transactions.entity.TransactionKind;
import com.cycrilabs.vuestra.accounting.api.transactions.entity.TransactionStatus;
import com.cycrilabs.vuestra.bpm.api.processes.entity.ProcessRequestDTO;
import com.cycrilabs.vuestra.bpm.api.processes.entity.ProcessRequestMetadataDTO;
import com.cycrilabs.vuestra.feed.core.scenario.FeedRequest;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioContext;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioParameter;

public class TransactionsScenario implements Scenario {
    public static final String ACCOUNT_ID = "account-id";
    public static final String CATEGORY_ID = "category-id";
    public static final String FROM = "from";
    public static final String TO = "to";

    private static final int DEFAULT_DAYS = 90;

    @Override
    public String id() {
        return "transactions";
    }

    @Override
    public String description() {
        return "Creates final purchase transactions with one item each in an account";
    }

    @Override
    public List<ScenarioParameter> parameters() {
        return List.of(
                ScenarioParameter.required(ACCOUNT_ID, "ID of the account to book into").uuid(),
                ScenarioParameter.optional(CATEGORY_ID, "ID of the category of the transactions",
                        null).uuid(),
                ScenarioParameter.optional(FROM,
                        "First issue date, defaults to " + DEFAULT_DAYS + " days ago", null).date(),
                ScenarioParameter.optional(TO, "Last issue date, defaults to today", null).date()
        );
    }

    @Override
    public Map<String, String> resolveParameters(final Map<String, String> given) {
        final Map<String, String> resolved = Scenario.super.resolveParameters(given);
        final LocalDate to = dateOr(resolved.get(TO), LocalDate.now(ZoneOffset.UTC));
        final LocalDate from = dateOr(resolved.get(FROM), to.minusDays(DEFAULT_DAYS));
        if (from.isAfter(to)) {
            throw new IllegalArgumentException(
                    "Parameter '%s' (%s) is after '%s' (%s)".formatted(FROM, from, TO, to));
        }
        resolved.put(FROM, from.toString());
        resolved.put(TO, to.toString());
        return resolved;
    }

    @Override
    public FeedRequest next(final ScenarioContext context) {
        final String description = context.faker().commerce().vendor();
        final BigDecimal amount = BigDecimal.valueOf(context.faker().number()
                .randomDouble(2, 30, 130)).setScale(2, RoundingMode.HALF_UP);
        final UUID categoryId = uuidOrNull(context.parameter(CATEGORY_ID));

        final CreateTransactionItemDTO item = new CreateTransactionItemDTO();
        item.setDescription(description);
        item.setAmount(amount);
        item.setCategoryId(categoryId);

        final CreateTransactionDTO transaction = new CreateTransactionDTO();
        transaction.setKind(TransactionKind.STANDARD);
        transaction.setStatus(TransactionStatus.FINAL);
        transaction.setDescription(description);
        transaction.setAmount(amount);
        transaction.setCategoryId(categoryId);
        transaction.setIssueDate(issueDate(context));
        transaction.setItems(List.of(item));

        final ProcessRequestDTO<CreateTransactionDTO> request = new ProcessRequestDTO<>();
        request.setData(transaction);
        request.setMetadata(new ProcessRequestMetadataDTO());
        return new FeedRequest(
                "/business/command/accounting/accounts/%s/transactions".formatted(
                        context.parameter(ACCOUNT_ID)), request);
    }

    private static LocalDateTime issueDate(final ScenarioContext context) {
        final LocalDate from = LocalDate.parse(context.parameter(FROM));
        final LocalDate to = LocalDate.parse(context.parameter(TO));
        final Instant issued = context.faker().timeAndDate().between(
                from.atStartOfDay().toInstant(ZoneOffset.UTC),
                to.atTime(LocalTime.MAX).toInstant(ZoneOffset.UTC));
        return LocalDateTime.ofInstant(issued, ZoneOffset.UTC);
    }

    private static LocalDate dateOr(final String value, final LocalDate fallback) {
        return value == null ? fallback : LocalDate.parse(value);
    }

    private static UUID uuidOrNull(final String value) {
        return value == null ? null : UUID.fromString(value);
    }
}
