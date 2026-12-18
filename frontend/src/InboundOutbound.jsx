import React, { useState, useEffect } from 'react';
import axios from 'axios';
import { getErrorMessage } from './utilities/ErrorHandler';
import { EXCEL_TEMPLATES } from './config/excelTemplates';
import { prepareExcelUploadPayload } from './utilities/UploadExcelHandler';

const InboundOutbound = ({ user }) => {
    const [subTab, setSubTab] = useState('inbound');
    const [data, setData] = useState([]);
    const [loading, setLoading] = useState(true);
    const [showModal, setShowModal] = useState(false);

    // Bulk Excel Upload States
    const [showUploadModal, setShowUploadModal] = useState(false);
    const [selectedFile, setSelectedFile] = useState(null);
    const [uploading, setUploading] = useState(false);
    const [uploadStatus, setUploadStatus] = useState({ type: '', message: '' });

    const [formData, setFormData] = useState({
        reference: '',
        dateReceived: '',
        dateShipped: '',
        productSku: '',
        quantity: 0,
        location: '',   
        destination: '',
        remarks: ''
    });

    const canManage = user?.role?.toUpperCase().includes("USER") || 
                        user?.role?.toUpperCase().includes("ADMIN") || 
                        user?.role?.toUpperCase().includes("MANAGER");

    const fetchData = async () => {
        setLoading(true);
        try {
            const token = JSON.parse(localStorage.getItem("refreshToken"));
            const config = { 
                headers: { 
                    Authorization: `Bearer ${token}` 
                } 
            };
            const endpoint = subTab === 'inbound' ? 'inbound/get-all' : 'outbound/get-all';
            const res = await axios.get(`/api/${endpoint}`, config);
            const list = res.data.listOfInbound || res.data.listOfOutbound || [];
            setData(Array.isArray(list) ? list : []);
        } catch (err) {
            const errorMessage = getErrorMessage(err);
            console.error("Fetch error:", errorMessage);
            setData([]);
        } finally {
            setLoading(false);
        }
    };

    useEffect(() => {
        fetchData();
    }, [subTab]);

    const handleAddMovement = async (e) => {
        e.preventDefault();
        try {
            const token = JSON.parse(localStorage.getItem("refreshToken"));
            const config = { 
                headers: { 
                    Authorization: `Bearer ${token}` 
                } 
            };
            const endpoint = subTab === 'inbound' ? 'inbound/register-inbound/single-upload' : 'outbound/register-outbound/single-upload';
            const response = await axios.post(`/api/${endpoint}`, formData, config);
            if (response.data.statusCode == 200) {
                alert(`${subTab.toUpperCase()} successfully recorded!`);
                setShowModal(false);
                resetForm();
                fetchData();
            } else {
                alert(`Failed to Add ${subTab.toUpperCase()}`);
                setShowModal(false);
            }
        } catch (err) {
            const errorMessage = getErrorMessage(err);
            alert(`Error. Failed to add ${subTab.toUpperCase()}.\nError details: ` + errorMessage);
            console.error("Failed to add inbound/outbound. Error details: " + errorMessage);
        }
    };

    const handleUploadMovementByExcel = async (e) => {
        e.preventDefault();
        if (!selectedFile) return;

        try {
            setUploading(true);
            setUploadStatus({ type: '', message: '' });

            const template = subTab === 'inbound' ? EXCEL_TEMPLATES.INBOUND : EXCEL_TEMPLATES.OUTBOUND;
            const { formData: uploadPayload } = await prepareExcelUploadPayload(selectedFile, template);

            const token = JSON.parse(localStorage.getItem("refreshToken"));
            const config = {
                headers: { Authorization: `Bearer ${token}` }
            };

            const endpoint = subTab === 'inbound'
                ? '/api/inbound/register-inbound/bulk-upload'
                : '/api/outbound/register-outbound/bulk-upload';

            const response = await axios.post(endpoint, uploadPayload, config);

            if (response.data?.statusCode === 200 || response.status === 200) {
                setUploadStatus({
                    type: 'success',
                    message: response.data?.message || `Bulk ${subTab} data imported successfully!`
                });
                setSelectedFile(null);
                fetchData();
                setTimeout(() => {
                    setShowUploadModal(false);
                    setUploadStatus({ type: '', message: '' });
                }, 2500);
            }
        } catch (err) {
            const errorMessage = getErrorMessage(err);
            setUploadStatus({
                type: 'danger',
                message: errorMessage
            });
        } finally {
            setUploading(false);
        }
    };

    const closeUploadModal = () => {
        setShowUploadModal(false);
        setUploadStatus({ type: '', message: '' });
        setSelectedFile(null);
    };

    const resetForm = () => {
        setFormData({
            reference: '', dateReceived: '', dateShipped: '',
            productSku: '', quantity: 0, location: '',
            destination: '', remarks: ''
        });
    };

    const activeColumns = subTab === 'inbound' ? EXCEL_TEMPLATES.INBOUND : EXCEL_TEMPLATES.OUTBOUND;

    return (
        <div className="animate-fade-in">
            <div className="d-flex justify-content-between align-items-center mb-4">
                <div className="btn-group shadow-sm">
                    <button 
                        className={`btn ${subTab === 'inbound' ? 'btn-primary' : 'btn-outline-primary'}`}
                        onClick={() => setSubTab('inbound')}>
                        <i className="bi bi-download me-2"></i>Inbound Logs
                    </button>
                    <button 
                        className={`btn ${subTab === 'outbound' ? 'btn-primary' : 'btn-outline-primary'}`}
                        onClick={() => setSubTab('outbound')}>
                        <i className="bi bi-upload me-2"></i>Outbound Logs
                    </button>
                </div>

                {canManage && (
                    <div className="d-flex gap-2">
                        <button
                            className={`btn ${subTab === 'inbound' ? 'btn-outline-success' : 'btn-outline-warning text-dark'} d-flex align-items-center justify-content-center gap-1`}
                            onClick={() => setShowUploadModal(true)}>
                            <i className="bi bi-file-earmark-excel me-1"></i>
                            Import Excel
                        </button>
                        <button 
                            className={`btn ${subTab === 'inbound' ? 'btn-success' : 'btn-warning text-dark'}`}
                            onClick={() => { resetForm(); setShowModal(true); }}>
                            <i className="bi bi-plus-circle me-2"></i>
                            Add {subTab === 'inbound' ? 'Inbound' : 'Outbound'}
                        </button>
                    </div>
                )}
            </div>

            <div className="table-responsive border rounded bg-white shadow-sm">
                <table className="table table-hover mb-0">
                    <thead className={subTab === 'inbound' ? "table-success" : "table-warning"}>
                        <tr>
                            <th>Reference</th>
                            <th>Date {subTab === 'inbound' ? 'Received' : 'Shipped'}</th>
                            <th>Product SKU</th>
                            <th>Quantity</th>
                            <th>{subTab === 'inbound' ? 'Location' : 'Destination'}</th>
                            <th>Remarks</th>
                        </tr>
                    </thead>
                    <tbody>
                        {!loading && data.length > 0 ? data.map(item => (
                            <tr key={item.id}>
                                <td className="fw-bold">{item.reference}</td>
                                <td>{item.dateReceived || item.dateShipped || '-'}</td>
                                <td><span className="badge bg-light text-dark border">{item.productSku || item.inventory?.sku}</span></td>
                                <td className={subTab === 'inbound' ? "text-success fw-bold" : "text-danger fw-bold"}>
                                    {subTab === 'inbound' ? '+' : '-'}{item.quantity}
                                </td>
                                <td>{item.location || item.destination || '-'}</td>
                                <td className="small text-muted">{item.remarks}</td>
                            </tr>
                        )) : (
                            <tr><td colSpan="6" className="text-center py-4 text-muted">
                                {loading ? 'Loading records...' : `No ${subTab} records found.`}
                            </td></tr>
                        )}
                    </tbody>
                </table>
            </div>

            {showModal && (
                <div className="custom-modal-overlay">
                    <div className="custom-modal-content card p-4 shadow-lg border-0" style={{maxWidth: '500px'}}>
                        <h4 className="fw-bold mb-4">New {subTab === 'inbound' ? 'Inbound Receipt' : 'Outbound Shipment'}</h4>
                        <form onSubmit={handleAddMovement}>
                            <div className="row g-3">
                                <div className="col-12">
                                    <label className="form-label small fw-bold">Reference Number</label>
                                    <input type="text" className="form-control" placeholder="REF-0000"
                                        value={formData.reference} onChange={(e) => setFormData({...formData, reference: e.target.value})} />
                                </div>
                                <div className="col-md-6">
                                    <label className="form-label small fw-bold">Date {subTab === 'inbound' ? 'Received' : 'Shipped'}</label>
                                    <input type="date" className="form-control" required
                                        value={subTab === 'inbound' ? formData.dateReceived : formData.dateShipped} 
                                        onChange={(e) => setFormData({...formData, [subTab === 'inbound' ? 'dateReceived' : 'dateShipped']: e.target.value})} />
                                </div>
                                <div className="col-md-6">
                                    <label className="form-label small fw-bold">Product SKU</label>
                                    <input type="text" className="form-control" required placeholder="SKU Code"
                                        value={formData.productSku} onChange={(e) => setFormData({...formData, productSku: e.target.value})} />
                                </div>
                                <div className="col-md-6">
                                    <label className="form-label small fw-bold">Quantity</label>
                                    <input type="number" className="form-control" required min="1"
                                        value={formData.quantity} onChange={(e) => setFormData({...formData, quantity: e.target.value})} />
                                </div>
                                <div className="col-md-6">
                                    <label className="form-label small fw-bold">{subTab === 'inbound' ? 'Storage Location' : 'Destination'}</label>
                                    <input type="text" className="form-control" required placeholder={subTab === 'inbound' ? "e.g. Aisle 5" : "e.g. Customer Name"}
                                        value={subTab === 'inbound' ? formData.location : formData.destination} 
                                        onChange={(e) => setFormData({...formData, [subTab === 'inbound' ? 'location' : 'destination']: e.target.value})} />
                                </div>
                                <div className="col-12">
                                    <label className="form-label small fw-bold">Remarks</label>
                                    <textarea className="form-control" rows="2"
                                        value={formData.remarks} onChange={(e) => setFormData({...formData, remarks: e.target.value})}></textarea>
                                </div>
                            </div>
                            <div className="d-flex justify-content-end gap-2 mt-4 pt-3 border-top">
                                <button type="button" className="btn btn-light" onClick={() => setShowModal(false)}>Cancel</button>
                                <button type="submit" className={`btn ${subTab === 'inbound' ? 'btn-success' : 'btn-warning px-4'}`}>
                                    Save {subTab}
                                </button>
                            </div>
                        </form>
                    </div>
                </div>
            )}

            {showUploadModal && (
                <div className="custom-modal-overlay">
                    <div className="custom-modal-content card p-4 shadow-lg border-0" style={{ maxWidth: '480px' }}>
                        <div className="d-flex justify-content-between align-items-center mb-3">
                            <h4 className="fw-bold mb-0">
                                Bulk {subTab === 'inbound' ? 'Inbound' : 'Outbound'} Import
                            </h4>
                            <button
                                type="button"
                                className="btn-close"
                                disabled={uploading}
                                onClick={closeUploadModal}
                            ></button>
                        </div>

                        <p className="text-muted small mb-4">
                            Upload a standard Excel spreadsheet (<code className="text-dark">.xlsx</code> or <code className="text-dark">.xls</code>) 
                            containing the following ordered data layout columns:
                            <strong className="d-block mt-1 text-dark">
                                {activeColumns.join(', ')}
                            </strong>
                        </p>

                        <form onSubmit={handleUploadMovementByExcel}>
                            <div className="mb-3">
                                <label className="form-label small fw-bold">Choose Excel File</label>
                                <input
                                    type="file"
                                    className="form-control"
                                    accept=".xlsx, .xls"
                                    disabled={uploading}
                                    required
                                    onChange={(e) => setSelectedFile(e.target.files?.[0] || null)}
                                />
                            </div>

                                                        {uploadStatus.message && (
                                <div className={`alert alert-${uploadStatus.type} small py-2 my-3`} role="alert">
                                    {uploadStatus.message}
                                </div>
                            )}

                            <div className="d-flex justify-content-end gap-2 mt-4">
                                <button
                                    type="button"
                                    className="btn btn-secondary"
                                    disabled={uploading}
                                    onClick={closeUploadModal}
                                >
                                    Cancel
                                </button>

                                <button
                                    type="submit"
                                    className="btn btn-primary d-flex align-items-center gap-2"
                                    disabled={!selectedFile || uploading}
                                >
                                    {uploading ? (
                                        <>
                                            <span className="spinner-border spinner-border-sm" role="status" aria-hidden="true"></span>
                                            Processing...
                                        </>
                                    ) : (
                                        'Upload & Process All'
                                    )}
                                </button>
                            </div>
                        </form>
                    </div>
                </div>
            )}
        </div>
    );
};

export default InboundOutbound;
