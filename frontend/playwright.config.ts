import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './browser', workers: 1, fullyParallel: false, timeout: 45_000,
  reporter: [['list']],
  use: { baseURL: process.env.TICKETFLOW_DEMO_URL, browserName: 'chromium', channel: process.env.PLAYWRIGHT_CHANNEL || undefined, trace: 'off', screenshot: 'off', viewport: { width: 1280, height: 900 } },
});
