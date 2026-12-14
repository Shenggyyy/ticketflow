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
  await page.getByRole('button', { name: 'English', exact: true }).click();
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
  for (const seat of seats) await page.getByRole('button', { name: `Stalls ${seat} Available`, exact: true }).click();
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
  await page.screenshot({ path: '../target/redesign-payment-en.png', fullPage: true });
  await page.getByRole('button', { name: 'Simulate failure', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('payment failed');
  await page.getByRole('button', { name: 'Simulate success', exact: true }).dblclick();
  await expect(page.getByRole('region', { name: 'Current booking' })).toContainText('Paid');
  await page.getByRole('button', { name: 'View my tickets' }).click();
  await expect(page.getByRole('button', { name: 'Show ticket', exact: true })).toHaveCount(2);
  await page.screenshot({ path: '../target/redesign-tickets-en.png', fullPage: true });
  await page.getByRole('button', { name: 'Show ticket', exact: true }).first().click();
  await expect(page.getByAltText('Ticket credential QR')).toBeVisible();
  await expect(page.locator('.ticket-detail code')).toHaveText(/^[A-Za-z0-9_-]{43}$/);
  await page.keyboard.press('Escape');
  await expect(page.getByRole('region', { name: 'Ticket credential' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Show ticket', exact: true }).first()).toBeFocused();
  await page.getByRole('button', { name: 'Show ticket', exact: true }).first().click();
  expect(await page.evaluate(() => ({ local: Object.keys(localStorage), session: Object.keys(sessionStorage) }))).toEqual({ local: ['ticketflow.language'], session: [] });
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
    await expect(loser.getByRole('button', { name: 'Stalls A4 Held', exact: true })).toBeDisabled();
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
  await page.getByRole('button', { name: '中文', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('未收到响应');
  await expect(page.getByRole('button', { name: '重试持座请求', exact: true })).toBeEnabled();
  await page.getByRole('button', { name: 'English', exact: true }).click();
  const replay = page.waitForResponse(r => r.url().endsWith('/holds') && r.request().method() === 'POST');
  await page.getByRole('button', { name: 'Retry hold request' }).click();
  const response = await replay;
  expect(response.request().headers()['idempotency-key']).toBe(key);
  expect((await response.json()).id).toBe(committedId!);
  await expect(page.getByRole('status')).toContainText('All selected seats');
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
  await page.getByRole('button', { name: 'Cancel booking' }).click();
  await expect(page.getByRole('status')).toContainText('cancelled');
  await page.getByRole('button', { name: 'Stalls A7 Available', exact: true }).click();
  await expect(page.getByRole('button', { name: 'Hold selected seats', exact: true })).toBeEnabled();
  await page.getByRole('button', { name: 'Hold selected seats', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('All selected seats');
  await page.getByRole('button', { name: 'Cancel booking' }).click();
});
test('switching languages preserves forms, authentication, seats, hold, order, payment replay and ticket credentials', async ({ page }) => {
  await page.goto('/#account');
  await expect(page.locator('html')).toHaveAttribute('lang', 'zh-CN');
  await page.evaluate(() => { (window as Window & { documentMarker?: string }).documentMarker = 'same-document'; });
  const sameDocument = async () => expect(await page.evaluate(() => (window as Window & { documentMarker?: string }).documentMarker === 'same-document')).toBeTruthy();
  const switchTo = async (language: '中文' | 'English') => { await page.getByRole('button', { name: language, exact: true }).click(); await sameDocument(); };
  const email = randomUUID() + '@synthetic.invalid';
  await page.getByRole('button', { name: '还没有账户？注册', exact: true }).click();
  await page.getByLabel('显示名称', { exact: true }).fill('Original 双语用户');
  await page.getByLabel('邮箱', { exact: true }).fill(email);
  await page.getByLabel('密码', { exact: true }).fill(password);
  await switchTo('English');
  await expect(page.getByLabel('Display name', { exact: true })).toHaveValue('Original 双语用户');
  expect((await page.getByLabel('Password', { exact: true }).inputValue()) === password).toBeTruthy();
  await page.getByRole('button', { name: 'Create account', exact: true }).click();
  await expect(page.getByRole('link', { name: 'Original 双语用户', exact: true })).toBeVisible();
  await choose(page, ['A8', 'A9']);
  const englishTime = await page.locator('.session-list strong').first().textContent();
  await switchTo('中文');
  await expect(page.locator('.session-header .event-art > span')).toHaveText('音乐');
  expect(await page.locator('.session-list strong').first().textContent()).not.toBe(englishTime);
  await expect(page.locator('.session-heading')).toContainText('场馆当地时间');
  await expect(page.locator('.session-list')).not.toContainText(/Asia\/Shanghai|场馆\s*#\d+/);
  await expect(page.locator('.seat[aria-pressed=true]')).toHaveCount(2);
  await expect(page.locator('.summary-total')).toContainText('CNY 256.00');
  await expect(page.locator('.session-panel h2')).toHaveText(eventName);
  await page.screenshot({ path: '../target/demo-bilingual-zh.png', fullPage: true });
  const held = page.waitForResponse(r => r.url().endsWith('/holds') && r.request().method() === 'POST');
  await page.getByRole('button', { name: '持有所选座位', exact: true }).click();
  const holdResponse = await held, hold = await holdResponse.json();
  await expect(page.getByRole('status')).toContainText('所选座位已全部持有');
  const countdown = await page.getByLabel('持座倒计时', { exact: true }).textContent();
  await switchTo('English');
  await expect(page.locator('.session-header .event-art > span')).toHaveText('Music');
  await expect(page.getByRole('region', { name: 'Current booking' })).toContainText('Hold ' + hold.id);
  await expect(page.getByRole('status')).toContainText('All selected seats');
  const toSeconds = (value: string | null) => { const [minutes, seconds] = value!.split(':').map(Number); return minutes * 60 + seconds; };
  expect(toSeconds(await page.getByLabel('Hold countdown', { exact: true }).textContent())).toBeLessThanOrEqual(toSeconds(countdown));
  const created = page.waitForResponse(r => r.url().endsWith('/orders') && r.request().method() === 'POST');
  await page.getByRole('button', { name: 'Create order', exact: true }).click();
  const orderResponse = await created, order = await orderResponse.json();
  expect(order.holdId).toBe(hold.id); expect(order.expiresAt).toBe(hold.expiresAt);
  expect(orderResponse.request().headers()['authorization'] === holdResponse.request().headers()['authorization']).toBeTruthy();
  await switchTo('中文');
  await expect(page.getByRole('region', { name: '当前预订' })).toContainText('订单 ' + order.id);
  await expect(page.getByRole('region', { name: '当前预订' })).toContainText('待支付');
  await page.screenshot({ path: '../target/redesign-payment-zh.png', fullPage: true });
  await page.getByRole('button', { name: '模拟失败', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('模拟支付失败');
  await switchTo('English'); await expect(page.getByRole('status')).toContainText('Simulated payment failed');
  let key: string | undefined, committed: string | undefined;
  await page.route(`**/api/v1/payments/${order.id}/confirm`, async route => {
    key = route.request().headers()['idempotency-key'];
    const response = await route.fetch(); expect(response.ok()).toBeTruthy(); committed = (await response.json()).id;
    await route.abort('failed'); await page.unroute(`**/api/v1/payments/${order.id}/confirm`);
  });
  await page.getByRole('button', { name: 'Simulate success', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('outcome is unconfirmed');
  await switchTo('中文'); await expect(page.getByRole('alert')).toContainText('结果尚未确认');
  const paid = page.waitForResponse(r => r.url().endsWith(`/payments/${order.id}/confirm`));
  await page.getByRole('button', { name: '模拟成功', exact: true }).click();
  const replay = await paid; expect(replay.request().headers()['idempotency-key'] === key).toBeTruthy(); expect((await replay.json()).id).toBe(committed);
  await expect(page.getByRole('region', { name: '当前预订' })).toContainText('已支付');
  await switchTo('English'); await expect(page.getByRole('region', { name: 'Current booking' })).toContainText('Paid');
  await page.getByRole('button', { name: 'View my tickets', exact: true }).click();
  await expect(page.getByRole('button', { name: 'Show ticket', exact: true })).toHaveCount(2);
  await page.getByRole('button', { name: 'Show ticket', exact: true }).first().click();
  await expect(page.getByAltText('Ticket credential QR')).toBeVisible();
  const code = await page.locator('.ticket-detail code').textContent(), image = await page.getByAltText('Ticket credential QR').getAttribute('src');
  await switchTo('中文'); await expect(page.getByAltText('票凭证二维码')).toBeVisible();
  expect(await page.locator('.ticket-detail code').textContent() === code).toBeTruthy(); expect(await page.getByAltText('票凭证二维码').getAttribute('src') === image).toBeTruthy();
  expect(await page.evaluate(() => ({ entries: Object.entries(localStorage), session: Object.keys(sessionStorage) }))).toEqual({ entries: [['ticketflow.language', 'zh-CN']], session: [] });
  await page.getByRole('button', { name: '关闭票', exact: true }).click();
  await page.getByRole('link', { name: '我的订单', exact: true }).click();
  await expect(page.locator('.list-grid')).toContainText('已支付');
  await switchTo('English'); await expect(page.locator('.list-grid')).toContainText('Paid');
});
test('default/saved language, loading and empty states, safe API errors, form feedback and mobile layout', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  let release!: () => void; const pending = new Promise<void>(resolve => { release = resolve; });
  await page.route('**/api/v1/events', async route => { await pending; await route.fulfill({ json: [] }); });
  await page.goto('/'); await expect(page.locator('html')).toHaveAttribute('lang', 'zh-CN');
  await expect(page.locator('.empty')).toContainText('正在加载活动');
  await page.getByRole('button', { name: 'English', exact: true }).click();
  await expect(page.locator('.empty')).toContainText('Loading events'); release();
  await expect(page.locator('.empty')).toContainText('No published events');
  await page.screenshot({ path: '../target/demo-bilingual-en-mobile.png', fullPage: true });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
  await page.reload(); await expect(page.locator('html')).toHaveAttribute('lang', 'en');
  await page.getByRole('button', { name: '中文', exact: true }).click(); await expect(page.locator('.empty')).toContainText('暂无已发布活动');
  await page.unroute('**/api/v1/events');
  await page.route('**/api/v1/events', route => route.fulfill({ status: 500, json: { code: 'UNRECOGNIZED', message: 'private SQL and password must not appear', requestId: 'synthetic-request' } }));
  await page.reload(); await expect(page.getByRole('alert')).toContainText('请求未能完成'); await expect(page.getByRole('alert')).toContainText('synthetic-request');
  await page.getByRole('button', { name: 'English', exact: true }).click(); await expect(page.getByRole('alert')).toContainText('Request could not be completed');
  expect((await page.locator('body').textContent())!.includes('private SQL')).toBeFalsy();
  await page.unroute('**/api/v1/events');
  await page.route('**/api/v1/events', route => route.fulfill({ status: 429, headers: { 'Retry-After': '60' }, json: { code: 'RATE_LIMITED', message: 'ignored backend text', requestId: 'rate-test' } }));
  await page.reload(); await expect(page.getByRole('alert')).toContainText('Retry after 60 seconds');
  await page.getByRole('button', { name: '中文', exact: true }).click(); await expect(page.getByRole('alert')).toContainText('60 秒');
  await page.getByRole('link', { name: '登录', exact: true }).click();
  await page.getByRole('button', { name: '登录', exact: true }).click(); await expect(page.getByRole('alert')).toContainText('请填写此字段');
  await page.getByRole('button', { name: 'English', exact: true }).click(); await expect(page.getByRole('alert')).toContainText('Fill in this field');
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
});
test('blocked preference storage still permits switching without a reload', async ({ page }) => {
  await page.addInitScript(() => { Object.defineProperty(window, 'localStorage', { get() { throw new DOMException('Storage blocked', 'SecurityError'); } }); });
  await page.goto('/'); await expect(page.locator('html')).toHaveAttribute('lang', 'zh-CN');
  await page.getByRole('button', { name: 'English', exact: true }).click(); await expect(page.locator('html')).toHaveAttribute('lang', 'en');
  await expect(page.getByRole('link', { name: 'My orders', exact: true })).toBeVisible();
});
test('mobile completes an actual bilingual purchase with a visible primary action and private ticket detail', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await register(page, 'Synthetic Eve'); await choose(page, ['A10', 'A11']);
  const withinViewport = async (label: string) => {
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
    const bounds = await page.getByRole('button', { name: label, exact: true }).boundingBox();
    expect(bounds!.y).toBeGreaterThanOrEqual(0); expect(bounds!.y + bounds!.height).toBeLessThanOrEqual(844);
  };
  await withinViewport('Hold selected seats');
  await page.getByRole('button', { name: 'Hold selected seats', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('All selected seats');
  await page.getByRole('button', { name: 'Create order', exact: true }).click();
  await page.getByRole('button', { name: '中文', exact: true }).click();
  await expect(page.getByRole('region', { name: '当前预订' })).toContainText('CNY 256.00');
  await withinViewport('模拟成功');
  await page.locator('.booking-summary').evaluate(node => node.scrollIntoView({ block: 'start' }));
  await page.screenshot({ path: '../target/redesign-payment-zh-mobile.png' });
  await page.getByRole('button', { name: 'English', exact: true }).click();
  await withinViewport('Simulate success');
  await page.locator('.booking-summary').evaluate(node => node.scrollIntoView({ block: 'start' }));
  await page.screenshot({ path: '../target/redesign-payment-en-mobile.png' });
  await page.getByRole('button', { name: 'Simulate success', exact: true }).click();
  await expect(page.getByRole('region', { name: 'Current booking' })).toContainText('Paid');
  await page.getByRole('button', { name: 'View my tickets', exact: true }).click();
  await expect(page.getByRole('button', { name: 'Show ticket', exact: true })).toHaveCount(2);
  await page.getByRole('button', { name: '中文', exact: true }).click();
  await page.screenshot({ path: '../target/redesign-tickets-zh-mobile.png', fullPage: true });
  await page.getByRole('button', { name: '显示票', exact: true }).first().click();
  await expect(page.getByAltText('票凭证二维码')).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
  await page.keyboard.press('Escape');
  await expect(page.locator('.ticket-detail')).toHaveCount(0);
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
