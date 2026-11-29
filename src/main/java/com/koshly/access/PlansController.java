package com.koshly.access;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.koshly.account.Account;
import com.koshly.region.AccountCountry;

/**
 * GET /api/plans: the plans and prices for the plans page, in the account's currency, and
 * the length of the free trial. The app shows the words for each feature from its own
 * translations (by feature code), so this only sends codes, numbers and whether a feature
 * is built yet. Reachable while blocked, so a blocked person can still see the plans.
 */
@RestController
@RequestMapping("/api/plans")
public class PlansController {

    private final AccountCountry accountCountry;
    private final AccessService access;

    public PlansController(AccountCountry accountCountry, AccessService access) {
        this.accountCountry = accountCountry;
        this.access = access;
    }

    @GetMapping
    public PlansResponse plans(@AuthenticationPrincipal Jwt jwt) {
        String currency = accountCountry.of(jwt).currency();
        List<PlanInfo> plans = Arrays.stream(Plan.values()).map(p -> PlanInfo.from(p, access)).toList();
        return new PlansResponse(Plan.TRIAL_DAYS, currency, plans);
    }

    public record PlansResponse(int trialDays, String currency, List<PlanInfo> plans) {
    }

    /**
     * @param code         basic, premium, premium_plus
     * @param monthlyPrice 0 for Basic
     * @param limits       Basic: how many bank accounts, credit cards and loans by hand; null for paid plans (no limit)
     */
    public record PlanInfo(String code, BigDecimal monthlyPrice, int maxCountries, int maxBanks,
            Map<String, Integer> limits, List<FeatureInfo> features) {

        static PlanInfo from(Plan p, AccessService access) {
            Map<String, Integer> limits = p.isPaid() ? null
                    : Map.of("bankAccounts", access.freeLimit(Account.DEPOSITORY),
                            "creditCards", access.freeLimit(Account.CREDIT), "loans", access.freeLimit(Account.LOAN));
            return new PlanInfo(p.code(), p.monthlyPrice(), p.maxCountries(), p.maxBanks(), limits,
                    p.features().stream().map(f -> new FeatureInfo(f.name().toLowerCase(), f.available())).toList());
        }
    }

    public record FeatureInfo(String code, boolean available) {
    }
}
