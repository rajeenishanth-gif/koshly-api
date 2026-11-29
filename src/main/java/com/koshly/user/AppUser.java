package com.koshly.user;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A row in app_user: one per person who has used the API. */
@Entity
@Table(name = "app_user")
public class AppUser {

    @Id
    private UUID id;

    @Column(name = "firebase_uid", nullable = false, unique = true, length = 128)
    private String firebaseUid;

    @Column(name = "email", length = 254)
    private String email;

    /** Their full name, as typed at sign-up ("Priya Raman"). */
    @Column(name = "full_name", length = 80)
    private String fullName;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    /** End of the free Premium trial: 7 days after their row was made (set by the database). */
    @Column(name = "trial_ends_at", nullable = false, insertable = false, updatable = false)
    private Instant trialEndsAt;

    /** Dashboard section order; see DashboardLayout for the format. Null means the default. */
    @Column(name = "dashboard_sections", length = 300)
    private String dashboardSections;

    /** ISO country code, e.g. "US" or "IN": the account's country, from its sign-in. Never changes. */
    @Column(name = "country", nullable = false, length = 2, updatable = false)
    private String country;

    /** Currency for the user's totals, e.g. "USD" or "INR". */
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency;

    /** IANA time zone, e.g. "America/Chicago" or "Asia/Kolkata". */
    @Column(name = "time_zone", nullable = false, length = 64)
    private String timeZone;

    /** Region the user's data is stored in, e.g. "us". Changes only through a data migration. */
    @Column(name = "data_region", nullable = false, length = 20, updatable = false)
    private String dataRegion;

    protected AppUser() {
        // for JPA
    }

    public UUID getId() {
        return id;
    }

    public String getFirebaseUid() {
        return firebaseUid;
    }

    public String getFullName() {
        return fullName;
    }

    void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getEmail() {
        return email;
    }

    public Instant getTrialEndsAt() {
        return trialEndsAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getDashboardSections() {
        return dashboardSections;
    }

    void setDashboardSections(String dashboardSections) {
        this.dashboardSections = dashboardSections;
    }

    public String getCountry() {
        return country;
    }

    public String getCurrency() {
        return currency;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public String getDataRegion() {
        return dataRegion;
    }

    void setTimeZone(String timeZone) {
        this.timeZone = timeZone;
    }
}
