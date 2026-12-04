package com.cinepulse.common;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.nio.charset.StandardCharsets;

/**
 * Enforces 8..72 UTF-8 bytes (BCrypt input bound) and at least one letter and one digit.
 */
public class ValidPasswordValidator implements ConstraintValidator<ValidPassword, String> {

    private static final int MIN_CHARS = 8;
    private static final int MAX_BCRYPT_BYTES = 72;

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.length() < MIN_CHARS) {
            return false;
        }
        if (value.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES) {
            return false;
        }
        boolean hasLetter = value.codePoints().anyMatch(Character::isLetter);
        boolean hasDigit = value.codePoints().anyMatch(Character::isDigit);
        return hasLetter && hasDigit;
    }
}
