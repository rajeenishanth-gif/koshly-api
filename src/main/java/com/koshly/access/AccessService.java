package com.koshly.access;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.koshly.account.Account;
import com.koshly.accountlink.CountryLink;
import com.koshly.accountlink.CountryLinkRepository;
import com.koshly.banklink.BankLinkRepository;
import com.koshly.config.AppSwitches;
import com.koshly.region.AccountCountry;
import com.koshly.region.Market;
import com.koshly.user.AppUser;
import com.koshly.user.AppUserRepository;

/**
 * Who may use Koshly right now, and how many countries.
 *
 * <ul>
 *   <li><b>Home account:</b> the one the person registered with. It pays, and only a US or
 *       Canadian home may add countries. An added account (see country_link) is never a home.</li>
 *   <li><b>Phone:</b> with config/app.requirePhoneVerification on, a home account needs a
 *       confirmed mobile number (Firebase puts it in the sign-in token as phone_number).</li>
 *   <li><b>Plan</b> (see {@link Plan}): with config/app.requireSubscription on, a person is on
 *       Premium free for {@link Plan#TRIAL_DAYS} days from joining, then on Basic (the
 *       <b>free tier</b>: their own country, things added by hand, at most 1 bank account,
 *       2 credit cards and 1 loan) unless they subscribe to Premium or Premium Plus. A plan's
 *       limits cover all of the person's countries together: Premium Plus is 2 countries and
 *       5 linked banks in total. An added country the plan doesn't cover can't be used.</li>
 * </ul>
 * Both switches are off until billing and text messages are live: then everyone has access,
 * nothing is limited, and adding countries isn't limited by a plan.
 */
@Service
public class AccessService {

    private final AppSwitches switches;
    private final CountryLinkRepository links;
    private final SubscriptionRepository subscriptions;
    private final AccountCountry accountCountry;
    private final AppUserRepository users;
    private final BankLinkRepository bankLinks;
    /** Free tier: how many of each kind may be added by hand (Account.DEPOSITORY, CREDIT, LOAN). */
    private final Map<String, Integer> freeLimits;
    private final Clock clock = Clock.systemUTC();

    public AccessService(AppSwitches switches, CountryLinkRepository links, SubscriptionRepository subscriptions,
            AccountCountry accountCountry, AppUserRepository users, BankLinkRepository bankLinks,
            @Value("${koshly.free-tier.bank-accounts:1}") int freeBankAccounts,
            @Value("${koshly.free-tier.credit-cards:2}") int freeCards,
            @Value("${koshly.free-tier.loans:1}") int freeLoans) {
        this.users = users;
        this.bankLinks = bankLinks;
        this.freeLimits = Map.of(Account.DEPOSITORY, freeBankAccounts, Account.CREDIT, freeCards, Account.LOAN, freeLoans);
        this.switches = switches;
        this.links = links;
        this.subscriptions = subscriptions;
        this.accountCountry = accountCountry;
    }

    /** The home account's user ID: the person's own for a home account, else the one it was added from. */
    @Transactional(readOnly = true)
    public String homeOf(String uid) {
        return links.findById(uid).map(CountryLink::getHomeUserId).orElse(uid);
    }

    /** True when this account was registered directly, not added from another country. */
    @Transactional(readOnly = true)
    public boolean isHome(String uid) {
        return !links.existsById(uid);
    }

    /** The plan on a home account, if it's active now. */
    @Transactional(readOnly = true)
    public Optional<Subscription> activeSubscription(String homeUid) {
        Instant now = Instant.now(clock);
        return subscriptions.findById(homeUid).filter(s -> s.isActiveAt(now));
    }

    /** When the person's free Premium trial ends (from their home account's row), if they have one yet. */
    @Transactional(readOnly = true)
    public Optional<Instant> trialEndsAt(String homeUid) {
        return users.findByFirebaseUid(homeUid).map(AppUser::getTrialEndsAt);
    }

    /** In the free trial: no active subscription, and the trial hasn't ended. New people (no row yet) are. */
    @Transactional(readOnly = true)
    public boolean inTrial(String homeUid) {
        if (activeSubscription(homeUid).isPresent()) return false;
        return trialEndsAt(homeUid).map(end -> end.isAfter(Instant.now(clock))).orElse(true);
    }

    /** The plan the person is on now: their subscription's, Premium during the trial, else Basic. */
    @Transactional(readOnly = true)
    public Plan planOf(String homeUid) {
        Optional<Subscription> sub = activeSubscription(homeUid);
        if (sub.isPresent()) return Plan.fromCode(sub.get().getPlan()).orElse(Plan.PREMIUM);
        return inTrial(homeUid) ? Plan.PREMIUM : Plan.BASIC;
    }

    /** The person's own account plus every country they added: a plan's limits count across all. */
    @Transactional(readOnly = true)
    public List<String> allAccountsOf(String homeUid) {
        List<String> all = new java.util.ArrayList<>();
        all.add(homeUid);
        links.findByHomeUserId(homeUid).forEach(l -> all.add(l.getLinkedUserId()));
        return all;
    }

    /**
     * Before linking another bank: 402 PAID_FEATURE on Basic, 402 BANK_LIMIT when the plan's
     * banks (across all the person's countries) are used up. Nothing while subscriptions
     * aren't required.
     */
    @Transactional(readOnly = true)
    public void checkBankRoom(String uid) {
        if (!switches.requireSubscription()) return;
        String home = homeOf(uid);
        Plan plan = planOf(home);
        if (!plan.isPaid()) {
            throw paidFeature("PAID_FEATURE", "Bank linking is part of Premium. Upgrade to connect your bank.");
        }
        if (bankLinks.countConnected(allAccountsOf(home)) >= plan.maxBanks()) {
            throw paidFeature("BANK_LIMIT", plan == Plan.PREMIUM
                    ? "Premium links up to " + plan.maxBanks() + " banks. Premium Plus links up to "
                            + Plan.PREMIUM_PLUS.maxBanks() + "."
                    : "Your plan links up to " + plan.maxBanks() + " banks in total. Remove one to add another.");
        }
    }

    /** Countries the person uses: their home plus each one they added. */
    @Transactional(readOnly = true)
    public List<String> addedCountries(String homeUid) {
        return links.findByHomeUserId(homeUid).stream().map(CountryLink::getLinkedCountry).toList();
    }

    /**
     * How many countries the person may have, home included. Unlimited while subscriptions
     * aren't required; otherwise their plan's (Premium Plus 2, else 1).
     */
    @Transactional(readOnly = true)
    public int allowedCountries(String homeUid) {
        if (!switches.requireSubscription()) {
            return Integer.MAX_VALUE;
        }
        return planOf(homeUid).maxCountries();
    }

    /** True on the free tier (Basic): subscriptions are required, no plan, and the trial is over. */
    @Transactional(readOnly = true)
    public boolean onFreeTier(String uid) {
        return switches.requireSubscription() && planOf(homeOf(uid)) == Plan.BASIC;
    }

    /** The free tier's limit for a kind of account (Account.DEPOSITORY, CREDIT or LOAN). */
    public int freeLimit(String type) {
        return freeLimits.getOrDefault(type, 0);
    }

    /**
     * 402 when the free tier has no room for another of this kind; nothing on a paid plan or
     * while subscriptions aren't required. Things already added stay (after a plan ends, say):
     * only adding more is stopped.
     */
    @Transactional(readOnly = true)
    public void checkFreeTierRoom(String uid, String type, long alreadyThere) {
        if (onFreeTier(uid) && alreadyThere >= freeLimit(type)) {
            throw paidFeature("FREE_LIMIT", "Basic includes " + freeLimits.get(Account.DEPOSITORY)
                    + " bank account, " + freeLimits.get(Account.CREDIT) + " credit cards and "
                    + freeLimits.get(Account.LOAN) + " loan. Upgrade to Premium to add more.");
        }
    }

    /** 402 for bank linking, which only paid plans have, while on the free tier. */
    @Transactional(readOnly = true)
    public void requirePaidPlan(String uid) {
        requirePaidPlan(uid, "Bank linking is part of Premium. Upgrade to connect your bank.");
    }

    /** 402 (code PAID_FEATURE) with this message for a paid-plan feature, while on the free tier. */
    @Transactional(readOnly = true)
    public void requirePaidPlan(String uid, String message) {
        if (onFreeTier(uid)) {
            throw paidFeature("PAID_FEATURE", message);
        }
    }

    private static ErrorResponseException paidFeature(String code, String message) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.PAYMENT_REQUIRED, message);
        problem.setProperty("code", code);
        return new ErrorResponseException(HttpStatus.PAYMENT_REQUIRED, problem, null);
    }

    /** True when the sign-in carries a confirmed mobile number. */
    public static boolean phoneVerified(Jwt jwt) {
        String phone = jwt.getClaimAsString("phone_number");
        return phone != null && !phone.isBlank();
    }

    /** What stops this sign-in from using its money data right now, if anything. */
    @Transactional(readOnly = true)
    public Optional<Block> blocked(Jwt jwt) {
        String uid = jwt.getSubject();
        // Switches first: while both are off (today) this costs no database lookup.
        if (switches.requirePhoneVerification() && !phoneVerified(jwt) && isHome(uid)) {
            return Optional.of(Block.PHONE_REQUIRED);
        }
        // An added country needs a plan that covers it (Premium Plus: 2 countries).
        if (switches.requireSubscription() && !isHome(uid) && countryNotCovered(uid)) {
            return Optional.of(Block.SUBSCRIPTION_REQUIRED);
        }
        return Optional.empty();
    }

    /**
     * True when this added account is beyond what the plan covers: the plan's countries minus
     * the home, in the order they were added. (Premium Plus covers the first one added.)
     */
    private boolean countryNotCovered(String uid) {
        String home = homeOf(uid);
        int extra = planOf(home).maxCountries() - 1;
        List<String> added = links.findByHomeUserId(home).stream().map(CountryLink::getLinkedUserId).toList();
        int position = added.indexOf(uid);
        return position < 0 || position >= extra;
    }

    /** Everything the app needs to decide which screen to show. */
    @Transactional(readOnly = true)
    public Status status(Jwt jwt) {
        String uid = jwt.getSubject();
        boolean home = isHome(uid);
        String homeUid = home ? uid : homeOf(uid);
        Market country = accountCountry.of(jwt);
        Optional<Subscription> row = subscriptions.findById(homeUid);
        Optional<Subscription> paid = row.filter(s -> s.isActiveAt(Instant.now(clock)));
        Plan plan = planOf(homeUid);
        boolean trial = inTrial(homeUid);
        List<String> added = addedCountries(homeUid);
        int allowed = allowedCountries(homeUid);
        String homeCountry = home ? country.country()
                : users.findByFirebaseUid(homeUid).map(AppUser::getCountry).orElse(null);
        return new Status(
                country.country(),
                home,
                homeCountry,
                home && country.canAddCountries(),
                switches.requirePhoneVerification(),
                phoneVerified(jwt),
                switches.requireSubscription(),
                paid.isPresent(),
                switches.requireSubscription() && plan == Plan.BASIC,
                Map.of("bankAccounts", freeLimit(Account.DEPOSITORY), "creditCards", freeLimit(Account.CREDIT),
                        "loans", freeLimit(Account.LOAN)),
                row.isPresent() && paid.isEmpty(),
                plan.code(),
                trial,
                trial ? trialEndsAt(homeUid).orElse(null) : null,
                plan.maxBanks(),
                switches.requireSubscription() ? bankLinks.countConnected(allAccountsOf(homeUid)) : 0,
                row.map(Subscription::getSource).orElse(null),
                row.map(Subscription::getExpiresAt).orElse(null),
                1 + added.size(),
                allowed == Integer.MAX_VALUE ? null : allowed,
                blocked(jwt).map(Block::name).orElse(null));
    }

    public enum Block {
        /** A home account without a confirmed mobile number (HTTP 428). */
        PHONE_REQUIRED,
        /** An added country with no active plan on its home account (HTTP 402). */
        SUBSCRIPTION_REQUIRED
    }

    /**
     * Reply to GET /api/access.
     *
     * @param homeCountry       the country of the home account (the one that pays)
     * @param freeTier          subscriptions are required and there's no active plan: limits apply
     * @param freeLimits        the free tier's limits: bankAccounts, creditCards, loans
     * @param subscriptionEnded there was a plan, but it ended (so the app says "renew")
     * @param plan              the plan in use now: basic, premium (also during the trial) or premium_plus
     * @param trial             in the free Premium trial
     * @param trialEndsAt       when the trial ends (null when not in it; also null for someone
     *                          brand new, whose row isn't made yet: 7 days from now)
     * @param maxBanks          banks the plan can link, across all countries
     * @param banksUsed         banks linked now
     * @param countriesAllowed  null while subscriptions aren't required (no limit)
     * @param blocked          null, PHONE_REQUIRED or SUBSCRIPTION_REQUIRED
     */
    public record Status(
            String country,
            boolean home,
            String homeCountry,
            boolean canAddCountries,
            boolean phoneRequired,
            boolean phoneVerified,
            boolean subscriptionRequired,
            boolean subscribed,
            boolean freeTier,
            Map<String, Integer> freeLimits,
            boolean subscriptionEnded,
            String plan,
            boolean trial,
            Instant trialEndsAt,
            int maxBanks,
            long banksUsed,
            String subscriptionSource,
            Instant subscriptionExpiresAt,
            int countriesUsed,
            Integer countriesAllowed,
            String blocked) {
    }
}
