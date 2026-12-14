import { expect, test } from '@playwright/test';
import { randomUUID } from 'node:crypto';

test('assistant shortcuts share a conversation and offer a seat without reserving or purchasing', async ({ page }) => {
  const unexpected: string[] = [];
  await page.route('**/api/v1/**', route => {
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith('/auth/csrf')) return route.fulfill({ json: { token: 'test', headerName: 'X-CSRF' } });
    if (path.endsWith('/auth/refresh')) return route.fulfill({ json: {
      accessToken: randomUUID(), user: { id: '1', displayName: 'Visitor', role: 'USER' },
    } });
    if (path.endsWith('/events')) return route.fulfill({ json: [] });
    unexpected.push(path);
    return route.abort();
  });

  const messages: { message: string; language: string; conversationId: string }[] = [];
  const release = Promise.withResolvers<void>();
  const help = '我可以帮你找票。\n' + '告诉我日期、预算、张数和座位偏好。\n'.repeat(24) + 'A'.repeat(120);
  const option = {
    optionId: randomUUID().replaceAll('-', ''), sessionId: '4', eventName: 'Starlight', startTime: '2099-01-01T11:30:00Z',
    timezone: 'Asia/Shanghai', seatIds: ['7'], labels: ['A1'], totalAmountMinor: '12000', currency: 'CNY', hold: null,
  };
  await page.route('**/agent/chat', async route => {
    const request = route.request();
    expect(request.method()).toBe('POST');
    const body = request.postDataJSON();
    if (body.action === 'hold') {
      expect(body).toEqual({ action: 'hold', optionId: option.optionId,
        conversationId: messages[0].conversationId, language: 'zh' });
      const hold = { id: '8', sessionId: option.sessionId, status: 'ACTIVE',
        serverTime: new Date().toISOString(), expiresAt: new Date(Date.now() + 600000).toISOString(),
        items: [{ sessionSeatId: '7', unitAmountMinor: '12000', currency: 'CNY' }] };
      return route.fulfill({ json: { reply: '已预留', steps: ['hold_seats'], cards: [{ ...option, hold }] } });
    }
    expect(Object.keys(body).sort()).toEqual(['conversationId', 'language', 'message']);
    messages.push(body);
    if (messages.length === 1) await release.promise;
    if (body.message === '你能干什么' || body.message === 'What can you do?') {
      return route.fulfill({ json: { reply: help, steps: [], cards: [] } });
    }
    const steps = ['search_events', 'find_seat_options'];
    const result = { reply: 'Starlight', steps, cards: [option] };
    const frames = [...steps.map(step => ({ step })), { result }];
    return route.fulfill({
      contentType: 'application/x-ndjson', body: frames.map(frame => JSON.stringify(frame)).join('\n'),
    });
  });

  await page.setViewportSize({ width: 320, height: 740 });
  await page.goto('/');
  const assistant = page.locator('.assistant');
  await assistant.locator('summary').click();
  const draft = assistant.getByRole('textbox');
  const action = (name: string) => assistant.getByRole('button', { name, exact: true });
  await draft.fill('周六晚上');
  await action('你能干什么').click();
  await expect(assistant.getByRole('status')).toContainText('正在处理请求');
  await expect(action('随便来一张')).toBeDisabled();
  release.resolve();
  await expect(assistant.locator('.assistant-reply')).toContainText('我可以帮你找票');
  const log = assistant.getByRole('log');
  await expect.poll(() => log.evaluate(element => {
    const top = element.querySelector('.assistant-reply')!.getBoundingClientRect().top;
    return Math.abs(top - element.getBoundingClientRect().top) < 12 && element.scrollHeight > element.clientHeight;
  })).toBeTruthy();
  expect(await log.evaluate(element => element.scrollWidth <= element.clientWidth)).toBeTruthy();
  await action('随便来一张').click();
  await expect(action('预留此方案')).toBeVisible();
  await expect(assistant.getByRole('list')).toContainText('筛选座位');
  await expect(assistant.locator('article')).toContainText('CNY 120.00');
  await expect(action('确认购买')).toHaveCount(0);
  await action('预留此方案').click();
  await expect(action('确认购买')).toBeVisible();
  await expect(action('放弃')).toBeVisible();
  await expect(draft).toHaveValue('周六晚上');

  await page.getByRole('button', { name: 'English', exact: true }).click();
  await action('What can you do?').click();
  await expect(assistant.locator('article')).toHaveCount(0);
  await action('Suggest one ticket').click();
  await expect(action('Hold this option')).toBeVisible();
  await expect(action('Confirm purchase')).toHaveCount(0);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
  await draft.press('Enter');
  await expect(draft).toHaveValue('');
  expect(messages.map(({ message, language }) => [message, language])).toEqual([
    ['你能干什么', 'zh'], ['随便来一张', 'zh'], ['What can you do?', 'en'], ['Suggest one ticket', 'en'], ['周六晚上', 'en'],
  ]);
  expect(new Set(messages.map(entry => entry.conversationId)).size).toBe(1);
  expect(unexpected).toEqual([]);
});
