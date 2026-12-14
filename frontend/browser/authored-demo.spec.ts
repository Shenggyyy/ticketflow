import { test, expect } from '@playwright/test';

test('photo catalog links a city search to the matching published show, price and seat map', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/');
  await expect(page.locator('.hero')).toHaveCSS('--photo', /12265693\.jpg/);
  const search = page.getByRole('searchbox');
  await search.fill('广州');
  const show = page.locator('.event-card').filter({ hasText: '暮色回响' });
  await expect(show).toContainText('CNY 168.00');
  await expect(show.locator('img')).toHaveAttribute('src', '/shows/1047442.jpg');
  await expect.poll(() => show.locator('img').evaluate((image: HTMLImageElement) => image.naturalWidth)).toBeGreaterThan(0);
  await search.clear();
  await page.locator('.category-filters').getByRole('button', { name: '音乐节', exact: true }).click();
  await expect(page.locator('.event-card')).toHaveCount(1);
  await show.click();
  await expect(page.locator('.session-header img')).toHaveAttribute('src', '/shows/1047442.jpg');
  await expect(page.locator('.session-venue')).toHaveText('广州 · 南岸露天剧场');
  await page.locator('.session-option').click();
  await expect(page.locator('.seat')).toHaveCount(24);
  await page.locator('.seat').first().click();
  await expect(page.locator('.summary-total')).toContainText('CNY 168.00');
  await page.getByRole('button', { name: 'English', exact: true }).click();
  await expect(page.locator('.session-venue')).toHaveText('Guangzhou · Southbank Amphitheatre');
  await expect(page.locator('.session-header h2')).toHaveText('Dusk Echoes · City Music Festival');
  await expect(page.locator('.seat[aria-pressed=true]')).toHaveCount(1);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
});

test('authored synthetic fixture copy switches in cards and details without replacing business state', async ({ page }) => {
  // The Compose demo helper creates this exact fixture through the administrator API.
  if (!process.env.TICKETFLOW_DEMO_URL) throw new Error('Use infra/verify-compose.ps1 -Demo.');
  await page.goto('/');
  const card = page.getByRole('button', { name: /合成演示之夜/ });
  await expect(card).toContainText('CNY 128.00');
  await expect(card.locator('.event-facts')).toContainText(/\d{4}年\d+月\d+日/);
  await expect(card.locator('.event-facts')).toContainText(/[\u4e00-\u9fff]+ · [\u4e00-\u9fff]+/);
  await expect(card).not.toContainText(/Asia\/Shanghai|场馆\s*#\d+/);
  await page.screenshot({ path: '../target/redesign-home-zh.png', fullPage: true });
  await page.getByRole('link', { name: '登录', exact: true }).click();
  await page.screenshot({ path: '../target/redesign-login-zh.png', fullPage: true });
  await page.getByRole('link', { name: '浏览活动', exact: true }).click();
  await expect(card).toContainText('不代表真实活动');
  await expect(card.locator('.event-art > span')).toHaveText('音乐');
  await card.click();
  await page.locator('.session-list button').first().click();
  await page.locator('.seat').first().click();
  const selected = await page.locator('.seat[aria-pressed=true]').getAttribute('data-seat-id');
  await expect(page.locator('.session-panel h2')).toHaveText('合成演示之夜');
  await page.getByRole('button', { name: 'English', exact: true }).click();
  await expect(page.locator('.session-panel h2')).toHaveText('Synthetic Demo Night');
  await expect(page.locator('.session-panel')).toContainText('Local synthetic fixture. No real event or funds.');
  expect(await page.locator('.seat[aria-pressed=true]').getAttribute('data-seat-id')).toBe(selected);
  await page.getByRole('button', { name: '中文', exact: true }).click();
  await expect(page.locator('.session-panel h2')).toHaveText('合成演示之夜');
  await page.screenshot({ path: '../target/redesign-seats-zh.png', fullPage: true });
});

test('search, failed public posters, map controls and long bilingual copy work at mobile widths', async ({ page }) => {
  await page.route('**/api/v1/events', async route => {
    const response = await route.fetch();
    const events = await response.json();
    await route.fulfill({ json: events.filter((event: { name: string }) => event.name === 'Synthetic Demo Night').slice(0, 1).map((event: object) => ({ ...event, name: 'Original event with a deliberately long title / 保留原文的活动名称', posterUrl: 'https://poster.synthetic.invalid/unavailable.png' })) });
  });
  await page.route('https://poster.synthetic.invalid/**', route => route.abort());
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/');
  await expect(page.locator('.poster-graphic')).toHaveCount(1);
  await page.getByRole('searchbox').fill('missing-name');
  await expect(page.locator('.empty')).toContainText('没有匹配');
  await page.getByRole('button', { name: '清除筛选' }).click();
  await page.getByRole('button', { name: 'English', exact: true }).click();
  await expect(page.locator('.event-card')).toContainText('Original event');
  await expect(page.locator('.event-card')).toContainText('CNY 128.00');
  await page.screenshot({ path: '../target/redesign-home-en-mobile.png', fullPage: true });
  await page.locator('.event-card').click(); await page.locator('.session-list button').first().click();
  const first = page.locator('.seat').first(); await first.focus(); await first.press('ArrowRight');
  await expect(page.locator('.seat').nth(1)).toBeFocused();
  await page.keyboard.press('Enter');
  await expect(page.locator('.seat[aria-pressed=true]')).toHaveCount(1);
  await page.getByRole('button', { name: 'Zoom in on seat map' }).click();
  await expect(page.getByRole('group', { name: 'Seat map controls' })).toContainText('120%');
  await page.getByRole('button', { name: 'Reset view' }).click();
  await expect(page.getByRole('group', { name: 'Seat map controls' })).toContainText('100%');
  await page.getByRole('button', { name: '中文', exact: true }).click();
  await expect(page.locator('.seat[aria-pressed=true]')).toHaveCount(1);
  for (const width of [320, 390, 760]) {
    await page.setViewportSize({ width, height: 844 });
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
    const action = await page.getByRole('button', { name: '登录后持座' }).boundingBox();
    expect(action!.y + action!.height).toBeLessThanOrEqual(844);
    expect(action!.x).toBeGreaterThanOrEqual(0);
  }
  await page.setViewportSize({ width: 390, height: 844 });
  await page.locator('.seat-panel').scrollIntoViewIfNeeded();
  await page.screenshot({ path: '../target/redesign-seats-zh-mobile.png' });
});
