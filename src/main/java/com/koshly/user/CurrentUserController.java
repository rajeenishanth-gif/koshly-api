package com.koshly.user;

import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users/current")
public class CurrentUserController {

    private final AccountDeletionService deletion;
    private final UserService users;

    public CurrentUserController(AccountDeletionService deletion, UserService users) {
        this.deletion = deletion;
        this.users = users;
    }

    /**
     * Saves the person's full name (sign-up, or "Complete your profile" after Google / Apple).
     * Sign-in is by email, so this is only how Koshly greets and labels them.
     */
    @PutMapping
    public CurrentUserResponse update(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody UpdateRequest request) {
        users.saveFullName(jwt, FullNames.normalize(request.fullName()));
        return currentUser(jwt);
    }

    public record UpdateRequest(
            @NotBlank(message = "Enter your full name.")
            @Size(max = 80, message = "Use at most 80 characters for your name.")
            @Pattern(regexp = FullNames.PATTERN, message = "Use letters, spaces and ' . - in your name.")
            String fullName) {
    }

    /** Deletes the account and everything in it, for good. 204 when done. */
    @DeleteMapping
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt) {
        deletion.deleteCurrentUser(jwt);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public CurrentUserResponse currentUser(@AuthenticationPrincipal Jwt jwt) {
        return new CurrentUserResponse(
                jwt.getSubject(),
                jwt.getClaimAsString("email"),
                users.fullName(jwt),
                Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified")),
                signInProvider(jwt));
    }

    // "password", "google.com" or "apple.com", from the token's "firebase" section
    private static String signInProvider(Jwt jwt) {
        Object firebase = jwt.getClaims().get("firebase");
        if (firebase instanceof Map<?, ?> map && map.get("sign_in_provider") instanceof String provider) {
            return provider;
        }
        return null;
    }
}