import { test, expect } from '@playwright/test';
import { randomUUID } from 'node:crypto';

test('release a held group and require a click before ordering and simulating payment', async ({ page }) => {
  test.skip(!process.env.TICKETFLOW_DEMO_URL || !process.env.TICKETFLOW_AGENT_URL,
    'Requires an isolated booking service and seeded weekend sessions.');
  test.setTimeout(170_000);
  const writes: string[] = [];
  page.on('request', request => {
    const path = new URL(request.url()).pathname;
    if (request.method() === 'POST' && /^\/api\/v1\/(orders|payments)(\/|$)/.test(path)) writes.push(path);
    if (request.method() === 'DELETE') writes.push(path);
  });
  await page.goto('/#account');
  await page.getByRole('button', { name: 'English', exact: true }).click();
  await page.getByRole('button', { name: 'New here? Create an account' }).click();
  await page.getByLabel('Display name', { exact: true }).fill('Weekend Visitor');
  await page.getByLabel('Email', { exact: true }).fill(randomUUID() + '@synthetic.invalid');
  await page.getByLabel('Password', { exact: true }).fill(randomUUID());
  await page.getByRole('button', { name: 'Create account', exact: true }).click();
  await page.getByRole('button', { name: '中文', exact: true }).click();
  const assistant = page.locator('.assistant');
  await assistant.locator('summary').click();

  const reserve = async () => {
    await assistant.getByLabel('购票需求').fill('帮我预留周六晚上星河的两张连座，总价不超过300元');
    const stream = page.waitForResponse(response => response.url().endsWith('/agent/chat'), { timeout: 70_000 });
    await assistant.getByRole('button', { name: '发送' }).click();
    expect((await stream).headers()['content-type']).toContain('application/x-ndjson');
    await expect(assistant.getByRole('button', { name: '确认购买' })).toBeEnabled({ timeout: 70_000 });
    await expect(assistant.locator('article')).toContainText('星河');
    await expect(assistant.locator('article')).toContainText('CNY 240.00');
    await expect(assistant.getByLabel('持座倒计时')).toHaveText(/\d+:\d\d/);
  };
  await reserve();
  expect(writes).toEqual([]);
  await assistant.getByRole('button', { name: '放弃' }).click();
  await expect(assistant.getByRole('status')).toContainText('已释放');
  expect(writes).toEqual([expect.stringMatching(/^\/api\/v1\/holds\/\d+$/)]);
  writes.length = 0;

  await page.setViewportSize({ width: 390, height: 844 });
  await reserve();
  await page.getByRole('button', { name: 'English', exact: true }).click();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
  expect(writes).toEqual([]);
  await assistant.getByRole('button', { name: 'Confirm purchase' }).click();
  await expect(page).toHaveURL(/#tickets$/);
  await expect(page.getByRole('button', { name: 'Show ticket', exact: true })).toHaveCount(2);
  await expect(page.locator('.ticket-card h2')).toHaveText([/星河/, /星河/]);
  expect(writes).toEqual(['/api/v1/orders', expect.stringMatching(/^\/api\/v1\/payments\/\d+\/confirm$/)]);
});
