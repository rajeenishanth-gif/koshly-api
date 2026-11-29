package com.koshly.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.koshly.access.AccessService;
import com.koshly.banklink.BankLinkService;
import com.koshly.config.KoshlyProperties;
import com.koshly.label.DefaultLabel;
import com.koshly.label.ItemLabelRepository;
import com.koshly.region.AccountCountry;
import com.koshly.region.Market;
import com.koshly.user.UserService;

/**
 * Business rules for credit cards, bank accounts and loans. Every method takes
 * the signed-in user's token and only ever touches that user's accounts:
 * anyone else's account is simply "not found".
 */
@Service
public class AccountService {

    static final int MAX_PER_TYPE = 50;

    private final AccountRepository accounts;
    private final UserService users;
    private final BankLinkService bankLinks;
    private final AccountCountry accountCountry;
    private final Duration keepRemovedFor;
    private final AccessService access;
    private final ItemLabelRepository labels;
    private final DefaultLabel defaultLabels;
    private final Clock clock = Clock.systemUTC();

    public AccountService(AccountRepository accounts, UserService users, BankLinkService bankLinks,
            AccountCountry accountCountry, KoshlyProperties properties, AccessService access,
            ItemLabelRepository labels, DefaultLabel defaultLabels) {
        this.defaultLabels = defaultLabels;
        this.access = access;
        this.labels = labels;
        this.accounts = accounts;
        this.users = users;
        this.bankLinks = bankLinks;
        this.accountCountry = accountCountry;
        this.keepRemovedFor = Duration.ofDays(properties.retention().removedAccountDays());
    }

    /** The signed-in account's cards, accounts and loans (all in the account's country). */
    @Transactional(readOnly = true)
    public List<AccountResponse> list(Jwt jwt) {
        LocalDate today = today(jwt);
        return accounts.findAllForUser(jwt.getSubject(), accountCountry.of(jwt).country()).stream()
                .map(account -> AccountResponse.from(account, today))
                .toList();
    }

    @Transactional(readOnly = true)
    public AccountResponse get(Jwt jwt, UUID id) {
        return AccountResponse.from(find(jwt, id), today(jwt));
    }

    @Transactional
    public AccountResponse create(Jwt jwt, AccountRequest request) {
        users.ensureUserExists(jwt);
        checkRoomFor(jwt, request.type());
        // No label chosen: the default one ("Me"). Getting it is not a paid-plan change.
        UUID defaultLabel = defaultLabels.idFor(jwt);
        checkLabelAndTracking(jwt, request, defaultLabel, true, true);
        Account account = new Account(jwt.getSubject(), request.type());
        account.assignLabel(defaultLabel);
        // The country always comes from the sign-in, never from the request.
        Market country = accountCountry.of(jwt);
        if (request.country() != null && !request.country().equals(country.country())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "This Koshly account is for " + country.country() + ". Sign in to your "
                            + request.country() + " account to add it there.");
        }
        account.apply(request, country);
        return AccountResponse.from(accounts.save(account), today(jwt));
    }

    @Transactional
    public AccountResponse update(Jwt jwt, UUID id, AccountRequest request) {
        Account account = find(jwt, id);
        if (!account.getType().equals(request.type())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "An account's type can't be changed. Remove it and add a new one.");
        }
        if (request.country() != null && !request.country().equals(account.getCountry())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "An account can't move to another country. Add it in your Koshly account for that country.");
        }
        checkLabelAndTracking(jwt, request, account.getLabelId(), account.isTrackExpenses(), account.isTrackSavings());
        account.apply(request, market(account.getCountry()));
        // No save() needed: JPA writes changes to a loaded entity when the transaction ends.
        accounts.flush();
        return AccountResponse.from(account, today(jwt));
    }

    /**
     * Removes an account: it disappears from the app at once and is deleted for
     * good after the retention period (see {@link #deleteExpiredRemovals}).
     * A linked account (Plaid, Account Aggregator) is also disconnected straight away.
     */
    @Transactional
    public RemovedAccountResponse remove(Jwt jwt, UUID id) {
        Account account = find(jwt, id);
        Instant now = Instant.now(clock);
        account.markRemoved(now);
        accounts.flush(); // write removed_at now, before anything else reads the table
        if (account.isLinked()) {
            // Revokes the provider's access once no account from that bank login is left.
            bankLinks.accountRemoved(account, accounts.countByBankLinkIdAndRemovedAtIsNull(account.getBankLinkId()));
        }
        return new RemovedAccountResponse(account.getId(), account.getName(), now,
                now.plus(keepRemovedFor), !account.isLinked());
    }

    /** Removes every account that came from a bank connection being disconnected. */
    @Transactional
    public void removeAllFromLink(Jwt jwt, UUID bankLinkId) {
        Instant now = Instant.now(clock);
        accounts.findAllByUserIdAndBankLinkIdAndRemovedAtIsNull(jwt.getSubject(), bankLinkId)
                .forEach(a -> a.markRemoved(now));
        accounts.flush();
    }

    /** Undo for {@link #remove}, while the account hasn't been deleted for good yet. */
    @Transactional
    public AccountResponse restore(Jwt jwt, UUID id) {
        Account account = accounts.findRemovedForUser(id, jwt.getSubject())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found."));
        if (account.isLinked()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This account was disconnected from your bank. Link it again to bring it back.");
        }
        checkRoomFor(jwt, account.getType());
        account.restore();
        accounts.flush();
        return AccountResponse.from(account, today(jwt));
    }

    /** Deletes, for good, accounts removed longer ago than the retention period. Runs nightly. */
    @Transactional
    public int deleteExpiredRemovals() {
        return accounts.deleteRemovedBefore(Instant.now(clock).minus(keepRemovedFor));
    }

    private static Market market(String country) {
        return Market.forCountry(country).orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Koshly isn't available in that country yet."));
    }

    /** Today's date where the user lives, so "due today" matches their calendar. */
    private LocalDate today(Jwt jwt) {
        return users.today(jwt);
    }

    /**
     * The label must be one of the person's own. Choosing labels is a paid-plan feature: on the
     * free plan a request may keep the label an item has (say, after a plan ended) but not change
     * it, so editing a balance never fails over a label. "Include in totals" (trackExpenses /
     * trackSavings) is open to everyone, on every card and bank account.
     */
    private void checkLabelAndTracking(Jwt jwt, AccountRequest request, UUID currentLabel,
            boolean currentExpenses, boolean currentSavings) {
        // No label in the request (free plan, older apps): it keeps the one it has.
        UUID label = request.labelId() != null ? request.labelId() : currentLabel;
        if (label != null && !label.equals(currentLabel) && !labels.existsByIdAndUserId(label, jwt.getSubject())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose one of your labels.");
        }
        if (!java.util.Objects.equals(label, currentLabel)) {
            access.requirePaidPlan(jwt.getSubject(),
                    "Labels are part of the paid plans. Upgrade to track your family's accounts.");
        }
    }

    private void checkRoomFor(Jwt jwt, String type) {
        long count = accounts.countByUserIdAndTypeAndRemovedAtIsNull(jwt.getSubject(), type);
        access.checkFreeTierRoom(jwt.getSubject(), type, count); // 402 on the free tier's limits
        if (count >= MAX_PER_TYPE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "You can add up to " + MAX_PER_TYPE + " of each kind of account.");
        }
    }

    private Account find(Jwt jwt, UUID id) {
        return accounts.findForUser(id, jwt.getSubject())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found."));
    }
}
