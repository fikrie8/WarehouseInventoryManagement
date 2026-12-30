import React, { useState, useEffect, useMemo } from 'react';
import axios from 'axios';
import { getErrorMessage } from '../utilities/ErrorHandler';
import { EXCEL_TEMPLATES } from '../config/excelTemplates';
import { prepareExcelUploadPayload } from '../utilities/UploadExcelHandler';

const InboundOutbound = ({ user }) => {
    const [subTab, setSubTab] = useState('inbound');
    const [data, setData] = useState([]);
    const [loading, setLoading] = useState(true);
    const [showModal, setShowModal] = useState(false);
    const [editingId, setEditingId] = useState(null);
    const [sortConfig, setSortConfig] = useState({key: 'date', direction: 'desc'})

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

    const formatDateOnly = (rawData) => {
        if (!rawData) return '';
        return String(rawData).split('T')[0];
    };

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

    const handleSort = (key) => {
        setSortConfig((prev) => ({
            key,
            direction: prev.key === key && prev.direction === 'asc' ? 'desc' : 'asc'
        }));
    };

    const sortedData = useMemo(() => {
        const items = [...data];
        if (!sortConfig.key) return items;

        items.sort((a, b) => {
            let valA, valB;
            switch (sortConfig.key) {
                case 'reference':
                    valA = a.reference || '';
                    valB = b.reference || '';
                    break;
                case 'date':
                    valA = formatDateOnly(a.dateReceived || a.dateShipped);
                    valB = formatDateOnly(b.dateReceived || b.dateShipped);
                    break;
                case 'productSku':
                    valA = a.productSku || a.inventory?.sku || '';
                    valB = b.productSku || b.inventory?.sku || '';
                    break;
                case 'quantity':
                    valA = Number(a.quantity) || 0;
                    valB = Number(b.quantity) || 0;
                    return sortConfig.direction === 'asc' ? valA - valB : valB - valA;
                case 'place':
                    valA = a.location || a.destination || '';
                    valB = b.location || b.destination || '';
                    break;
                case 'remarks':
                    valA = a.remarks || '';
                    valB = b.remarks || '';
                    break;
                default:
                    return 0;
            }
            const comparison = String(valA).localeCompare(String(valB), undefined, { numeric: true, sensitivity: 'base' });
            return sortConfig.direction === 'asc' ? comparison : -comparison;
        });
        return items;
    }, [data, sortConfig]);

    const handleRowClick = (item) => {
        if (!canManage) return;
        setEditingId(item.id);
        setFormData({
            reference: item.reference || '',
            dateReceived: formatDateOnly(item.dateReceived),
            dateShipped: formatDateOnly(item.dateShipped),
            productSku: item.productSku || item.inventory?.sku || '',
            quantity: item.quantity || 0,
            location: item.location || '',
            destination: item.destination || '',
            remarks: item.remarks || ''
        });
        setShowModal(true);
    };

    const handleSaveMovement = async (e) => {
        e.preventDefault();
        try {
            const token = JSON.parse(localStorage.getItem("refreshToken"));
            const config = {
                headers: {
                    Authorization: `Bearer ${token}`
                }
            };

            const payload = {
                ...formData,
                quantity: Number(formData.quantity)
            };

            let response;
            if (editingId) {
                const updateUrl = subTab === 'inbound'
                    ? `/api/inbound/update/${editingId}`
                    : `/api/outbound/update/${editingId}`;
                response = await axios.put(updateUrl, payload, config);
            } else {
                const createUrl = subTab === 'inbound'
                    ? '/api/inbound/register-inbound/single-upload'
                    : '/api/outbound/register-outbound/single-upload';
                response = await axios.post(createUrl, payload, config);
            }

            if (response.data.statusCode === 200) {
                alert(`${subTab.toUpperCase()} successfully ${editingId ? 'updated' : 'recorded'}!`);
                setShowModal(false);
                resetForm();
                fetchData();
            } else {
                setShowModal(false);
                alert(`Failed to ${editingId ? 'Update' : 'Add'} ${subTab.toUpperCase()}`);
            }
        } catch (err) {
            const errorMessage = getErrorMessage(err);
            alert(`Error. Failed to ${editingId ? 'update' : 'add'} ${subTab.toUpperCase()}.\nError details: ` + errorMessage);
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
        setEditingId(null)
        setFormData({
            reference: '', dateReceived: '', dateShipped: '',
            productSku: '', quantity: 0, location: '',
            destination: '', remarks: ''
        });
    };

    const activeColumns = subTab === 'inbound' ? EXCEL_TEMPLATES.INBOUND : EXCEL_TEMPLATES.OUTBOUND;

    const renderSortArrow = (columnKey) => {
        if (sortConfig.key !== columnKey) return <span className="text-muted ms-1">⇅</span>;
        return <span className="ms-1">{sortConfig.direction === 'asc' ? '▲' : '▼'}</span>;
    };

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
                            <th style={{ cursor: 'pointer' }} onClick={() => handleSort('reference')}>
                                Reference {renderSortArrow('reference')}
                            </th>
                            <th style={{ cursor: 'pointer' }} onClick={() => handleSort('date')}>
                                Date {subTab === 'inbound' ? 'Received' : 'Shipped'} {renderSortArrow('date')}
                            </th>
                            <th style={{ cursor: 'pointer' }} onClick={() => handleSort('productSku')}>
                                Product SKU {renderSortArrow('productSku')}
                            </th>
                            <th style={{ cursor: 'pointer' }} onClick={() => handleSort('quantity')}>
                                Quantity {renderSortArrow('quantity')}
                            </th>
                            <th style={{ cursor: 'pointer' }} onClick={() => handleSort('place')}>
                                {subTab === 'inbound' ? 'Location' : 'Destination'} {renderSortArrow('place')}
                            </th>
                            <th style={{ cursor: 'pointer' }} onClick={() => handleSort('remarks')}>
                                Remarks {renderSortArrow('remarks')}
                            </th>
                        </tr>
                    </thead>
                    <tbody>
                        {!loading && sortedData.length > 0 ? sortedData.map(item => (
                            <tr
                                key={item.id}
                                style={{ cursor: canManage ? 'pointer' : 'default' }}
                                title={canManage ? 'Click to edit record' : ''}
                                onClick={() => handleRowClick(item)}
                            >
                                <td className="fw-bold">{item.reference}</td>
                                <td>{formatDateOnly(item.dateReceived || item.dateShipped) || '-'}</td>
                                <td><span className="badge bg-light text-dark border">{item.productSku || item.inventory?.sku || '-'}</span></td>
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
                        <h4 className="fw-bold mb-4">
                            {editingId ? 'Update' : 'New'} {subTab === 'inbound' ? 'Inbound Receipt' : 'Outbound Shipment'}
                        </h4>
                        <form onSubmit={handleSaveMovement}>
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
                                <button type="button" className="btn btn-light" onClick={() => { setShowModal(false); resetForm(); }}>Cancel</button>
                                <button type="submit" className={`btn ${subTab === 'inbound' ? 'btn-success' : 'btn-warning px-4'}`}>
                                    {editingId ? 'Update' : 'Save'} {subTab}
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
