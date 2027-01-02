import React, { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import axios from 'axios';
import SockJS from 'sockjs-client';
import { Client } from '@stomp/stompjs';
import UserManagement from '../components/UserManagement';
import Inventory from '../components/Inventory';
import InboundOutbound from '../components/InboundOutbound';
import '../App.css';

const Home = () => {
    const navigate = useNavigate();
    const [activeTab, setActiveTab] = useState('inventory');
    const [user, setUser] = useState(JSON.parse(localStorage.getItem("user")));

    //Notification state
    const [notifications, setNotifications] = useState([]);
    const [showDropdown, setShowDropdown] = useState(false);

    const [openLeaveSection, setOpenLeaveSection] = useState(false);
    const unreadCount = notifications.filter(n => !n.read).length;

    const handleLogout = () => {
        localStorage.removeItem("user");
        localStorage.removeItem("refreshToken");
        navigate('/');
    };

    const refreshUserProfile = async () => {
        try {
            const token = JSON.parse(localStorage.getItem("refreshToken"));
            if (!token) return;
            const config = {
                headers: { Authorization: `Bearer ${token}` }
            };
            const response = await axios.get('/api/user/me', config);
            const updatedUser = response.data?.user || response.data;
            if (updatedUser) {
                setUser(updatedUser);
                localStorage.setItem("user", JSON.stringify(updatedUser));
            }
        } catch (err) {
            console.error("Failed to refresh user profile:", err);
        }
    };


    //For fetching unread notification
    useEffect(() => {
        if (!user) return;
        refreshUserProfile();

        const fetchInitialNotifications = async () => {
            try {
                const token = JSON.parse(localStorage.getItem("refreshToken"));
                const config = {
                    headers: { Authorization: `Bearer ${token}` }
                };
                // Fetches pending requests for Managers, or recent status updates for Users
                const response = await axios.get(`/api/notifications/${user.username}`, config);
                if (response.data) {
                    setNotifications(response.data);
                }
            } catch (err) {
                console.error("Failed to fetch initial notifications:", err);
            }
        };

        fetchInitialNotifications();
    }, [user?.username]);

    //For connecting to Websocket
    useEffect(() => {
        if (!user) return;

        // Replace with your backend URL if not proxied in package.json / vite.config.js
        const socket = new SockJS('/api/ws');
        const stompClient = new Client({
            webSocketFactory: () => socket,
            reconnectDelay: 5000,
            onConnect: () => {
                // Managers/Admins subscribe to incoming leave requests
                if (user.role === 'MANAGER' || user.role === 'ADMIN') {
                    stompClient.subscribe('/topic/manager-notifications', (message) => {
                        const newNotif = JSON.parse(message.body);
                        if(newNotif.senderUsername && newNotif.senderUsername.toLowerCase() === user.username.toLowerCase()) {
                            return;
                        }
                        setNotifications((prev) => [{ ...newNotif, read: false }, ...prev]);
                    });
                }

                // All users subscribe to their personal channel for approval/rejection updates
                stompClient.subscribe(`/topic/user-notifications/${user.username}`, (message) => {
                    const statusNotif = JSON.parse(message.body);
                    setNotifications((prev) => [{ ...statusNotif, read: false }, ...prev]);
                    refreshUserProfile();
                });
            },
            onStompError: (frame) => {
                console.error('Broker reported error: ' + frame.headers['message']);
            }
        });

        stompClient.activate();

        return () => {
            stompClient.deactivate();
        };
    }, [user?.username, user?.role]);

    // For handling the notification item
    const handleNotificationClick = async (notif) => {
        // Mark as read in local state immediately
        setNotifications((prev) =>
            prev.map((n) => (n.id === notif.id ? { ...n, read: true } : n))
        );
        setShowDropdown(false);

        // Switch to UserManagement tab and signal it to open the Leave view
        setOpenLeaveSection(true);
        setActiveTab('users');

        // Persist "read" status to backend
        try {
            const token = JSON.parse(localStorage.getItem("refreshToken"));
            const config = {
                headers: { Authorization: `Bearer ${token}` }
            };
            await axios.put(`/api/notifications/${notif.id}/read`, {}, config);
        } catch (err) {
            console.error("Failed to mark notification as read:", err);
        }
    };

    const handleMarkAllAsRead = async () => {
        if (unreadCount === 0) {
            return;
        }
        setNotifications((prev) => prev.map((n) => ({...n, read: true})));
        try {
            const token = JSON.parse(localStorage.getItem("refreshToken"));
            const config = {
                            headers: { Authorization: `Bearer ${token}` }
            };
            await axios.put(`/api/notifications/read-all/${user.username}`, {}, config);
        } catch (err) {
            console.error("Failed to mark all notifications as read:", err);
        }
    }

    return (
        <div className="min-vh-100 bg-light">
            <nav className="navbar navbar-dark bg-dark px-4 py-3 shadow">
                <span className="navbar-brand fw-bold">WAREHOUSE INVENTORY MANAGEMENT</span>
                <div className="text-white d-flex align-items-center">
                    <span className="me-3">Welcome, <strong>{user?.username}</strong></span>
                    {/* Notification Bell & Dropdown */}
                    <div className="position-relative me-3">
                        <button
                            className="btn btn-outline-light position-relative px-2 py-1"
                            onClick={() => setShowDropdown(!showDropdown)}
                            aria-label="Notifications"
                        >
                            <svg 
                                width="22"
                                height="22"
                                viewBox="0 0 24 24"
                                fill="none"
                                stroke="currentColor"
                                strokeWidth="2"
                                strokeLinecap="round"
                                strokeLinejoin="round"
                                aria-hidden="true"
                            >
                                <path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9" />
                                <path d="M13.73 21a2 2 0 0 1-3.46 0" />
                            </svg>

                            {unreadCount > 0 && (
                                <span
                                    className="position-absolute top-0 start-100 translate-middle badge rounded-pill bg-danger"
                                    style={{ fontSize: '0.7rem' }}
                                >
                                    {unreadCount}
                                </span>
                            )}
                        </button>

                        {showDropdown && (
                            <div
                                className="card shadow-lg border-0 position-absolute end-0 mt-2 text-dark"
                                style={{ width: '320px', zIndex: 1050, maxHeight: '400px', overflowY: 'auto' }}
                            >
                                <div className="card-header bg-white fw-bold d-flex justify-content-between align-items-center py-2">
                                    <div>
                                        <span>Notifications</span>
                                        {unreadCount > 0 && (
                                            <span className="badge bg-secondary ms-2">{unreadCount} Unread</span>
                                        )}
                                    </div>
                                    {unreadCount > 0 && (
                                        <button
                                            type="button"
                                            className="btn btn-link btn-sm text-decoration-none p-0"
                                            style={{ fontSize: '0.8rem' }}
                                            onClick={handleMarkAllAsRead}
                                        >
                                            Mark all as read
                                        </button>
                                    )}
                                </div>

                                <div className="list-group list-group-flush">
                                    {notifications.length === 0 ? (
                                        <div className="p-4 text-center text-muted small">
                                            No notifications yet
                                        </div>
                                    ) : (
                                        notifications.map((notif) => (
                                            <button
                                                key={notif.id}
                                                type="button"
                                                className={`list-group-item list-group-item-action p-3 text-start ${!notif.read ? 'bg-light' : ''}`}
                                                onClick={() => handleNotificationClick(notif)}
                                            >
                                                <div className="d-flex justify-content-between align-items-center mb-1">
                                                    <small className="fw-bold text-primary">
                                                        {notif.type === 'LEAVE_REQUEST' ? 'Leave Request' : 'Leave Status Update'}
                                                    </small>
                                                    {!notif.read && (
                                                        <span className="badge bg-primary rounded-pill" style={{ fontSize: '0.65rem' }}>
                                                            New
                                                        </span>
                                                    )}
                                                </div>
                                                <p className="mb-1 small text-dark">{notif.message}</p>
                                                <small className="text-muted" style={{ fontSize: '0.75rem' }}>
                                                    {notif.timestamp || 'Just now'}
                                                </small>
                                            </button>
                                        ))
                                    )}
                                </div>
                            </div>
                        )}
                    </div>
                    <button className="btn btn-outline-danger btn-sm" onClick={handleLogout}>Logout</button>
                </div>
            </nav>

            <div className="container mt-4">
                <div className="card shadow-sm border-0 mb-4">
                    <ul className="nav nav-pills nav-justified p-2 bg-white rounded">
                        <li className="nav-item">
                            <button className={`nav-link py-3 ${activeTab === 'users' ? 'active' : 'text-dark'}`}
                                onClick={() => {
                                        setOpenLeaveSection(false);
                                        setActiveTab('users');
                                }}>
                                <i className="bi bi-people-fill me-2"></i> User Management
                            </button>
                        </li>
                        <li className="nav-item">
                            <button className={`nav-link py-3 ${activeTab === 'inventory' ? 'active' : 'text-dark'}`}
                                onClick={() => setActiveTab('inventory')}>
                                <i className="bi bi-box-seam me-2"></i> Inventory
                            </button>
                        </li>
                        <li className="nav-item">
                            <button className={`nav-link py-3 ${activeTab === 'movement' ? 'active' : 'text-dark'}`}
                                onClick={() => setActiveTab('movement')}>
                                <i className="bi bi-arrow-left-right me-2"></i> Inventory Movement
                            </button>
                        </li>
                    </ul>
                </div>

                <div className="bg-white p-4 rounded shadow-sm border">
                    {activeTab === 'users' && (
                        <UserManagement
                        user={user}
                        setUser={setUser}
                        openLeaveSection={openLeaveSection}
                        setOpenLeaveSection={setOpenLeaveSection} />
                    )}
                    {activeTab === 'inventory' && <Inventory user={user} />}
                    {activeTab === 'movement' && <InboundOutbound user={user} />}
                </div>
            </div>
        </div>
    );
};

export default Home;
