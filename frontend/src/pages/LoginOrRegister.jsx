import React, { useState } from 'react';
import axios from 'axios';
import { useNavigate } from 'react-router-dom';
import { getErrorMessage } from '../utilities/ErrorHandler';
import { verifyPasswordSecurity } from '../utilities/PasswordVerifier';
import PasswordRequirements from '../components/PasswordRequirements';

import '../App.css';

const LoginOrRegister = () => {
    
    const [activeTab, setActiveTab] = useState('login');
    const [showReset, setShowReset] = useState(false);
    const [resetEmail, setResetEmail] = useState('');
    const [isSendingReset, setIsSendingReset] = useState(false);
    const navigate = useNavigate();
    
    const [formData, setFormData] = useState({
        username: '',
        password: '',
        firstName: '',
        lastName: '',
        department: 'LOGISTICS',
        email: '',
        role: ''
    });
    
    const [message, setMessage] = useState('');

    const handleChange = (e) => {
        setFormData({ ...formData, [e.target.name]: e.target.value });
    };

    const handleTabSwitch = (tab) => {
        setActiveTab(tab);
        setMessage('');
        setFormData({
            username: '',
            password: '',
            firstName: '', 
            lastName: '',
            department: 'LOGISTICS',
            email: '', role: 'USER'
        });
    };


    const handleSubmit = async (e) => {
        e.preventDefault();
        setMessage("");
        const endpoint = activeTab === 'login' ? 'login' : 'register';
        try {
            let payload = { ...formData };
            if (activeTab === 'register') {
                const roleMapping = {
                    'LOGISTICS': 'USER',
                    'ADMINISTRATOR': 'ADMIN',
                    'MANAGEMENT': 'MANAGER',
                    'HUMAN_RESOURCE': 'HUMAN_RESOURCE'
                };
                payload.role = roleMapping[formData.department] || 'USER';
            } else {
                payload = { 
                    username: formData.username, 
                    password: formData.password 
                };
            }
            if(endpoint == 'register') {
                const passwordCheck = verifyPasswordSecurity(formData.password);
                if(!passwordCheck.isValid) {
                    setMessage("Error: " + passwordCheck.error)
                    return;
                }
            }
            
            const response = await axios.post(`/api/${endpoint}`, payload); 
            if (activeTab === 'login') {
                if(response.data.statusCode === 200) {
                    setMessage("Welcome back, " + response.data.username);

                    const userData = response.data.user? response.data.user:response.data;
                    localStorage.setItem("user", JSON.stringify(userData));
                    localStorage.setItem("refreshToken", JSON.stringify(response.data.refreshToken));
                    navigate('/home');
                } else {
                    setMessage("Login failed : " + response.data.message);
                }
            } else {
                if(response.data.statusCode === 200) {
                    setMessage("Registration Successful! Switching to Login tab.");
                    setFormData({
                        username: '', password: '', firstName: '', 
                        lastName: '', department: '', email: '', role: 'USER'
                    });
                    setTimeout(() => {
                        setActiveTab('login');
                        setMessage("");
                    }, 2000);
                } else {
                    setMessage("Registration failed : " + response.data.message);
                }
            }
        } catch (err) {
            const errorMessage = getErrorMessage(err);
            alert(`Failed to ${endpoint}, Server/API error : ` + errorMessage);
            console.error(`Failed to ${endpoint}, Server/API error : ` + errorMessage);
        }
    };

    const handleResetRequest = async (e) => {
        e.preventDefault();
        if (!resetEmail.trim()) return;
        setIsSendingReset(true);
        try {
            const response = await axios.post('/api/forgot-password', {
                email: resetEmail.trim()
            });
            if (response.data.statusCode === 200) {
                alert(response.data.message || "If an account with that email exists, a password reset link has been sent.");
                setShowReset(false);
                setResetEmail('');
            }
        } catch (err) {
            const errorMessage = getErrorMessage(err);
            alert("Failed to send reset link: " + errorMessage);
        } finally {
            setIsSendingReset(false);
        }
    };

    return (
        <div className="login-page-container">
            <div className="text-center mb-4 main-title">
                <h1 className="display-4 fw-bold text-white text-uppercase">Warehouse Inventory</h1>
                <p className="text-white-50">Logistics & Supply Chain Management System</p>
            </div>
            <div className="card shadow-lg auth-card">
                <div className="card-header bg-light p-0">
                    <div className="nav nav-tabs nav-fill">
                        <button 
                            className={`nav-link py-3 ${activeTab === 'login' ? 'active fw-bold' : ''}`} 
                            // onClick={() => setActiveTab('login')}>LOGIN</button>
                            onClick={() => handleTabSwitch('login')}>LOGIN</button>
                        <button 
                            className={`nav-link py-3 ${activeTab === 'register' ? 'active fw-bold' : ''}`} 
                            // onClick={() => setActiveTab('register')}>REGISTER</button>
                            onClick={() => handleTabSwitch('register')}>REGISTER</button>
                    </div>
                </div>

                <div className="card-body p-4">
                    <form onSubmit={handleSubmit}>
                        <div className="mb-3">
                            <label className="form-label">Username</label>
                            <input 
                                type="text" name="username" className="form-control" 
                                value={formData.username} onChange={handleChange} required 
                            />
                        </div>

                        {activeTab === 'register' && (
                            <div className="mb-3">
                                <label className="form-label">Department</label>
                                <select 
                                    name="department" 
                                    className="form-select" 
                                    value={formData.department} 
                                    onChange={handleChange}
                                    required
                                >
                                    <option value="LOGISTICS">Logistics</option>
                                    <option value="ADMINISTRATOR">Administrator</option>
                                    <option value="MANAGEMENT">Management</option>
                                    <option value="HUMAN_RESOURCE">Human Resource</option>
                                </select>
                            </div>   
                        )
                        }
                        {activeTab === 'register' && 
                            (
                                <div className="mb-3">
                                    <label className="form-label">Email</label>
                                    <input 
                                        type="text" name="email" className="form-control" 
                                        value={formData.email} onChange={handleChange}
                                    />
                                </div>
                                
                            )
                        }
                        {activeTab === 'register' && 
                            (
                                <div className="mb-3">
                                    <label className="form-label">First Name</label>
                                    <input 
                                        type="text" name="firstName" className="form-control" 
                                        value={formData.firstName} onChange={handleChange}
                                    />
                                </div>
                            )
                        }
                        {activeTab === 'register' && 
                            (
                                <div className="mb-3">
                                    <label className="form-label">Last Name</label>
                                    <input 
                                        type="text" name="lastName" className="form-control" 
                                        value={formData.lastName} onChange={handleChange}
                                    />
                                </div>                            
                            )
                        }                        
                        <div className="mb-3">
                            <label className="form-label">Password</label>
                            <input 
                                type="password" name="password" className="form-control" 
                                value={formData.password} onChange={handleChange} required 
                            />
                            {activeTab === 'register' && (
                                <PasswordRequirements password={formData.password} />
                            )}
                        </div>
                        {activeTab === 'login' && (
                            <div className="text-end mb-3">
                                <small className="text-primary cursor-pointer" onClick={() => setShowReset(true)} style={{cursor: 'pointer'}}>
                                    Forgot Password?
                                </small>
                            </div>
                        )}
                        <button type="submit" className="btn btn-primary w-100 mt-2 py-2">
                            {activeTab === 'login' ? 'SIGN IN' : 'CREATE ACCOUNT'}
                        </button>
                    </form>

                    {message && (
                        <div className={`mt-3 alert ${message.includes('Error') ? 'alert-danger' : 'alert-success'}`}>
                            {message}
                        </div>
                    )}
                </div>
            </div>
            {showReset && (
                <div className="custom-modal-overlay">
                    <div className="custom-modal-content card p-4 shadow">
                        <h5 className="mb-2">Reset Password</h5>
                        <p className="text-muted small mb-3">
                            Enter your registered email address and we will send you a password reset link (valid for 15 minutes).
                        </p>
                        <form onSubmit={handleResetRequest}>
                            <input
                                type="email"
                                className="form-control mb-3"
                                placeholder="name@company.com"
                                value={resetEmail}
                                onChange={(e) => setResetEmail(e.target.value)}
                                required
                            />
                            <div className="d-flex justify-content-end gap-2">
                                <button
                                    type="button"
                                    className="btn btn-secondary btn-sm"
                                    onClick={() => { setShowReset(false); setResetEmail(''); }}
                                >
                                    Cancel
                                </button>
                                <button type="submit" className="btn btn-primary btn-sm" disabled={isSendingReset}>
                                    {isSendingReset ? 'Sending...' : 'Send Reset Link'}
                                </button>
                            </div>
                        </form>
                    </div>
                </div>
            )}
        </div>
    );
};

export default LoginOrRegister;
