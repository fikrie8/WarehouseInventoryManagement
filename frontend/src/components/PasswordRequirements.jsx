import React from 'react';
import { verifyPasswordSecurity } from '../utilities/PasswordVerifier';

const PasswordRequirements = ({ password }) => {
    if (!password) return null;

    const { checks } = verifyPasswordSecurity(password);

    return (
        <ul className="list-unstyled small mt-2 mb-0">
            <li className={checks.minLength ? 'text-success' : 'text-muted'}>
                {checks.minLength ? '✓' : '○'} At least 6 characters
            </li>
            <li className={checks.hasSpecialChar ? 'text-success' : 'text-muted'}>
                {checks.hasSpecialChar ? '✓' : '○'} At least 1 special character (e.g., @, #, $, !)
            </li>
        </ul>
    );
};

export default PasswordRequirements;