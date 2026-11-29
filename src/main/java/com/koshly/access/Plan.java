package com.koshly.access;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Koshly's plans, and what each includes. The single place to change a price or a limit.
 *
 * <ul>
 *   <li><b>Basic</b> (free): things added by hand, up to 1 bank account, 2 credit cards and 1
 *       loan (koshly.free-tier.*), the home country only, no bank linking. Everyone lands here
 *       after the free trial unless they subscribe.</li>
 *   <li><b>Premium</b> ($7.99 a month): up to 3 banks linked, everything else unlimited, one
 *       country. New people get it free for {@link #TRIAL_DAYS} days.</li>
 *   <li><b>Premium Plus</b> ($12.99 a month): 2 countries (US and Canada homes) and up to 5
 *       banks linked in total across them.</li>
 * </ul>
 * Prices are the same number in US and Canadian dollars for now.
 */
public enum Plan {

    BASIC("basic", 0, BigDecimal.ZERO, 1, 0, List.of()),
    PREMIUM("premium", 1, new BigDecimal("7.99"), 1, 3, List.of(
            Feature.BANK_LINKING, Feature.BILL_TRACKING, Feature.SPEND_AND_INCOME, Feature.BUDGETS,
            Feature.CREDIT_SCORE, Feature.EDUCATION, Feature.FAMILY_LABELS, Feature.SAVINGS_GOALS,
            Feature.UNLIMITED_ITEMS)),
    PREMIUM_PLUS("premium_plus", 2, new BigDecimal("12.99"), 2, 5, List.of(
            Feature.BANK_LINKING, Feature.BILL_TRACKING, Feature.SPEND_AND_INCOME, Feature.BUDGETS,
            Feature.CREDIT_SCORE, Feature.EDUCATION, Feature.FAMILY_LABELS, Feature.SAVINGS_GOALS,
            Feature.UNLIMITED_ITEMS, Feature.SECOND_COUNTRY));

    /** Length of the free Premium trial for new people. */
    public static final int TRIAL_DAYS = 7;

    private final String code;
    private final int rank;
    private final BigDecimal monthlyPrice;
    private final int maxCountries;
    private final int maxBanks;
    private final List<Feature> features;

    Plan(String code, int rank, BigDecimal monthlyPrice, int maxCountries, int maxBanks, List<Feature> features) {
        this.code = code;
        this.rank = rank;
        this.monthlyPrice = monthlyPrice;
        this.maxCountries = maxCountries;
        this.maxBanks = maxBanks;
        this.features = features;
    }

    /** The plan for a subscription row's plan name ('premium', 'premium_plus'). */
    public static Optional<Plan> fromCode(String code) {
        for (Plan p : values()) {
            if (p.code.equals(code)) return Optional.of(p);
        }
        return Optional.empty();
    }

    public String code() {
        return code;
    }

    /** Higher is more: Basic 0, Premium 1, Premium Plus 2. */
    public int rank() {
        return rank;
    }

    public BigDecimal monthlyPrice() {
        return monthlyPrice;
    }

    /** Countries the plan covers, home included. */
    public int maxCountries() {
        return maxCountries;
    }

    /** Banks that can be linked (Plaid logins), counted across all the person's countries. */
    public int maxBanks() {
        return maxBanks;
    }

    public List<Feature> features() {
        return features;
    }

    public boolean isPaid() {
        return rank > 0;
    }

    /**
     * What the plans page lists. {@code available} false means not built yet: the page says
     * "Coming soon" next to it, so nobody pays for something that isn't there.
     */
    public enum Feature {
        BANK_LINKING(false), // until Plaid is live
        BILL_TRACKING(false),
        SPEND_AND_INCOME(false),
        BUDGETS(false),
        CREDIT_SCORE(false),
        EDUCATION(false),
        FAMILY_LABELS(true),
        SAVINGS_GOALS(true),
        UNLIMITED_ITEMS(true),
        SECOND_COUNTRY(true);

        private final boolean available;

        Feature(boolean available) {
            this.available = available;
        }

        public boolean available() {
            return available;
        }
    }
}
