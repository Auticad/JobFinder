package com.jobfinder.account;

import com.jobfinder.common.ApiException;

import java.security.SecureRandom;

/** Regole delle password e generazione delle password temporanee. */
public final class PasswordPolicy {
    private PasswordPolicy() {}

    public static final int MIN_LENGTH = 8;
    private static final SecureRandom RANDOM = new SecureRandom();
    // senza caratteri che si confondono (0/O, 1/l/I)
    private static final String LETTERS = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String DIGITS = "23456789";

    /** Almeno 8 caratteri, con almeno una lettera e una cifra; non uguale allo username. */
    public static void check(String password, String username) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw ApiException.badRequest("La password deve avere almeno " + MIN_LENGTH + " caratteri");
        }
        if (password.length() > 100) throw ApiException.badRequest("La password può avere al massimo 100 caratteri");
        if (!password.chars().anyMatch(Character::isLetter) || !password.chars().anyMatch(Character::isDigit)) {
            throw ApiException.badRequest("La password deve contenere almeno una lettera e una cifra");
        }
        if (username != null && password.equalsIgnoreCase(username)) {
            throw ApiException.badRequest("La password non può essere uguale allo username");
        }
    }

    /** Password temporanea di 12 caratteri, facile da dettare (es. "Kx7m-Pq4r-Tz9w"). */
    public static String temporary() {
        StringBuilder sb = new StringBuilder();
        for (int group = 0; group < 3; group++) {
            if (group > 0) sb.append('-');
            sb.append(LETTERS.charAt(RANDOM.nextInt(LETTERS.length())));
            sb.append(LETTERS.charAt(RANDOM.nextInt(LETTERS.length())));
            sb.append(DIGITS.charAt(RANDOM.nextInt(DIGITS.length())));
            sb.append(LETTERS.charAt(RANDOM.nextInt(LETTERS.length())));
        }
        return sb.toString();
    }
}
