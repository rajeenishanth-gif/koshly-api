package com.koshly.label;

import java.util.List;
import java.util.UUID;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.koshly.user.UserService;

/**
 * Every card, bank account, loan and goal has exactly one label. When none is chosen (the
 * free plan, or an older app) it gets the person's default label: the one named "Me", or
 * otherwise their first label by name. A person with no labels gets "Me" made for them;
 * they can rename it. The app picks the same default, so what it shows matches.
 */
@Service
public class DefaultLabel {

    public static final String NAME = "Me";
    public static final String COLOR = "#2563EB";

    private final ItemLabelRepository labels;
    private final UserService users;

    public DefaultLabel(ItemLabelRepository labels, UserService users) {
        this.labels = labels;
        this.users = users;
    }

    /** The default label's id, making "Me" first if the person has no labels yet. */
    @Transactional
    public UUID idFor(Jwt jwt) {
        List<ItemLabel> mine = labels.findByUserIdOrderByNameAsc(jwt.getSubject());
        if (!mine.isEmpty()) return pick(mine).getId();
        users.ensureUserExists(jwt);
        ItemLabel me = new ItemLabel(jwt.getSubject());
        me.apply(new LabelController.LabelRequest(NAME, COLOR));
        return labels.saveAndFlush(me).getId();
    }

    /** "Me" if there is one (any capitals), otherwise the first by name. The list must not be empty. */
    static ItemLabel pick(List<ItemLabel> mine) {
        return mine.stream().filter(l -> l.getName().equalsIgnoreCase(NAME)).findFirst().orElse(mine.get(0));
    }
}
