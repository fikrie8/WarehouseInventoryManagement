import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://backend:8080';
const ADMIN_LOGIN = __ENV.ADMIN_EMAIL || 'admin';
const ADMIN_PASSWORD = __ENV.ADMIN_PASSWORD || '@dmin';

// Pool sizes representing the 80% Floor / 10% Manager / 10% HR split
const STAFF_POOL_SIZE = 35;
const MANAGER_POOL_SIZE = 5;
const HR_POOL_SIZE = 5;

let adminRegistrationsCounter = 0;

export const options = {
  setupTimeout: '5m',
  stages: [
    { duration: '15s', target: 15 }, // Ramp up
    { duration: '60s', target: 35 }, // Sustained load: ~1,200 - 1,600 req/min (>20 req/s)
    { duration: '15s', target: 0 },  // Ramp down
  ],
  thresholds: {
    http_req_duration: ['p(95)<250'],
    'http_req_duration{phase:setup}': ['p(95)<500'],
    'http_req_duration{phase:load}': ['p(95)<250'],
    'http_req_duration{phase:teardown}': ['p(95)<250'],
    'http_req_failed{phase:load}': ['rate<0.01'],
    'http_req_duration{role:warehouse}': ['p(95)<250'],
    'http_req_duration{role:management}': ['p(95)<300'],
    'http_req_duration{role:hr}': ['p(95)<250'],
  },
};

function loginUser(usernameOrEmail, password) {
  const res = http.post(
    `${BASE_URL}/login`,
    JSON.stringify({ username: usernameOrEmail, email: usernameOrEmail, password }),
    {
      headers: {
        'Content-Type': 'application/json',
        'X-Forwarded-For': `10.50.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}`,
      },
      tags: { phase: 'setup' },
    }
  );
  const body = res.json();
  if (res.status !== 200 || !body || !body.token) {
    console.error(`Login failed (${res.status}): ${res.body}`);
    return null;
  }
  return body.token;
}

function ensureUserAndGetToken(adminToken, username, email, role, department) {
  const password = 'LoadTestPassword123!';
  let token = loginUser(username, password);
  if (token) return token;

  // Respect RateLimitFilter's 10 req/min 'auth' limit on admin's /register calls
  if (adminRegistrationsCounter >= 9) {
    console.log('Waiting 61s for admin auth rate-limit window to reset before registering next batch...');
    sleep(61);
    adminRegistrationsCounter = 0;
  }

  // Register user via Admin token if not yet created
  const regRes = http.post(
    `${BASE_URL}/register`,
    JSON.stringify({ username, email, password, role, department }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${adminToken}`,
        'X-Forwarded-For': `10.51.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}`,
      },
      tags: { phase: 'setup' },
    }
  );
  adminRegistrationsCounter++;

  if (regRes.status !== 200) {
    console.error(`Register ${username} failed (${regRes.status}): ${regRes.body}`);
  }

  return loginUser(username, password);
}

export function setup() {
  const adminToken = loginUser(ADMIN_LOGIN, ADMIN_PASSWORD);
  
  if (!adminToken) {
    throw new Error('Admin login failed in setup(). Check ADMIN_LOGIN and ADMIN_PASSWORD.');
  }

  const tokens = { warehouse: [], management: [], hr: [] };

  for (let i = 1; i <= STAFF_POOL_SIZE; i++) {
    const t = ensureUserAndGetToken(adminToken, `LoadStaff${i}`, `loadstaff${i}@warehub.test`, 'USER', 'LOGISTICS');
    if (t) tokens.warehouse.push(t);
  }
  for (let i = 1; i <= MANAGER_POOL_SIZE; i++) {
    const t = ensureUserAndGetToken(adminToken, `LoadMgr${i}`, `loadmgr${i}@warehub.test`, 'MANAGER', 'MANAGEMENT');
    if (t) tokens.management.push(t);
  }
  for (let i = 1; i <= HR_POOL_SIZE; i++) {
    const t = ensureUserAndGetToken(adminToken, `LoadHr${i}`, `loadhr${i}@warehub.test`, 'HUMAN_RESOURCE', 'HUMAN_RESOURCE');
    if (t) tokens.hr.push(t);
  }

  // Ensure 35 distinct SKUs exist so concurrent floor workers don't collide on a single DB row
  for (let i = 1; i <= STAFF_POOL_SIZE; i++) {
    http.post(
      `${BASE_URL}/inventory/register-inventory/single-upload`,
      JSON.stringify({
        sku: `SKU-LOAD-${i}`,
        name: `Load Test Pallet Box ${i}`,
        category: 'Logistics',
        location: 'Zone-A',
        quantity: 50000,
        supplier: 'WareHub Supply',
      }),
      {
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${adminToken}`,
          'X-Forwarded-For': `10.52.0.${i}`,
        },
        tags: { phase: 'setup' },
      }
    );
  }

  return { adminToken, tokens};
}

export default function (data) {
  const tokens = data.tokens;
  const roll = Math.random(); // 0.00 to 1.00

  // 1. 80% Traffic: Warehouse Floor Workers (Inventory Reads + Inbound Receipts)
  if (roll < 0.80 && tokens.warehouse.length > 0) {
    const token = tokens.warehouse[__VU % tokens.warehouse.length];
    const params = {
      headers: {
        Authorization: `Bearer ${token}`,
        'Content-Type': 'application/json',
        'X-Forwarded-For': `10.10.1.${__VU}`,
      },
      tags: { role: 'warehouse', phase: 'load' },
    };

    const invRes = http.get(`${BASE_URL}/inventory/get-all-inventory`, params);
    check(invRes, { 'warehouse, testing if get inventory list returned 200': (r) => r.status === 200 });

    // 25% of floor actions record a new inbound receipt on that worker's assigned SKU
    if (Math.random() < 0.25) {
      const inRes = http.post(
        `${BASE_URL}/inbound/register-inbound/single-upload`,
        JSON.stringify({
          reference: `LOAD-IN-${Date.now()}-${__VU}-${__ITER}`,
          dateReceived: '2026-12-23',
          productSku: `SKU-LOAD-${__VU}`,
          quantity: 1,
          location: 'Zone-A',
          remarks: 'k6 load test scan',
        }),
        params
      );
      check(inRes, { 'warehouse, testing if registering inbound returned 200': (r) => r.status === 200 });
    }

  // 2. 10% Traffic: Management (Daily Analysis Reports)
  } else if (roll < 0.90 && tokens.management.length > 0) {
    const token = tokens.management[__VU % tokens.management.length];
    const params = {
      headers: {
        Authorization: `Bearer ${token}`,
        'Content-Type': 'application/json',
        'X-Forwarded-For': `10.10.2.${__VU}`,
      },
      tags: { role: 'management', phase: 'load' },
    };

    const repRes = http.get(`${BASE_URL}/inventory/analysis/daily-report`, params);
    check(repRes, { 'management, testing if get daily report returned 200': (r) => r.status === 200 });

  // 3. 10% Traffic: Human Resources (User Directory & Role Management)
  } else if (tokens.hr.length > 0) {
    const token = tokens.hr[__VU % tokens.hr.length];
    const params = {
      headers: {
        Authorization: `Bearer ${token}`,
        'Content-Type': 'application/json',
        'X-Forwarded-For': `10.10.3.${__VU}`,
      },
      tags: { role: 'hr', phase: 'load' },
    };

    const hrRes = http.get(`${BASE_URL}/manager/get-user-info/all`, params);
    check(hrRes, { 'hr, testing if get user list returned 200': (r) => r.status === 200 });
  }

  sleep(1.5);
}

export function teardown(data) {
  const adminToken = data && data.adminToken;
  if (!adminToken) return;

  const makeParams = (ipSuffix) => ({
    headers: {
      Authorization: `Bearer ${adminToken}`,
      'Content-Type': 'application/json',
      'X-Forwarded-For': `10.53.${Math.floor(ipSuffix / 250)}.${(ipSuffix % 250) + 1}`,
    },
    tags: { phase: 'teardown' },
  });

  // 1. Delete LOAD-IN-* inbound records first (before deleting parent SKUs)
  const inListRes = http.get(`${BASE_URL}/inbound/get-all`, makeParams(1));
  if (inListRes.status === 200) {
    const body = inListRes.json();
    const inbounds = body.inboundList || body.listOfInbound || body.data || [];
    if (Array.isArray(inbounds)) {
      inbounds
          .filter((item) => item.reference && item.reference.startsWith('LOAD-IN-'))
          .forEach((item, idx) => {
            http.del(`${BASE_URL}/inbound/delete/${item.id}`, null, makeParams(idx + 2));
          });
    }
  }

  // 2. Delete SKU-LOAD-* inventory items
  const invListRes = http.get(`${BASE_URL}/inventory/get-all-inventory`, makeParams(200));
  if (invListRes.status === 200) {
    const body = invListRes.json();
    const items = body.inventoryList || body.listOfInventory || body.data || [];
    if (Array.isArray(items)) {
      items
          .filter((item) => item.sku && item.sku.startsWith('SKU-LOAD-'))
          .forEach((item, idx) => {
            http.del(`${BASE_URL}/inventory/delete-inventory/${item.id}`, null, makeParams(idx + 201));
          });
    }
  }

  // 3. Delete Load* test user accounts
  const userListRes = http.get(`${BASE_URL}/admin/get-user-info/all`, makeParams(240));
  if (userListRes.status === 200) {
    const body = userListRes.json();
    const users = body.listOfUsers || body.userList || body.data || [];
    if (Array.isArray(users)) {
      users
          .filter((u) => u.username && u.username.startsWith('Load'))
          .forEach((u, idx) => {
            http.del(`${BASE_URL}/admin/delete-user/${u.id}`, null, makeParams(idx + 241));
          });
    }
  }
}