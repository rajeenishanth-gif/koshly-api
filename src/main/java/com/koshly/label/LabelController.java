package com.koshly.label;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.koshly.account.AccountRepository;
import com.koshly.goal.SavingsGoalRepository;
import com.koshly.access.AccessService;
import com.koshly.user.UserService;

/**
 * /api/labels: who cards, accounts, loans and goals belong to ("Me", "Kids"...). Paid plans:
 * creating, renaming and deleting need one while subscriptions are required; reading works
 * always, so labels made on a plan still show after it ends.
 *
 *   GET    /api/labels           -> [{id, name, color}]
 *   POST   /api/labels           {name, color} -> 201 {id, name, color}
 *   PUT    /api/labels/{id}      {name, color}
 *   DELETE /api/labels/{id}?moveTo={otherId}  -> 204: its items and goals move to the other label
 *                                (default: the default label, see DefaultLabel). Every item has
 *                                exactly one label, so the last label can't be deleted.
 */
@RestController
@RequestMapping("/api/labels")
public class LabelController {

    /** Enough for a household; stops runaway lists. */
    static final int MAX_LABELS = 20;
    static final String PAID_MESSAGE = "Labels are part of the paid plans. Upgrade to group cards and accounts by person.";

    private final ItemLabelRepository labels;
    private final UserService users;
    private final AccessService access;
    private final AccountRepository accounts;
    private final SavingsGoalRepository goals;
    private final DefaultLabel defaultLabels;

    public LabelController(ItemLabelRepository labels, UserService users, AccessService access,
            AccountRepository accounts, SavingsGoalRepository goals, DefaultLabel defaultLabels) {
        this.defaultLabels = defaultLabels;
        this.labels = labels;
        this.accounts = accounts;
        this.goals = goals;
        this.users = users;
        this.access = access;
    }

    @GetMapping
    @Transactional
    public List<LabelResponse> list(@AuthenticationPrincipal Jwt jwt) {
        defaultLabels.idFor(jwt); // everyone has at least one label ("Me")
        return labels.findByUserIdOrderByNameAsc(jwt.getSubject()).stream().map(LabelResponse::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public LabelResponse create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody LabelRequest request) {
        access.requirePaidPlan(jwt.getSubject(), PAID_MESSAGE);
        if (labels.countByUserId(jwt.getSubject()) >= MAX_LABELS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You can have up to " + MAX_LABELS + " labels.");
        }
        if (labels.existsByUserIdAndNameIgnoreCase(jwt.getSubject(), request.name().trim())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have a label with that name.");
        }
        users.ensureUserExists(jwt);
        ItemLabel label = new ItemLabel(jwt.getSubject());
        label.apply(request);
        return LabelResponse.from(labels.save(label));
    }

    @PutMapping("/{id}")
    @Transactional
    public LabelResponse update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @Valid @RequestBody LabelRequest request) {
        access.requirePaidPlan(jwt.getSubject(), PAID_MESSAGE);
        ItemLabel label = find(jwt, id);
        if (!label.getName().equalsIgnoreCase(request.name().trim())
                && labels.existsByUserIdAndNameIgnoreCase(jwt.getSubject(), request.name().trim())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have a label with that name.");
        }
        label.apply(request);
        labels.flush();
        return LabelResponse.from(label);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @RequestParam(required = false) UUID moveTo) {
        access.requirePaidPlan(jwt.getSubject(), PAID_MESSAGE);
        ItemLabel label = find(jwt, id);
        List<ItemLabel> others = labels.findByUserIdOrderByNameAsc(jwt.getSubject()).stream()
                .filter(l -> !l.getId().equals(id))
                .toList();
        if (others.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Every card and account needs a label, so keep at least one. You can rename it.");
        }
        ItemLabel target = moveTo == null ? DefaultLabel.pick(others)
                : others.stream().filter(l -> l.getId().equals(moveTo)).findFirst()
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                "Choose another of your labels to move its items to."));
        // Move its items and goals first (the database won't delete a label in use).
        accounts.moveLabel(jwt.getSubject(), label.getId(), target.getId());
        goals.moveLabel(jwt.getSubject(), label.getId(), target.getId());
        labels.deleteById(label.getId());
    }

    private ItemLabel find(Jwt jwt, UUID id) {
        return labels.findByIdAndUserId(id, jwt.getSubject())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Label not found."));
    }

    public record LabelRequest(
            @NotBlank(message = "Name the label, like Kids or Family.")
            @Size(max = 30, message = "A label can be at most 30 characters.")
            @Pattern(regexp = "^\\s*[\\p{L}\\p{N}][\\p{L}\\p{N} &'.()-]*$",
                    message = "Use letters, numbers, spaces and & ' . ( ) -")
            String name,
            @NotNull(message = "Choose a color.")
            @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "Choose a color.")
            String color) {
    }

    public record LabelResponse(UUID id, String name, String color) {
        static LabelResponse from(ItemLabel l) {
            return new LabelResponse(l.getId(), l.getName(), l.getColor());
        }
    }
}
