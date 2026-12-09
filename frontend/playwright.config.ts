import { defineConfig, devices } from '@playwright/test';

/**
 * Browser end-to-end tests. They run against an already running DevFlow stack:
 *   Docker:  docker compose up -d --build      (default, http://localhost:3000)
 *   Dev:     E2E_BASE_URL=http://localhost:5173 npm run e2e
 */
export default defineConfig({
  testDir: './e2e',
  // One user journey shared across tests keeps us well under the login rate limit (10/min per IP).
  fullyParallel: false,
  workers: 1,
  retries: 0,
  timeout: 30_000,
  expect: { timeout: 10_000 },
  reporter: [['list']],
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://localhost:3000',
    viewport: { width: 1440, height: 900 },
    colorScheme: 'light',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  // Run one after another (workers: 1). Each run signs in 3 times, so the three projects stay under
  // the 10-per-minute login limit.
  projects: [
    { name: 'chromium', use: { ...devices['Desktop Chrome'], viewport: { width: 1440, height: 900 } } },
    { name: 'firefox', use: { ...devices['Desktop Firefox'], viewport: { width: 1280, height: 800 } } },
    { name: 'mobile', use: { ...devices['Pixel 7'] } },
  ],
});
