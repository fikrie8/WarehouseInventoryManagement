import React, { useState, useEffect, useMemo } from 'react';
import axios from 'axios';
import { ResponsiveContainer, BarChart, Bar, XAxis, YAxis, Tooltip, CartesianGrid, Legend } from 'recharts';
import { getErrorMessage } from '../utilities/ErrorHandler';


const InventoryAnalysis = () => {
    // 1. Sub-tab state: 'DAILY' | 'INBOUND' | 'OUTBOUND'
    const [activeSubTab, setActiveSubTab] = useState('DAILY');

    // 2. Date Helpers
    const todayStr = new Date().toLocaleDateString('en-CA');
    const thirtyDaysAgoDate = new Date();
    thirtyDaysAgoDate.setDate(thirtyDaysAgoDate.getDate() - 30);
    const defaultStartDate = thirtyDaysAgoDate.toLocaleDateString('en-CA');
    
    // 3. Daily Report state (defaults to today's YYYY-MM-DD)
    const [selectedDate, setSelectedDate] = useState(todayStr);
    const [dailyData, setDailyData] = useState([]);

    // 5. Inbound & Outbound Top Movers state
    const [limit, setLimit] = useState(5);
    const [startDate, setStartDate] = useState(defaultStartDate);
    const [endDate, setEndDate] = useState(todayStr);
    const [topData, setTopData] = useState([]);

    // 6. UI & Client-Side Sorting state
    const [loading, setLoading] = useState(false);
    const [error, setError] = useState('');
    const [sortConfig, setSortConfig] = useState({ key: null, direction: 'asc' });

    const getAuthConfig = () => {
        const token = JSON.parse(localStorage.getItem('refreshToken'));
        return {
            headers: { Authorization: `Bearer ${token}` }
        };
    };

    //Fetch Daily Report
    const fetchDailyReport = async (dateToFetch = selectedDate) => {
        setLoading(true);
        setError('');
        setSortConfig({ key: null, direction: 'asc' });
        try {
            const params = dateToFetch ? { date: dateToFetch } : {};
            const response = await axios.get('/api/inventory/analysis/daily-report', {
                ...getAuthConfig(),
                params
            });
            if (response.data?.statusCode === 200) {
                setDailyData(response.data.dailyReport || []);
            }
        } catch (err) {
            setError(getErrorMessage(err));
        } finally {
            setLoading(false);
        }
    };

    // Fetch Top Inbound or Top Outbound Report
    const fetchTopMoversReport = async (type, customLimit = limit, customStart = startDate, customEnd = endDate) => {
        if (!customStart || !customEnd) {
            setError("Please select both a Start Date and End Date.");
            return;
        }
        if (customStart > customEnd) {
            setError("Start Date cannot be after End Date");
            return;
        }
        setLoading(true);
        setError('');
        setSortConfig({ key: null, direction: 'asc' });
        try {
            const endpoint = type === 'INBOUND'
                ? '/api/inventory/analysis/top-inbound'
                : '/api/inventory/analysis/top-outbound';
            const params = { 
                limit: customLimit,
                startDate: customStart,
                endDate: customEnd
            };
            const response = await axios.get(endpoint, {
                ...getAuthConfig(),
                params
            });
            if (response.data?.statusCode === 200) {
                const list = type === 'INBOUND'
                    ? response.data.topInboundReport
                    : response.data.topOutboundReport;
                setTopData(list || []);
            }
        } catch (err) {
            setError(getErrorMessage(err));
        } finally {
            setLoading(false);
        }
    };

    // Automatically re-fetch whenever sub-tab or Top 5/10/50 dropdown changes
    useEffect(() => {
        if (activeSubTab === 'DAILY') {
            fetchDailyReport(selectedDate || todayStr);
        } else {
            const validStart = startDate || defaultStartDate;
            const validEnd = endDate || todayStr;
            if (!startDate) {
                setStartDate(validStart);
            }
            if (!endDate) {
                setEndDate(validEnd);
            }
            fetchTopMoversReport(activeSubTab, limit, validStart, validEnd);
        }
    }, [activeSubTab, limit]);

        // --- FILTER HANDLERS ---

    // 1. When manager picks a different date on the Daily Report tab
    const handleDailyDateChange = (newDate) => {
        setSelectedDate(newDate);
        fetchDailyReport(newDate);
    };

    // 2. When manager clicks "Today" quick-reset button on Daily Report
    const handleResetToToday = () => {
        setSelectedDate(todayStr);
        fetchDailyReport(todayStr);
    };

    // 3. When manager submits optional Start/End Date range on Inbound or Outbound tab
    const handleDateRangeFilter = (e) => {
        e.preventDefault();
        fetchTopMoversReport(activeSubTab, limit, startDate, endDate);
    };

    // 4. When manager clicks "Last 30 Days" to reset date range filters
    const handleResetRange = () => {
        setStartDate(defaultStartDate);
        setEndDate(todayStr);
        fetchTopMoversReport(activeSubTab, limit, defaultStartDate, todayStr);
    };

    // --- CLIENT-SIDE COLUMN SORTING ---

    // Toggles ascending/descending order when clicking a table column header
    const handleSort = (key) => {
        setSortConfig((prev) => {
            if (prev.key === key) {
                return { key, direction: prev.direction === 'asc' ? 'desc' : 'asc' };
            }
            return { key, direction: 'asc' };
        });
    };

    // Renders ▲, ▼, or ⇅ next to column headers
    const renderSortArrow = (key) => {
        if (sortConfig.key !== key) return <span className="text-muted ms-1">⇅</span>;
        return <span className="ms-1">{sortConfig.direction === 'asc' ? '▲' : '▼'}</span>;
    };

    // Generic sorting helper for both text (SKU, Name, Category) and numbers (Qty, Txns)
    const sortRows = (rows) => {
        if (!sortConfig.key) return rows;

        return [...rows].sort((a, b) => {
            const valA = a[sortConfig.key];
            const valB = b[sortConfig.key];

            if (typeof valA === 'number' && typeof valB === 'number') {
                return sortConfig.direction === 'asc' ? valA - valB : valB - valA;
            }

            const strA = String(valA ?? '').toLowerCase();
            const strB = String(valB ?? '').toLowerCase();
            if (strA < strB) return sortConfig.direction === 'asc' ? -1 : 1;
            if (strA > strB) return sortConfig.direction === 'asc' ? 1 : -1;
            return 0;
        });
    };

    // Memoized sorted arrays ready for the JSX tables in Part 3
    const sortedDailyData = useMemo(() => sortRows(dailyData), [dailyData, sortConfig]);
    const sortedTopData = useMemo(() => sortRows(topData), [topData, sortConfig]);

        return (
        <div className="animate-fade-in">
            {/* 1. Sub-Tab Navigation Pills */}
            <ul className="nav nav-pills mb-4 gap-2">
                <li className="nav-item">
                    <button
                        className={`nav-link ${activeSubTab === 'DAILY' ? 'active' : 'bg-light text-dark'}`}
                        onClick={() => setActiveSubTab('DAILY')}
                    >
                        Daily Report
                    </button>
                </li>
                <li className="nav-item">
                    <button
                        className={`nav-link ${activeSubTab === 'INBOUND' ? 'active' : 'bg-light text-dark'}`}
                        onClick={() => setActiveSubTab('INBOUND')}
                    >
                        Inbound Report
                    </button>
                </li>
                <li className="nav-item">
                    <button
                        className={`nav-link ${activeSubTab === 'OUTBOUND' ? 'active' : 'bg-light text-dark'}`}
                        onClick={() => setActiveSubTab('OUTBOUND')}
                    >
                        Outbound Report
                    </button>
                </li>
            </ul>

            {/* 2. Filter Bar (Changes depending on Daily vs Top Movers) */}
            {activeSubTab === 'DAILY' ? (
                <div className="card p-3 mb-4 border bg-light">
                    <div className="d-flex flex-wrap align-items-center justify-content-between gap-3">
                        <div className="d-flex align-items-center gap-2">
                            <label className="form-label fw-bold mb-0">Select Date:</label>
                            <input
                                type="date"
                                className="form-control"
                                style={{ width: 'auto' }}
                                value={selectedDate}
                                onChange={(e) => handleDailyDateChange(e.target.value || todayStr)}
                            />
                            {selectedDate !== todayStr && (
                                <button
                                    type="button"
                                    className="btn btn-outline-secondary btn-sm"
                                    onClick={handleResetToToday}
                                >
                                    Today
                                </button>
                            )}
                        </div>
                        <span className="text-muted small">
                            Active SKUs on {selectedDate}: <strong>{dailyData.length}</strong>
                        </span>
                    </div>
                </div>
            ) : (
                <form onSubmit={handleDateRangeFilter} className="card p-3 mb-4 border bg-light">
                    <div className="row g-3 align-items-end">
                        <div className="col-md-2">
                            <label className="form-label small fw-bold">Show Top</label>
                            <select
                                className="form-select"
                                value={limit}
                                onChange={(e) => setLimit(Number(e.target.value))}
                            >
                                <option value={5}>Top 5</option>
                                <option value={10}>Top 10</option>
                                <option value={50}>Top 50</option>
                            </select>
                        </div>
                        <div className="col-md-3">
                            <label className="form-label small fw-bold">Start Date</label>
                            <input
                                type="date"
                                className="form-control"
                                value={startDate}
                                max={endDate || todayStr}
                                required
                                onChange={(e) => setStartDate(e.target.value || defaultStartDate)}
                            />
                        </div>
                        <div className="col-md-3">
                            <label className="form-label small fw-bold">End Date</label>
                            <input
                                type="date"
                                className="form-control"
                                value={endDate}
                                min={startDate}
                                max={todayStr}
                                required
                                onChange={(e) => setEndDate(e.target.value || todayStr)}
                            />
                        </div>
                        <div className="col-md-4 d-flex gap-2">
                            <button type="submit" className="btn btn-primary">
                                Apply Date Range
                            </button>
                            {(startDate !== defaultStartDate || endDate !==todayStr) && (
                                <button
                                    type="button"
                                    className="btn btn-outline-secondary"
                                    onClick={handleResetRange}
                                >
                                    Last 30 Days
                                </button>
                            )}
                        </div>
                    </div>
                </form>
            )}

            {/* 3. Error & Loading States */}
            {error && (
                <div className="alert alert-danger" role="alert">
                    {error}
                </div>
            )}

            {loading ? (
                <div className="text-center p-5">
                    <div className="spinner-border text-primary"></div>
                    <p className="mt-2">Loading analytics data...</p>
                </div>
                        ) : activeSubTab === 'DAILY' ? (
                <>
                    {/* 4A-1. DAILY CHART */}
                    {sortedDailyData.length > 0 && (
                        <div className="card p-4 mb-4 border bg-white">
                            <div className="d-flex justify-content-between align-items-center mb-3">
                                <h6 className="fw-bold mb-0">
                                    Daily Inbound vs. Outbound Quantity (Top {Math.min(sortedDailyData.length, 15)} Active SKUs)
                                </h6>
                                <span className="text-muted small">Hover bars for exact counts</span>
                            </div>
                            <div style={{ width: '100%', height: 320 }}>
                                <ResponsiveContainer>
                                    <BarChart data={sortedDailyData.slice(0, 15)}>
                                        <CartesianGrid strokeDasharray="3 3" />
                                        <XAxis dataKey="sku" tick={{ fontSize: 12 }} />
                                        <YAxis tick={{ fontSize: 12 }} />
                                        <Tooltip />
                                        <Legend />
                                        <Bar dataKey="inboundQuantity" name="Inbound Qty" fill="#198754" radius={[4, 4, 0, 0]} />
                                        <Bar dataKey="outboundQuantity" name="Outbound Qty" fill="#0d6efd" radius={[4, 4, 0, 0]} />
                                    </BarChart>
                                </ResponsiveContainer>
                            </div>
                        </div>
                    )}

                    {/* 4A-2. DAILY TABLE */}
                    <div className="table-responsive border rounded bg-white">
                        <table className="table table-hover mb-0">
                            <thead className="table-dark">
                                <tr>
                                    <th style={{ cursor: 'pointer' }} onClick={() => handleSort('sku')}>
                                        SKU {renderSortArrow('sku')}
                                    </th>
                                    <th style={{ cursor: 'pointer' }} onClick={() => handleSort('name')}>
                                        Name {renderSortArrow('name')}
                                    </th>
                                    <th style={{ cursor: 'pointer' }} onClick={() => handleSort('category')}>
                                        Category {renderSortArrow('category')}
                                    </th>
                                    <th className="text-end" style={{ cursor: 'pointer' }} onClick={() => handleSort('inboundTransactions')}>
                                        Inbound Txns {renderSortArrow('inboundTransactions')}
                                    </th>
                                    <th className="text-end" style={{ cursor: 'pointer' }} onClick={() => handleSort('inboundQuantity')}>
                                        Inbound Qty {renderSortArrow('inboundQuantity')}
                                    </th>
                                    <th className="text-end" style={{ cursor: 'pointer' }} onClick={() => handleSort('outboundTransactions')}>
                                        Outbound Txns {renderSortArrow('outboundTransactions')}
                                    </th>
                                    <th className="text-end" style={{ cursor: 'pointer' }} onClick={() => handleSort('outboundQuantity')}>
                                        Outbound Qty {renderSortArrow('outboundQuantity')}
                                    </th>
                                </tr>
                            </thead>
                            <tbody>
                                {sortedDailyData.length > 0 ? (
                                    sortedDailyData.map((row) => (
                                        <tr key={row.inventoryId}>
                                            <td className="fw-semibold">{row.sku}</td>
                                            <td>{row.name}</td>
                                            <td>{row.category}</td>
                                            <td className="text-end">{row.inboundTransactions}</td>
                                            <td className="text-end text-success fw-semibold">+{row.inboundQuantity}</td>
                                            <td className="text-end">{row.outboundTransactions}</td>
                                            <td className="text-end text-primary fw-semibold">-{row.outboundQuantity}</td>
                                        </tr>
                                    ))
                                ) : (
                                    <tr>
                                        <td colSpan="7" className="text-center py-4 text-muted">
                                            No inventory transactions recorded on {selectedDate}.
                                        </td>
                                    </tr>
                                )}
                            </tbody>
                        </table>
                    </div>
                </>
            ) : (
                <>
                {/* 4B-1. HORIZONTAL BAR CHART */}
                 {sortedTopData.length > 0 && (
                        <div className="card p-4 mb-4 border bg-white">
                            <div className="d-flex justify-content-between align-items-center mb-3">
                                <h6 className="fw-bold mb-0">
                                    Top {limit} {activeSubTab === 'INBOUND' ? 'Inbound' : 'Outbound'} Items by Transactions
                                </h6>
                                <span className="text-muted small">Hover bars for transaction & quantity details</span>
                            </div>

                            <div style={{ width: '100%', height: Math.max(280, sortedTopData.length * 34) }}>
                                <ResponsiveContainer>
                                    <BarChart
                                        layout="vertical"
                                        data={sortedTopData}
                                        margin={{ top: 5, right: 30, left: 20, bottom: 5 }}
                                    >
                                        <CartesianGrid strokeDasharray="3 3" />
                                        <XAxis type="number" tick={{ fontSize: 12 }} allowDecimals={false} />
                                        <YAxis
                                            type="category"
                                            dataKey="sku"
                                            width={120}
                                            tick={{ fontSize: 12 }}
                                        />
                                        <Tooltip
                                            formatter={(value, name, props) => {
                                                if (name === 'Total Transactions') {
                                                    return [`${value} txns (Qty: ${props.payload.totalQuantity})`, name];
                                                }
                                                return [value, name];
                                            }}
                                        />
                                        <Legend />
                                        <Bar
                                            dataKey="transactionCount"
                                            name="Total Transactions"
                                            fill={activeSubTab === 'INBOUND' ? '#198754' : '#0d6efd'}
                                            radius={[0, 4, 4, 0]}
                                        />
                                    </BarChart>
                                </ResponsiveContainer>
                            </div>
                        </div>
                    )}
                {/* 4B-2. SUB-TAB 2 & 3 TABLE: TOP INBOUND / OUTBOUND MOVERS */}
                <div className="table-responsive border rounded bg-white">
                    <table className="table table-hover mb-0">
                        <thead className="table-dark">
                            <tr>
                                <th>Rank</th>
                                <th style={{ cursor: 'pointer' }} onClick={() => handleSort('sku')}>
                                    SKU {renderSortArrow('sku')}
                                </th>
                                <th style={{ cursor: 'pointer' }} onClick={() => handleSort('name')}>
                                    Name {renderSortArrow('name')}
                                </th>
                                <th style={{ cursor: 'pointer' }} onClick={() => handleSort('category')}>
                                    Category {renderSortArrow('category')}
                                </th>
                                <th className="text-end" style={{ cursor: 'pointer' }} onClick={() => handleSort('transactionCount')}>
                                    Total Transactions {renderSortArrow('transactionCount')}
                                </th>
                                <th className="text-end" style={{ cursor: 'pointer' }} onClick={() => handleSort('totalQuantity')}>
                                    Total Quantity {renderSortArrow('totalQuantity')}
                                </th>
                            </tr>
                        </thead>
                        <tbody>
                            {sortedTopData.length > 0 ? (
                                sortedTopData.map((row, index) => (
                                    <tr key={row.inventoryId}>
                                        <td><span className="badge bg-secondary">#{index + 1}</span></td>
                                        <td className="fw-semibold">{row.sku}</td>
                                        <td>{row.name}</td>
                                        <td>{row.category}</td>
                                        <td className="text-end fw-bold">{row.transactionCount}</td>
                                        <td className="text-end">{row.totalQuantity}</td>
                                    </tr>
                                ))
                            ) : (
                                <tr>
                                    <td colSpan="6" className="text-center py-4 text-muted">
                                        No {activeSubTab.toLowerCase()} transactions found for the selected criteria.
                                    </td>
                                </tr>
                            )}
                        </tbody>
                    </table>
                </div>
                </>
            )}
        </div>
    );
};

export default InventoryAnalysis;
