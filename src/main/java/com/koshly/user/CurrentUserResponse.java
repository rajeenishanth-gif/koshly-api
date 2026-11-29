package com.koshly.user;

public record CurrentUserResponse(
        String uid,
        String email,
        /** Their full name; null until saved (people who signed up before it was asked). */
        String fullName,
        boolean emailVerified,
        String signInProvider) {
}