package com.koshly.goal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

/** A row in savings_goal, with the accounts that count toward it (savings_goal_account). */
@Entity
@Table(name = "savings_goal")
public class SavingsGoal {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false, length = 128)
    private String userId;

    @Column(nullable = false, length = 40)
    private String name;

    @Column(name = "target_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal targetAmount;

    /** The account's country currency when it was made; only accounts in it count. */
    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "target_date")
    private LocalDate targetDate;

    @Column(name = "label_id")
    private UUID labelId;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "savings_goal_account", joinColumns = @JoinColumn(name = "goal_id"))
    @Column(name = "account_id", nullable = false)
    private Set<UUID> accountIds = new LinkedHashSet<>();

    protected SavingsGoal() {
        // for JPA
    }

    public SavingsGoal(String userId, String currency) {
        this.userId = userId;
        this.currency = currency;
    }

    /** labelId: the one chosen, or (none chosen) the goal's current or the default label. */
    void apply(GoalController.GoalRequest request, java.util.UUID labelId) {
        this.name = request.name().trim();
        this.targetAmount = request.targetAmount();
        this.targetDate = request.targetDate();
        this.labelId = labelId;
        this.accountIds.clear();
        if (request.accountIds() != null) {
            this.accountIds.addAll(request.accountIds());
        }
    }

    public UUID getId() {
        return id;
    }

    public String getUserId() {
        return userId;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getTargetAmount() {
        return targetAmount;
    }

    public String getCurrency() {
        return currency;
    }

    public LocalDate getTargetDate() {
        return targetDate;
    }

    public UUID getLabelId() {
        return labelId;
    }

    public Set<UUID> getAccountIds() {
        return accountIds;
    }
}
