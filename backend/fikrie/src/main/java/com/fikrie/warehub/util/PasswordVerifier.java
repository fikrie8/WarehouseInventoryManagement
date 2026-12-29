package com.fikrie.warehub.util;

import java.util.regex.Pattern;

//The plan is to implement more complicated password requirement if needed. For now, just make it a simple more than 6 and need 1 special character.
public class PasswordVerifier {

    private PasswordVerifier(){}
    private static final Pattern SPECIAL_CHAR_PATTERN = Pattern.compile("[^a-zA-Z0-9\\s]");

    public static void verifyPasswordSecurity(String password) {
        if(password == null || password.isBlank() || password.length() < 6) {
            throw new IllegalArgumentException("Password must be at least 6 characters long");
        }
        if(password.contains(" ")) {
            throw new IllegalArgumentException("Password must not contain spaces");
        }
        if(!SPECIAL_CHAR_PATTERN.matcher(password).find()) {
            throw new IllegalArgumentException("Password must have at least 1 special character");
        }
    }
}
