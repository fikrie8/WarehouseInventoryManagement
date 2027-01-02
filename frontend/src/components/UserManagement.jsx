import React, { useState, useEffect } from 'react';
import axios from 'axios';
import LeaveManagement from './LeaveManagement';

const UserManagement = ({ user, setUser, openLeaveSection, setOpenLeaveSection }) => {
    const [allUsers, setAllUsers] = useState([]);
    const [showUpdateModal, setShowUpdateModal] = useState(false);

    const [editData, setEditData] = useState({ 
        firstName: user?.firstName || '',
        lastName: user?.lastName || '',
        department: user?.department || 'USER',
        email: user?.email || ''
    });

    useEffect(() => {
        if (user.role === 'ADMIN' || user.role === 'MANAGER') {
            fetchAllUsers();
        }
    }, [user?.role]);

    useEffect(() => {
        if (user && showUpdateModal) {
            setEditData({
                firstName: user.firstName || '',
                lastName: user.lastName || '',
                department: user.department || 'USER',
                email: user.email || ''
            });
        }
    }, [showUpdateModal, user]);

    const handleChange = (e) => {
        setEditData({ ...editData, [e.target.name]: e.target.value });
    };

    const fetchAllUsers = async () => {
        try {
            const token = JSON.parse(localStorage.getItem("refreshToken"));
            const config = { 
                headers: 
                { 
                    Authorization: `Bearer ${token}` 
                } 
            };
            let url = "";
            if (user.role === 'ADMIN') {
                url = `/api/admin/get-user-info/all`;
            } else if (user.role === 'MANAGER') {
                url = `/api/manager/get-user-info/all`;
            }
            const response = await axios.get(url, config);
            if(response.data.statusCode === 200) {
                setAllUsers(response.data.listOfUsers || []);
            }
        } catch (err) { console.error("Fetch users failed", err); }
    };

    const handleDeleteUser = async (targetId) => {
        if (window.confirm("Are you sure you want to delete this user? This action cannot be undone.")) {
            try {
                const token = JSON.parse(localStorage.getItem("refreshToken"));
                const config = { 
                    headers: {
                         Authorization: `Bearer ${token}` 
                        } 
                };
                await axios.delete(`/api/admin/delete-user/${targetId}`, config);
                alert("User deleted successfully.");
                fetchAllUsers();
            } catch (err) {
                alert("Delete failed: " + (err.response?.data?.message || "Unauthorized"));
            }
        }
    };

    const handleUpdateInfo = async (e) => {
        e.preventDefault();
        try {
            let url = "/api/user/update-user";
            const token = JSON.parse(localStorage.getItem("refreshToken"));
            const config = { 
                headers: { 
                    Authorization: `Bearer ${token}` 
                } 
            };
            if (user.role === 'ADMIN') {
                url = `/api/admin/update-user`;
            } else if (user.role === 'MANAGER') {
                url = `/api/manager/update-user`;
            }

            const payload = {
                username: user?.username,
                user: {
                    firstName: editData.firstName,
                    lastName: editData.lastName,
                    department: editData.department,
                    email: editData.email
                }
            };
            
            const response = await axios.put(url, payload, config);
            const updateUser = response.data.user?response.data.user:response.data;
            setUser(updateUser);
            localStorage.setItem("user", JSON.stringify(updateUser));
            setShowUpdateModal(false);
            alert("Information updated!");
            window.location.reload();
        } catch (err) { 
            console.error("Update failed: ", err);
            alert("Update failed." + (err.response?.data?.message || "Unauthorized")); 
        }
    };

    // If openLeaveSection is true (from Notification click or Leave button), render LeaveManagement
    if (openLeaveSection) {
        return (
            <div className="animate-fade-in">
                <div className="d-flex justify-content-between align-items-center mb-4 pb-2 border-bottom">
                    <h4 className="mb-0">
                        <i className="bi bi-calendar-check me-2 text-primary"></i>
                        {user.role === 'USER' ? 'My Leave Requests' : 'Employee Leave Applications'}
                    </h4>
                    <button 
                        className="btn btn-outline-secondary btn-sm" 
                        onClick={() => setOpenLeaveSection(false)}
                    >
                        <i className="bi bi-arrow-left me-1"></i> Back to {user.role === 'USER' ? 'My Profile' : 'User Directory'}
                    </button>
                </div>

                <LeaveManagement user={user} setUser={setUser}/>
            </div>
        );
    }

    return (
        <div className="animate-fade-in">
            {user.role === 'USER' ? (
                <div className="row justify-content-center py-4">
                    <div className="col-md-6 card p-5 border-0 bg-light text-center shadow-sm">
                        <i className="bi bi-person-circle display-1 text-primary mb-3"></i>
                        <h2 className="fw-bold">{user.username}</h2>
                        <p className="text-muted mb-4">{user.email}</p>
                        <span className="badge bg-primary px-3 py-2 mb-4">{user.role}</span>
                        <div className="row g-2 mb-4">
                            <div className="col-6">
                                <div className="p-2 bg-white rounded border">
                                    <small className="text-muted d-block">Annual Leave</small>
                                    <strong className="fs-5 text-primary">{user.annualLeaveBalance ?? 0} days</strong>
                                </div>
                            </div>
                            <div className="col-6">
                                <div className="p-2 bg-white rounded border">
                                    <small className="text-muted d-block">Medical Leave</small>
                                    <strong className="fs-5 text-success">{user.medicalLeaveBalance ?? 0} days</strong>
                                </div>
                            </div>
                        </div>
                        <div className="d-grid gap-2">
                            <button className="btn btn-primary py-2" onClick={() => setShowUpdateModal(true)}>
                                <i className="bi bi-pencil-square me-2"></i> Update Information
                            </button>
                            <button className="btn btn-outline-primary py-2" onClick={() => setOpenLeaveSection(true)}>
                                <i className="bi bi-calendar-plus me-2"></i> Apply / View Leave
                            </button>
                        </div>
                    </div>
                </div>
            ) : (
                /* This table/view is only applicable for other role beside USER. (which is MANAGER & ADMIN role)*/
                <div>
                    <div className="d-flex justify-content-between align-items-center mb-4">
                        <h4>{user.role} View : User Directory</h4>
                        <div className="d-flex gap-2">
                            <button className="btn btn-primary btn-sm" onClick={() => setOpenLeaveSection(true)}>
                                <i className="bi bi-calendar-check me-1"></i> Leave Requests
                            </button>
                            <button className="btn btn-outline-primary btn-sm" onClick={() => setShowUpdateModal(true)}>
                                <i className="bi bi-person-gear me-1"></i> My Profile
                            </button>
                        </div>
                    </div>
                    <table className="table table-hover border shadow-sm align-middle">
                        <thead className="table-dark">
                            <tr>
                                <th>Username</th>
                                <th>Email</th>
                                <th>Role</th>
                                {user.role === 'ADMIN' && <th className="text-center">Actions</th>}
                            </tr>
                        </thead>
                        <tbody>
                            {allUsers.map(u => (
                                <tr key={u.id}>
                                    <td>{u.username} {u.id === user.id && <small className="text-muted">(You)</small>}</td>
                                    <td>{u.email}</td>
                                    <td>
                                        <span className={`badge ${u.role === 'ADMIN' ? 'bg-danger' : 'bg-info'}`}>
                                            {u.role}
                                        </span>
                                    </td>
                                    {/* I need to make sure only ADMIN has this column */}
                                    {user.role === 'ADMIN' && (
                                        <td className="text-center">
                                            {u.id !== user.id ? (
                                                <button 
                                                    className="btn btn-sm btn-outline-danger" 
                                                    onClick={() => handleDeleteUser(u.id)}>
                                                    <i className="bi bi-trash"></i> Delete
                                                </button>
                                            ) : (
                                                <span className="text-muted small">System Owner</span>
                                            )}
                                        </td>
                                    )}
                                </tr>
                            ))}
                        </tbody>
                    </table>
                </div>
            )}

            {/* This is the Modal that will Popup when a user press MyProfile */}
            {showUpdateModal && (
                <div className="custom-modal-overlay">
                    <div className="custom-modal-content card p-4 border-0 shadow">
                        <h5 className="mb-3 fw-bold">Update My Information</h5>
                        <form onSubmit={handleUpdateInfo}>
                            <div className="mb-3">
                                <label className="form-label small fw-bold">First Name</label>
                                <input  type="text"
                                        name="firstName"
                                        className="form-control" 
                                        value={editData.firstName} 
                                        onChange={handleChange}
                                        required/>
                            </div>
                            <div className="mb-3">
                                <label className="form-label small fw-bold">Last Name</label>
                                <input  type="text"
                                        name="lastName"
                                        className="form-control"
                                        value={editData.lastName}
                                        onChange={handleChange}
                                        required/>
                            </div>
                            {user.role === 'MANAGER' && (
                            <div className="mb-3">
                                <label className="form-label">Department</label>
                                <select 
                                    name="department" 
                                    className="form-select" 
                                    value={editData.department} 
                                    onChange={handleChange}
                                    required
                                >
                                    <option value="ADMIN">Human Resource</option>
                                    <option value="MANAGEMENT">Management</option>
                                    <option value="LOGISTIC">Logistic</option>
                                    <option value="USER">User</option>
                                </select>
                            </div>
                            )}
                            <div className="mb-4">
                                <label className="form-label small fw-bold">Email Address</label>
                                <input  type="email"
                                        name="email"
                                        className="form-control"
                                        value={editData.email}
                                        onChange={handleChange}
                                        required />
                            </div>
                            <div className="row g-2 mb-4">
                                <div className="col-6">
                                    <label className="form-label small fw-bold text-muted">Annual Leave (View Only)</label>
                                    <input
                                        type="text"
                                        className="form-control bg-light"
                                        value={`${user.annualLeaveBalance ?? 0} days`}
                                        disabled
                                        readOnly
                                    />
                                </div>
                                <div className="col-6">
                                    <label className="form-label small fw-bold text-muted">Medical Leave (View Only)</label>
                                    <input
                                        type="text"
                                        className="form-control bg-light"
                                        value={`${user.medicalLeaveBalance ?? 0} days`}
                                        disabled
                                        readOnly
                                    />
                                </div>
                            </div>
                            <div className="d-flex justify-content-end gap-2">
                                <button type="button" className="btn btn-light" onClick={() => setShowUpdateModal(false)}>Cancel</button>
                                <button type="submit" className="btn btn-primary">Save Changes</button>
                            </div>
                        </form>
                    </div>
                </div>
            )}
        </div>
    );
};

export default UserManagement;
