import { test, expect, request, type APIRequestContext, type Page } from '@playwright/test';
import { randomUUID } from 'node:crypto';

const password = 'Synthetic-Password-2026!';
let eventName: string;
let sessionId: string;
async function auth(client: APIRequestContext, path: string, body: object) {
  const csrf = await (await client.get('/api/v1/auth/csrf')).json();
  const response = await client.post('/api/v1/auth/' + path, { data: body, headers: { [csrf.headerName]: csrf.token } });
  expect(response.ok(), 'Authentication API succeeded').toBeTruthy(); return response.json();
}
test.beforeAll(async () => {
  if (!process.env.TICKETFLOW_DEMO_URL || !process.env.TICKETFLOW_BACKEND_URL || !process.env.TICKETFLOW_DEMO_ADMIN_PASSWORD) throw new Error('Run infra/verify-compose.ps1 -Demo against a fresh synthetic project.');
  const client = await request.newContext({ baseURL: process.env.TICKETFLOW_BACKEND_URL });
  try {
    const grant = await auth(client, 'login', { email: process.env.TICKETFLOW_DEMO_ADMIN_EMAIL, password: process.env.TICKETFLOW_DEMO_ADMIN_PASSWORD });
    const create = async (path: string, data?: object) => {
      const response = await client.post('/api/v1/admin' + path, { data, headers: { Authorization: 'Bearer ' + grant.accessToken } });
      expect(response.ok(), 'Administrator setup API succeeded: ' + path).toBeTruthy(); return response.json();
    };
    const venue = await create('/venues', { name: 'Synthetic Theatre', address: 'Demo only', timezone: 'Asia/Shanghai' });
    const section = await create(`/venues/${venue.id}/sections`, { name: 'Stalls', displayOrder: 0 });
    await create(`/sections/${section.id}/seats`, { seats: Array.from({ length: 12 }, (_, i) => ({ rowLabel: 'A', seatNumber: String(i + 1), positionInRow: i + 1, blockKey: 'main', xCoordinate: (i % 6) * 50, yCoordinate: Math.floor(i / 6) * 50, enabled: true })) });
    eventName = 'Synthetic Live ' + randomUUID().slice(0, 8);
    const event = await create('/events', { name: eventName, description: 'An isolated synthetic browser demonstration.', category: 'MUSIC' });
    const now = Date.now();
    const session = await create(`/events/${event.id}/sessions`, { venueId: venue.id, startTime: new Date(now + 86_400_000).toISOString(), salesStartTime: new Date(now - 60_000).toISOString(), salesEndTime: new Date(now + 3_600_000).toISOString(), timezone: 'Asia/Shanghai' });
    sessionId = session.id;
    await create(`/sessions/${sessionId}/price-tiers`, { name: 'Standard', amountMinor: 12800, currency: 'CNY', sectionIds: [section.id] });
    await create(`/sessions/${sessionId}/publish`);
  } finally { await client.dispose(); }
});
async function register(page: Page, name: string) {
  await page.goto('/#account');
  await page.getByRole('button', { name: 'New here? Create an account' }).click();
  await page.getByLabel('Display name', { exact: true }).fill(name);
  await page.getByLabel('Email', { exact: true }).fill(randomUUID() + '@synthetic.invalid');
  await page.getByLabel('Password', { exact: true }).fill(password);
  await page.getByRole('button', { name: 'Create account', exact: true }).click();
  await expect(page.getByRole('link', { name, exact: true })).toBeVisible();
}
async function choose(page: Page, seats: string[]) {
  await page.getByRole('button', { name: new RegExp(eventName) }).click();
  await page.locator('.session-list button').first().click();
  for (const seat of seats) await page.getByRole('button', { name: `Stalls ${seat} AVAILABLE`, exact: true }).click();
}
test('real registration, reload refresh, grouped checkout, failure/retry, ticket and logout', async ({ page }) => {
  await register(page, 'Synthetic Alice');
  await page.reload(); await expect(page.getByRole('link', { name: 'Synthetic Alice', exact: true })).toBeVisible();
  await choose(page, ['A1', 'A2']);
  await page.screenshot({ path: '../target/demo-seat-map.png', fullPage: true });
  await page.getByRole('button', { name: 'Hold selected seats', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('All selected seats');
  await page.getByRole('button', { name: 'Create order', exact: true }).dblclick();
  await expect(page.getByRole('region', { name: 'Current booking' })).toContainText('CNY 256.00');
  await page.getByRole('button', { name: 'Simulate failure', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('payment failed');
  await page.getByRole('button', { name: 'Simulate success', exact: true }).dblclick();
  await expect(page.getByRole('region', { name: 'Current booking' })).toContainText('PAID');
  await page.getByRole('button', { name: 'View my tickets' }).click();
  await expect(page.getByRole('button', { name: 'Show ticket', exact: true })).toHaveCount(2);
  await page.getByRole('button', { name: 'Show ticket', exact: true }).first().click();
  await expect(page.getByAltText('Ticket credential QR')).toBeVisible();
  await expect(page.locator('.ticket-detail code')).toHaveText(/^[A-Za-z0-9_-]{43}$/);
  expect(await page.evaluate(() => Object.keys(localStorage).length + Object.keys(sessionStorage).length)).toBe(0);
  await page.getByRole('link', { name: 'Synthetic Alice', exact: true }).click();
  await page.getByRole('button', { name: 'Sign out', exact: true }).click();
  await expect(page.getByRole('region', { name: 'Ticket credential' })).toHaveCount(0);
  await page.getByLabel('Email', { exact: true }).fill('missing@synthetic.invalid');
  await page.getByLabel('Password', { exact: true }).fill(password);
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('Request');
});
test('two isolated windows contend on a stale group without partial success', async ({ browser }) => {
  const left = await browser.newContext(), right = await browser.newContext();
  try {
    const a = await left.newPage(), b = await right.newPage();
    await register(a, 'Synthetic Bob'); await register(b, 'Synthetic Carol');
    await choose(a, ['A3', 'A4']); await choose(b, ['A4', 'A5']);
    const responses = await Promise.all([a.waitForResponse(r => r.url().endsWith('/holds') && r.request().method() === 'POST'), b.waitForResponse(r => r.url().endsWith('/holds') && r.request().method() === 'POST'), a.getByRole('button', { name: 'Hold selected seats', exact: true }).click(), b.getByRole('button', { name: 'Hold selected seats', exact: true }).click()]);
    expect(responses.slice(0, 2).map(r => r!.status()).sort()).toEqual([201, 409]);
    const winner = responses[0]!.status() === 201 ? a : b, loser = winner === a ? b : a;
    await expect(winner.getByRole('status')).toContainText('All selected seats');
    await expect(loser.getByRole('alert')).toBeVisible();
    await expect(loser.getByRole('button', { name: 'Stalls A4 HELD', exact: true })).toBeDisabled();
    await expect(loser.getByRole('region', { name: 'Current booking' })).toHaveCount(0);
    await winner.getByRole('button', { name: 'Cancel booking' }).click();
  } finally { await left.close(); await right.close(); }
});
test('lost hold response retries the exact committed request and mobile remains usable', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await register(page, 'Synthetic Dana'); await choose(page, ['A7']);
  let key: string | undefined, committedId: string;
  await page.route('**/api/v1/holds', async route => {
    if (route.request().method() !== 'POST') return route.continue();
    key = route.request().headers()['idempotency-key'];
    const response = await route.fetch(); expect(response.status()).toBe(201);
    committedId = (await response.json()).id;
    await route.abort('failed');
    await page.unroute('**/api/v1/holds');
  });
  await page.getByRole('button', { name: 'Hold selected seats', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('response was not received');
  const replay = page.waitForResponse(r => r.url().endsWith('/holds') && r.request().method() === 'POST');
  await page.getByRole('button', { name: 'Retry hold request' }).click();
  const response = await replay;
  expect(response.request().headers()['idempotency-key']).toBe(key);
  expect((await response.json()).id).toBe(committedId!);
  await expect(page.getByRole('status')).toContainText('All selected seats');
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
  await page.getByRole('button', { name: 'Cancel booking' }).click();
});
test('encoded authentication paths retain CSRF and the same request budget', async () => {
  const client = await request.newContext({ baseURL: process.env.TICKETFLOW_BACKEND_URL });
  try {
    const denied = await client.post('/api/v1/%61uth/login', { data: {} });
    expect(denied.status()).toBe(403);
    const csrf = await (await client.get('/api/v1/auth/csrf')).json();
    const options = { data: { email: 'missing@synthetic.invalid', password }, headers: { [csrf.headerName]: csrf.token } };
    let limited = false;
    for (let i = 0; i < 60; i++) {
      const response = await client.post('/api/v1/auth/login', options);
      if (response.status() === 429) { limited = true; expect(response.headers()['retry-after']).toBeTruthy(); break; }
      expect(response.status()).toBe(401);
    }
    expect(limited).toBeTruthy();
    expect((await client.post('/api/v1/auth/%6cogin', options)).status()).toBe(429);
  } finally { await client.dispose(); }
});
