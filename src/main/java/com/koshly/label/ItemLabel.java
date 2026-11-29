package com.koshly.label;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A row in item_label: a name like "Kids" that cards, accounts, loans and goals can carry. */
@Entity
@Table(name = "item_label")
public class ItemLabel {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false, length = 128)
    private String userId;

    @Column(nullable = false, length = 30)
    private String name;

    /** "#RRGGBB", for the chip. */
    @Column(nullable = false, length = 7)
    private String color;

    protected ItemLabel() {
        // for JPA
    }

    public ItemLabel(String userId) {
        this.userId = userId;
    }

    void apply(LabelController.LabelRequest request) {
        this.name = request.name().trim();
        this.color = request.color().toUpperCase();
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

    public String getColor() {
        return color;
    }
}
