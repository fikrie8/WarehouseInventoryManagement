import React, { useState, useEffect } from 'react';
import axios from 'axios';

const LeaveManagement = ({ user }) => {
    const isManagerOrAdmin = user?.role === 'MANAGER' || user?.role === 'ADMIN';
    const [viewMode, setViewMode] = useState(isManagerOrAdmin? 'team' : 'personal');
    const [leaveList, setLeaveList] = useState([]);
    const [loading, setLoading] = useState(false);

    // Form state for regular USER applying for leave
    const [formData, setFormData] = useState({
        leaveType: 'ANNUAL',
        startDate: '',
        endDate: '',
        reason: ''
    });

    // Fetch leave requests on component mount
    useEffect(() => {
        if (user) {
            fetchLeaveRequests();
        }
    }, [user, viewMode]);

    const getAuthConfig = () => {
        const token = JSON.parse(localStorage.getItem("refreshToken"));
        return {
            headers: {
                Authorization: `Bearer ${token}`
            }
        };
    };

    // 1. Fetch leave records (All applications for Manager/Admin, personal history for User)
    const fetchLeaveRequests = async () => {
        setLoading(true);
        try {
            const url = (isManagerOrAdmin && viewMode === 'team')
                ? `/api/leave/all`
                : `/api/leave/my-leaves/${user.username}`;

            const response = await axios.get(url, getAuthConfig());
            setLeaveList(response.data || []);
        } catch (err) {
            console.error("Failed to fetch leave requests:", err);
        } finally {
            setLoading(false);
        }
    };

    // 2. Handle form input changes
    const handleChange = (e) => {
        setFormData({ ...formData, [e.target.name]: e.target.value });
    };

    // 3. Submit new leave application (Triggers Manager notification on backend)
    const handleApplyLeave = async (e) => {
        e.preventDefault();
        if (new Date(formData.endDate) < new Date(formData.startDate)) {
            alert("End date cannot be earlier than start date.");
            return;
        }

        try {
            const payload = {
                username: user.username,
                leaveType: formData.leaveType,
                startDate: formData.startDate,
                endDate: formData.endDate,
                reason: formData.reason
            };

            await axios.post(`/api/leave/apply`, payload, getAuthConfig());
            alert("Leave application submitted!");

            // Reset form and refresh table
            setFormData({
                leaveType: 'ANNUAL',
                startDate: '',
                endDate: '',
                reason: ''
            });
            fetchLeaveRequests();
        } catch (err) {
            console.error("Leave submission failed:", err);
            alert("Failed to submit leave: " + (err.response?.data?.message || "Server Error"));
        }
    };

    // 4. Manager/Admin Action: Approve or Reject leave (Triggers User notification on backend)
    const handleUpdateStatus = async (leaveId, decision) => {
        if (!window.confirm(`Are you sure you want to ${decision.toLowerCase()} this leave request?`)) {
            return;
        }

        try {
            await axios.put(`/api/leave/${leaveId}/status`, { status: decision }, getAuthConfig());
            alert(`Leave request ${decision.toLowerCase()}!`);
            fetchLeaveRequests();
        } catch (err) {
            console.error("Status update failed:", err);
            alert("Action failed: " + (err.response?.data?.message || "Unauthorized"));
        }
    };

    const getStatusBadge = (status) => {
        switch (status) {
            case 'APPROVED':
                return 'bg-success';
            case 'REJECTED':
                return 'bg-danger';
            default:
                return 'bg-warning text-dark';
        }
    };

    const showPersonalForm = !isManagerOrAdmin || viewMode === 'personal';

        return (
            <div>
                {isManagerOrAdmin && (
                    <div className="btn-group mb-4" role="group">
                        <button
                            type="button"
                            className={`btn btn-sm ${viewMode === 'team' ? 'btn-primary' : 'btn-outline-primary'}`}
                            onClick={() => setViewMode('team')}>
                            <i className="bi bi-people me-1"></i> Team Leave Approvals
                        </button>
                        <button
                            type="button"
                            className={`btn btn-sm ${viewMode === 'personal' ? 'btn-primary' : 'btn-outline-primary'}`}
                            onClick={() => setViewMode('personal')}>
                            <i className="bi bi-calendar-plus me-1"></i> Apply / My Leave
                        </button>
                    </div>
                )}

                <div className="row g-4">
                    {showPersonalForm && (
                        <div className="col-lg-4">
                            <div className="card border-0 bg-light p-4 shadow-sm">
                                <h5 className="fw-bold mb-3">
                                    <i className="bi bi-pencil-square me-2 text-primary"></i>
                                    Apply for Leave
                                </h5>
                                <div className="d-flex justify-content-between gap-2 mb-3">
                                    <div className="flex-fill bg-white p-2 rounded border text-center">
                                        <small className="text-muted d-block">Annual Left</small>
                                        <strong className="text-primary">{user?.annualLeaveBalance ?? 0} days</strong>
                                    </div>
                                    <div className="flex-fill bg-white p-2 rounded border text-center">
                                        <small className="text-muted d-block">Medical Left</small>
                                        <strong className="text-success">{user?.medicalLeaveBalance ?? 0} days</strong>
                                    </div>
                                </div>
                                <form onSubmit={handleApplyLeave}>
                                    <div className="mb-3">
                                        <label className="form-label small fw-bold">Leave Type</label>
                                        <select
                                            name="leaveType"
                                            className="form-select"
                                            value={formData.leaveType}
                                            onChange={handleChange}
                                            required
                                        >
                                            <option value="ANNUAL">Annual Leave</option>
                                            <option value="MEDICAL">Medical / Sick Leave</option>
                                            <option value="EMERGENCY">Emergency Leave</option>
                                            <option value="UNPAID">Unpaid Leave</option>
                                        </select>
                                    </div>

                                    <div className="mb-3">
                                        <label className="form-label small fw-bold">Start Date</label>
                                        <input
                                            type="date"
                                            name="startDate"
                                            className="form-control"
                                            value={formData.startDate}
                                            onChange={handleChange}
                                            required
                                        />
                                    </div>

                                    <div className="mb-3">
                                        <label className="form-label small fw-bold">End Date</label>
                                        <input
                                            type="date"
                                            name="endDate"
                                            className="form-control"
                                            value={formData.endDate}
                                            onChange={handleChange}
                                            required
                                        />
                                    </div>

                                    <div className="mb-4">
                                        <label className="form-label small fw-bold">Reason</label>
                                        <textarea
                                            name="reason"
                                            className="form-control"
                                            rows="3"
                                            placeholder="Briefly describe your reason..."
                                            value={formData.reason}
                                            onChange={handleChange}
                                            required
                                        ></textarea>
                                    </div>

                                    <button type="submit" className="btn btn-primary w-100 py-2">
                                        <i className="bi bi-send me-2"></i> Submit Request
                                    </button>
                                </form>
                            </div>
                        </div>
                    )}

                                {/* Right / Full-Width Column: Leave Requests Table */}
                <div className={showPersonalForm ? 'col-lg-8' : 'col-12'}>
                    <div className="d-flex justify-content-between align-items-center mb-3">
                        <h5 className="fw-bold mb-0">
                            {!showPersonalForm ? 'All Employee Leave Requests' : 'My Leave History'}
                        </h5>
                        <button
                            className="btn btn-outline-secondary btn-sm"
                            onClick={fetchLeaveRequests}
                            disabled={loading}
                        >
                            <i className="bi bi-arrow-clockwise me-1"></i> Refresh
                        </button>
                    </div>

                    {loading ? (
                        <div className="text-center py-5 text-muted">Loading leave records...</div>
                    ) : leaveList.length === 0 ? (
                        <div className="alert alert-light border text-center py-4 text-muted">
                            No leave records found.
                        </div>
                    ) : (
                        <div className="table-responsive">
                            <table className="table table-hover border shadow-sm align-middle">
                                <thead className="table-dark">
                                    <tr>
                                        {!showPersonalForm && <th>Employee</th>}
                                        <th>Type</th>
                                        <th>Duration</th>
                                        <th>Reason</th>
                                        <th>Status</th>
                                        {!showPersonalForm && <th className="text-center">Actions</th>}
                                    </tr>
                                </thead>
                                <tbody>
                                    {leaveList.map((leave) => (
                                        <tr key={leave.id}>
                                            {!showPersonalForm && (
                                                <td className="fw-bold">
                                                    {leave.username} {leave.username === user.username && <small className="text-muted">(You)</small>}
                                                </td>
                                            )}
                                            <td>
                                                <span className="badge bg-secondary">{leave.leaveType}</span>
                                            </td>
                                            <td className="small">
                                                {leave.startDate} <span className="text-muted">to</span> {leave.endDate}
                                            </td>
                                            <td className="small" style={{ maxWidth: '220px' }}>
                                                {leave.reason}
                                            </td>
                                            <td>
                                                <span className={`badge ${getStatusBadge(leave.status)}`}>
                                                    {leave.status}
                                                </span>
                                            </td>
                                            {!showPersonalForm && (
                                                <td className="text-center">
                                                    {leave.status === 'PENDING' ? (
                                                        leave.username !== user.username ? (
                                                            <div className="d-flex justify-content-center gap-2">
                                                                <button
                                                                    className="btn btn-success btn-sm"
                                                                    onClick={() => handleUpdateStatus(leave.id, 'APPROVED')}
                                                                >
                                                                    <i className="bi bi-check-lg me-1"></i> Approve
                                                                </button>
                                                                <button
                                                                    className="btn btn-danger btn-sm"
                                                                    onClick={() => handleUpdateStatus(leave.id, 'REJECTED')}
                                                                >
                                                                    <i className="bi bi-x-lg me-1"></i> Reject
                                                                </button>
                                                            </div>
                                                        ) : (
                                                            <span className="text-muted small">Awaiting Admin/Peer</span>
                                                        )
                                                    ) : (
                                                        <span className="text-muted small">Processed</span>
                                                    )}
                                                </td>
                                            )}
                                        </tr>
                                    ))}
                                </tbody>
                            </table>
                        </div>
                    )}
                </div>
            </div>
        </div>
    );
};

export default LeaveManagement;
