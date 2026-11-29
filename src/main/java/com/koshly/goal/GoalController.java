package com.koshly.goal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.koshly.access.AccessService;
import com.koshly.account.Account;
import com.koshly.account.AccountRepository;
import com.koshly.label.DefaultLabel;
import com.koshly.label.ItemLabelRepository;
import com.koshly.region.AccountCountry;
import com.koshly.user.UserService;

/**
 * /api/savings-goals: an amount to reach ("Emergency fund, $10,000 by Dec 2027"), measured
 * by the balances of the bank accounts chosen for it. Paid plans: making and changing goals
 * needs one while subscriptions are required; reading works always.
 *
 *   GET    /api/savings-goals        -> [{id, name, targetAmount, currency, targetDate, labelId,
 *                                         accountIds, saved, progress, remaining, monthlyNeeded}]
 *   POST   /api/savings-goals        {name, targetAmount, targetDate?, labelId?, accountIds[]} -> 201
 *   PUT    /api/savings-goals/{id}   same body
 *   DELETE /api/savings-goals/{id}   -> 204
 *
 * "saved" counts the chosen accounts that are still in use and in the goal's currency
 * ("Include in totals" only affects the dashboard's net balance, not goals). "monthlyNeeded" is what's left divided by the months to the date.
 */
@RestController
@RequestMapping("/api/savings-goals")
public class GoalController {

    static final int MAX_GOALS = 20;
    static final int MAX_ACCOUNTS_PER_GOAL = 10;
    static final String PAID_MESSAGE = "Savings goals are part of the paid plans. Upgrade to set one.";

    private final SavingsGoalRepository goals;
    private final AccountRepository accounts;
    private final ItemLabelRepository labels;
    private final AccountCountry accountCountry;
    private final UserService users;
    private final AccessService access;
    private final DefaultLabel defaultLabels;

    public GoalController(SavingsGoalRepository goals, AccountRepository accounts, ItemLabelRepository labels,
            AccountCountry accountCountry, UserService users, AccessService access, DefaultLabel defaultLabels) {
        this.defaultLabels = defaultLabels;
        this.goals = goals;
        this.accounts = accounts;
        this.labels = labels;
        this.accountCountry = accountCountry;
        this.users = users;
        this.access = access;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<GoalResponse> list(@AuthenticationPrincipal Jwt jwt) {
        Map<UUID, Account> mine = accountsOf(jwt);
        LocalDate today = users.today(jwt);
        return goals.findByUserIdOrderByNameAsc(jwt.getSubject()).stream()
                .map(g -> GoalResponse.from(g, mine, today))
                .toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public GoalResponse create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody GoalRequest request) {
        access.requirePaidPlan(jwt.getSubject(), PAID_MESSAGE);
        if (goals.countByUserId(jwt.getSubject()) >= MAX_GOALS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You can have up to " + MAX_GOALS + " goals.");
        }
        Map<UUID, Account> mine = accountsOf(jwt);
        check(jwt, request, mine);
        users.ensureUserExists(jwt);
        SavingsGoal goal = new SavingsGoal(jwt.getSubject(), accountCountry.of(jwt).currency());
        goal.apply(request, request.labelId() != null ? request.labelId() : defaultLabels.idFor(jwt));
        return GoalResponse.from(goals.save(goal), mine, users.today(jwt));
    }

    @PutMapping("/{id}")
    @Transactional
    public GoalResponse update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @Valid @RequestBody GoalRequest request) {
        access.requirePaidPlan(jwt.getSubject(), PAID_MESSAGE);
        SavingsGoal goal = find(jwt, id);
        Map<UUID, Account> mine = accountsOf(jwt);
        check(jwt, request, mine);
        goal.apply(request, request.labelId() != null ? request.labelId() : goal.getLabelId());
        goals.flush();
        return GoalResponse.from(goal, mine, users.today(jwt));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        access.requirePaidPlan(jwt.getSubject(), PAID_MESSAGE);
        goals.delete(find(jwt, id));
    }

    /** The person's cards, accounts and loans in use, in the account's country, by ID. */
    private Map<UUID, Account> accountsOf(Jwt jwt) {
        return accounts.findAllForUser(jwt.getSubject(), accountCountry.of(jwt).country()).stream()
                .collect(Collectors.toMap(Account::getId, Function.identity()));
    }

    /** The label and accounts must be the person's own; the accounts must be bank accounts. */
    private void check(Jwt jwt, GoalRequest request, Map<UUID, Account> mine) {
        if (request.labelId() != null && !labels.existsByIdAndUserId(request.labelId(), jwt.getSubject())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose one of your labels.");
        }
        for (UUID accountId : request.accountIds()) {
            Account a = mine.get(accountId);
            if (a == null || !Account.DEPOSITORY.equals(a.getType())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Choose your own bank accounts for a goal.");
            }
        }
    }

    private SavingsGoal find(Jwt jwt, UUID id) {
        return goals.findByIdAndUserId(id, jwt.getSubject())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Goal not found."));
    }

    public record GoalRequest(
            @NotBlank(message = "Name the goal, like Emergency fund.")
            @Size(max = 40, message = "A goal name can be at most 40 characters.")
            String name,
            @NotNull(message = "Enter the amount to save.")
            @DecimalMin(value = "0.01", message = "Enter the amount to save.")
            @DecimalMax(value = "999999999.99", message = "That amount looks too large.")
            @Digits(integer = 9, fraction = 2, message = "Use at most 2 decimal places.")
            BigDecimal targetAmount,
            LocalDate targetDate,
            UUID labelId,
            @NotNull(message = "Choose the accounts that count toward it.")
            @Size(min = 1, max = MAX_ACCOUNTS_PER_GOAL, message = "Choose 1 to 10 bank accounts.")
            List<UUID> accountIds) {
    }

    public record GoalResponse(
            UUID id,
            String name,
            BigDecimal targetAmount,
            String currency,
            LocalDate targetDate,
            UUID labelId,
            List<UUID> accountIds,
            BigDecimal saved,
            double progress,
            BigDecimal remaining,
            BigDecimal monthlyNeeded) {

        static GoalResponse from(SavingsGoal g, Map<UUID, Account> mine, LocalDate today) {
            BigDecimal saved = g.getAccountIds().stream()
                    .map(mine::get)
                    .filter(a -> a != null && g.getCurrency().equals(a.getCurrency()))
                    .map(Account::getBalance)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal remaining = g.getTargetAmount().subtract(saved).max(BigDecimal.ZERO);
            double progress = Math.min(1.0, saved.doubleValue() / g.getTargetAmount().doubleValue());
            BigDecimal monthly = null;
            if (g.getTargetDate() != null && remaining.signum() > 0 && g.getTargetDate().isAfter(today)) {
                long months = Math.max(1, ChronoUnit.MONTHS.between(today.withDayOfMonth(1),
                        g.getTargetDate().withDayOfMonth(1)));
                monthly = remaining.divide(BigDecimal.valueOf(months), 2, RoundingMode.UP);
            }
            return new GoalResponse(g.getId(), g.getName(), g.getTargetAmount(), g.getCurrency(), g.getTargetDate(),
                    g.getLabelId(), List.copyOf(g.getAccountIds()), saved, progress, remaining, monthly);
        }
    }
}
