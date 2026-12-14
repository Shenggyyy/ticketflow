import { expect, test } from '@playwright/test';

test('session cards use local dates and keep the selected venue through layout and language changes', async ({ page }) => {
  await page.clock.setFixedTime(new Date('2026-10-03T04:30:00Z'));
  const events = [
    { id: '1', name: '星河 / Starlight', description: '周末音乐会演示场。Synthetic weekend concert.' },
    { id: '2', name: '海风 / Sea Breeze', description: '周末音乐会演示场。Synthetic weekend concert.' },
    { id: '3', name: '林间回响 · 室内乐专场', description: '在四重奏的旋律中，走进静谧的森林。' },
  ].map(event => ({ ...event, category: 'MUSIC', posterUrl: null, status: 'PUBLISHED' }));
  const sessions = [
    { id: '11', venueId: '1', startTime: '2026-10-04T04:02:00Z', salesStartTime: '2026-10-03T04:01:00Z', salesEndTime: '2026-10-03T05:02:00Z' },
    { id: '12', venueId: '2', startTime: '2026-10-10T11:30:00Z', salesStartTime: '2026-10-05T02:00:00Z', salesEndTime: '2026-10-10T10:00:00Z' },
  ].map(session => ({ ...session, eventId: '1', timezone: 'Asia/Shanghai', status: 'PUBLISHED' }));
  const seats = Array.from({ length: 16 }, (_, i) => ({
    id: String(i + 1), rowLabel: i < 8 ? 'A' : 'B', seatNumber: String(i % 8 + 1), sectionName: '池座',
    xCoordinate: (i % 8) * 56, yCoordinate: Math.floor(i / 8) * 64, amountMinor: '12800', currency: 'CNY', status: 'AVAILABLE',
  }));
  await page.route('**/api/v1/**', route => {
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith('/auth/csrf')) return route.fulfill({ json: { token: 'test', headerName: 'X-CSRF' } });
    if (path.endsWith('/events')) return route.fulfill({ json: events });
    if (path.endsWith('/events/1/sessions')) return route.fulfill({ json: sessions });
    if (path.endsWith('/sessions')) {
      const id = path.split('/').at(-2);
      return route.fulfill({ json: [{ ...sessions[1], id: id + '1', eventId: id, venueId: id }] });
    }
    if (path.endsWith('/seats')) return route.fulfill({ json: seats });
    return route.fulfill({ status: 401, json: { code: 'UNAUTHENTICATED' } });
  });
  await page.goto('/');
  await expect(page.locator('.event-facts')).toHaveCount(3);
  await expect(page.locator('.event-card h3').first()).toHaveText('星河 · 周末交响音乐会');
  await expect(page.locator('.event-facts').first()).toContainText('上海 · 云澜大剧院');
  await page.screenshot({ path: '../target/session-catalog.png', fullPage: true });
  await page.locator('.event-card').first().click();
  const options = page.locator('.session-option'), first = options.first();
  await expect(page.locator('.session-panel')).not.toContainText(/Asia\/Shanghai|场馆\s*#|Shanghai/);
  await expect(first.locator('.session-stamp')).toContainText('2026年10月04');
  await expect(first.locator('strong')).toHaveText('周日 12:02');
  await expect(first.locator('.session-venue')).toHaveText('上海 · 云澜大剧院');
  await expect(first.locator('.session-sales')).toHaveText('售票时间 10月3日 12:01 – 13:02');
  await expect(first.locator('.sale-state')).toHaveText('售票中');
  await expect(options.last().locator('.sale-state')).toHaveText('即将开售');
  await expect(options.last().locator('.session-sales')).toHaveText('售票时间 10月5日 10:00 – 10月10日 18:00');
  await first.press('Enter');
  await expect(first).toHaveAttribute('aria-pressed', 'true');
  await page.locator('.seat').nth(3).click();
  await page.locator('.seat').nth(4).click();
  await page.mouse.move(0, 0);
  await page.evaluate(() => window.scrollTo(0, 0));
  await expect(page.locator('.seat[aria-pressed=true]')).toHaveCount(2);
  await page.screenshot({ path: '../target/session-preview.png', fullPage: true });
  for (const width of [768, 390, 320]) {
    await page.setViewportSize({ width, height: 844 });
    if (width === 390) await page.screenshot({ path: '../target/session-mobile.png' });
    for (const language of ['English', '中文']) {
      await page.getByRole('button', { name: language, exact: true }).click();
      await expect(first.locator('.session-venue')).toHaveText(language === 'English' ? 'Shanghai · Yunlan Grand Theatre' : '上海 · 云澜大剧院');
      await expect(page.locator('.seat[aria-pressed=true]')).toHaveCount(2);
      expect(await options.evaluateAll(items => items.every(item => item.scrollWidth <= item.clientWidth))).toBeTruthy();
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
    }
  }
  await page.clock.setFixedTime(new Date('2026-10-03T05:02:00Z'));
  await expect(first.locator('.sale-state')).toHaveText('售票结束');
  await page.getByRole('button', { name: '返回活动列表' }).click();
  await expect(page.locator('.event-card')).toHaveCount(3);
});
