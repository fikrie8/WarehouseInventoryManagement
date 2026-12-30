import React, { useState } from 'react';
import axios from 'axios';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { getErrorMessage } from '../utilities/ErrorHandler';
import { verifyPasswordSecurity } from '../utilities/PasswordVerifier';
import PasswordRequirements from '../components/PasswordRequirements';
import '../App.css';

const ResetPassword = () => {
    const [searchParams] = useSearchParams();
    const token = searchParams.get('token') || '';
    const navigate = useNavigate();

    const [newPassword, setNewPassword] = useState('');
    const [confirmPassword, setConfirmPassword] = useState('');
    const [status, setStatus] = useState({ type: '', text: '' });
    const [isSubmitting, setIsSubmitting] = useState(false);

    const handleConfirmReset = async (e) => {
        e.preventDefault();
        setStatus({ type: '', text: '' });

        if (!token) {
            setStatus({ type: 'danger', text: 'Missing password reset token. Please use the link from your email.' });
            return;
        }
        const passwordCheck = verifyPasswordSecurity(newPassword);
        if (!passwordCheck.isValid) {
            setStatus({ type: 'danger', text: passwordCheck.error})
            return;
        }
        if (newPassword !== confirmPassword) {
            setStatus({ type: 'danger', text: 'Passwords do not match.' });
            return;
        }

        setIsSubmitting(true);
        try {
            const response = await axios.post('/api/reset-password/confirm', {
                token,
                newPassword
            });
            if (response.data.statusCode === 200) {
                setStatus({ type: 'success', text: 'Password reset successful! Redirecting to login...' });
                setTimeout(() => navigate('/'), 2000);
            } else {
                setStatus({ type: 'danger', text: response.data.message || 'Reset failed.' });
            }
        } catch (err) {
            setStatus({ type: 'danger', text: getErrorMessage(err) });
        } finally {
            setIsSubmitting(false);
        }
    };

    return (
        <div className="login-page-container">
            <div className="text-center mb-4 main-title">
                <h1 className="display-5 fw-bold text-white text-uppercase">WareHub Security</h1>
                <p className="text-white-50">Create a New Password</p>
            </div>
            <div className="card shadow-lg auth-card">
                <div className="card-body p-4">
                    <form onSubmit={handleConfirmReset}>
                        <div className="mb-3">
                            <label className="form-label">New Password</label>
                            <input
                                type="password"
                                className="form-control"
                                value={newPassword}
                                onChange={(e) => setNewPassword(e.target.value)}
                                required
                            />
                            <PasswordRequirements password={newPassword} />
                        </div>
                        <div className="mb-3">
                            <label className="form-label">Confirm New Password</label>
                            <input
                                type="password"
                                className="form-control"
                                value={confirmPassword}
                                onChange={(e) => setConfirmPassword(e.target.value)}
                                required
                            />
                            {confirmPassword && (
                                <small className={newPassword === confirmPassword ? 'text-success d-block mt-1' : 'text-danger d-block mt-1'}>
                                    {newPassword === confirmPassword ? '✓ Passwords match' : '○ Passwords do not match'}
                                </small>
                            )}
                        </div>
                        <button type="submit" className="btn btn-primary w-100 py-2" disabled={isSubmitting}>
                            {isSubmitting ? 'Updating Password...' : 'RESET PASSWORD'}
                        </button>
                    </form>

                    {status.text && (
                        <div className={`mt-3 alert alert-${status.type}`}>
                            {status.text}
                        </div>
                    )}
                </div>
            </div>
        </div>
    );
};

export default ResetPassword;
