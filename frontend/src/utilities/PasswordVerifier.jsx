const SPECIAL_CHAR_REGEX = /[^a-zA-Z0-9\s]/;

/**
 * Validates password security rules matching backend PasswordVerifier.java:
 * - At least 6 characters long
 * - Contains at least 1 special character
 * - Cannot contains space
 * - Add here if you want to put additional requirement into the password
 * Returns { isValid: boolean, error: string, checks: { minLength: boolean, hasSpecialChar: boolean, hasSpace: boolean } }
 */
export const verifyPasswordSecurity = (password) => {
    const value = password || '';
    const minLength = value.length >= 6;
    const hasSpecialChar = SPECIAL_CHAR_REGEX.test(value);
    const hasSpace = value.includes(" ");
    const checks = { minLength, hasSpecialChar, hasSpace};

    if (!minLength) {
        return {
            isValid: false,
            error: 'Password must be at least 6 characters long.',
            checks,
        };
    }

    if (!hasSpecialChar) {
        return {
            isValid: false,
            error: 'Password must contain at least 1 special character.',
            checks,
        };
    }

    if (hasSpace) {
        return {
            isValid: false,
            error: 'Password must not contain space.',
            checks,
        };
    }

    return {
        isValid: true,
        error: '',
        checks,
    };
};
