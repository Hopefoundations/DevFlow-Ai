import { expect, test, type Locator, type Page } from '@playwright/test';

/*
 * One realistic user journey, run in order in a single browser tab:
 * register → project → Kanban task + drag-and-drop → API request → monitoring → AI assistant
 * → sign out/in → every page in light and dark mode.
 *
 * Tests share one tab because the access token lives only in memory and refresh tokens are
 * single-use, exactly as in real usage.
 */
test.describe.configure({ mode: 'serial' });

const run = Date.now().toString(36);
const user = { name: 'E2E Tester', email: `e2e-${run}@example.com`, password: 'Passw0rd-e2e' };
const projectName = `Website ${run}`;
const taskTitle = `Fix login redirect ${run}`;
// `.invalid` is reserved and never resolves: a deterministic failure with no internet needed.
const failingUrl = `http://devflow-e2e-${run}.invalid/health`;

let page: Page;
const pageErrors: string[] = [];

test.beforeAll(async ({ browser }) => {
  page = await browser.newPage();
  page.on('pageerror', (err) => pageErrors.push(err.message));
});

test.afterAll(async () => {
  await page.close();
});

test.afterEach(() => {
  expect(pageErrors, 'uncaught errors in the page').toEqual([]);
});

/** Native HTML5 drag-and-drop needs gradual mouse movement, like a real hand; one jump fires no drag events. */
async function dragAndDrop(source: Locator, target: Locator) {
  const from = (await source.boundingBox())!;
  const to = (await target.boundingBox())!;
  await page.mouse.move(from.x + from.width / 2, from.y + from.height / 2);
  await page.mouse.down();
  await page.mouse.move(from.x + from.width / 2 + 20, from.y + from.height / 2 + 20, { steps: 5 });
  await page.mouse.move(to.x + to.width / 2, to.y + to.height / 2, { steps: 10 });
  await page.mouse.up();
}

/** The phone-sized project: sidebar behind a menu button, and touch instead of mouse drag-and-drop. */
const isMobile = () => test.info().project.name === 'mobile';

async function goTo(label: string) {
  if (isMobile()) await page.getByRole('button', { name: 'Open menu' }).click();
  await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: label, exact: true }).click();
  await expect(page.getByRole('heading', { level: 1, name: label })).toBeVisible();
}

test('signed-out visitors are sent to the login page', async () => {
  await page.goto('/tasks');
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByRole('heading', { name: 'Sign in to DevFlow AI' })).toBeVisible();
});

test('registration rejects a weak password, then creates the account and a workspace', async () => {
  await page.getByRole('link', { name: 'Create an account' }).click();
  await page.getByLabel('Name').fill(user.name);
  await page.getByLabel('Email').fill(user.email);
  await page.getByLabel('Password').fill('short');
  await page.getByRole('button', { name: 'Create account' }).click();
  await expect(page.getByText('Password must be at least 8 characters')).toBeVisible();

  await page.getByLabel('Password').fill(user.password);
  await page.getByRole('button', { name: 'Create account' }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Dashboard' })).toBeVisible();
  // The header shows the user's name from tablet width up; on phones it's hidden to save space.
  if (!isMobile()) await expect(page.getByRole('banner').getByText(user.name, { exact: true })).toBeVisible();
  await expect(page.getByRole('banner').getByRole('combobox')).toHaveValue(/.+/); // personal workspace selected
});

test('a project can be created', async () => {
  await goTo('Projects');
  await page.getByRole('button', { name: 'New project' }).click();
  const dialog = page.getByRole('dialog', { name: 'New project' });
  await dialog.getByLabel('Name').fill(projectName);
  await dialog.getByRole('button', { name: 'Create project' }).click();
  await expect(dialog).toBeHidden();
  await expect(page.getByText(projectName).first()).toBeVisible();
});

test('a task can be created and moved across the Kanban board, and the move persists', async () => {
  await goTo('Tasks');
  await page.getByRole('button', { name: 'New task' }).click();
  const dialog = page.getByRole('dialog', { name: 'New task' });
  await dialog.getByLabel('Title').fill(taskTitle);
  await dialog.getByLabel('Priority').selectOption('HIGH');
  await dialog.getByRole('button', { name: 'Create task' }).click();
  await expect(dialog).toBeHidden();

  const todo = page.getByRole('region', { name: 'To Do' });
  const done = page.getByRole('region', { name: 'Done' });
  const card = page.locator('article', { hasText: taskTitle });
  await expect(todo.locator('article', { hasText: taskTitle })).toBeVisible();

  if (isMobile()) {
    // Touch screens don't produce HTML5 drag events, so phone users change the status in the task view.
    await card.getByRole('button').click();
    const detail = page.getByRole('dialog', { name: taskTitle });
    await detail.getByLabel('Status').selectOption('DONE');
    await detail.getByRole('button', { name: 'Save changes' }).click();
    await expect(page.getByRole('status').filter({ hasText: 'Task updated' })).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(detail).toBeHidden();
  } else {
    await dragAndDrop(card, done);
  }
  await expect(done.locator('article', { hasText: taskTitle })).toBeVisible();

  // Reload: the board is rebuilt from the server, and the session survives via the refresh cookie.
  await page.reload();
  await expect(page.getByRole('heading', { level: 1, name: 'Tasks' })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Done' }).locator('article', { hasText: taskTitle })).toBeVisible();
});

test('a comment can be added from the task detail view', async () => {
  await page.locator('article', { hasText: taskTitle }).getByRole('button').click();
  const dialog = page.getByRole('dialog', { name: taskTitle });
  await dialog.getByLabel('New comment').fill('Reproduced on staging.');
  await dialog.getByRole('button', { name: 'Post' }).click();
  await expect(dialog.getByText('Reproduced on staging.')).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(dialog).toBeHidden();
});

test('the API Workspace blocks internal addresses (SSRF protection)', async () => {
  await goTo('API Workspace');
  await page.getByLabel('URL').fill('http://169.254.169.254/latest/meta-data/');
  await page.getByRole('button', { name: 'Send', exact: true }).click();
  await expect(page.getByRole('alert').filter({ hasText: 'blocked for security reasons' })).toBeVisible();
});

test('a failing request shows its error and is recorded in monitoring', async () => {
  await page.getByLabel('URL').fill(failingUrl);
  await page.getByRole('button', { name: 'Send', exact: true }).click();
  await expect(page.getByText(/^Could not resolve host/)).toBeVisible({ timeout: 20_000 });

  await goTo('API Monitoring');
  const requestLog = page.locator('section', { has: page.getByRole('heading', { name: 'Request log' }) });
  const row = requestLog.getByRole('row', { name: new RegExp(`devflow-e2e-${run}\\.invalid`) });
  await expect(row).toBeVisible();
  await row.getByRole('button').click();
  await expect(page.getByRole('dialog', { name: 'Request details' })).toBeVisible();
  await page.keyboard.press('Escape');
});

test('the AI assistant answers and labels where the answer came from', async () => {
  await goTo('AI Assistant');
  const notConfigured = page.getByText('No AI provider is configured.');
  const configured = page.getByText(/^Using (Anthropic|OpenAI-compatible)/);
  await expect(notConfigured.or(configured)).toBeVisible();
  const aiConfigured = await configured.isVisible();

  await page.getByLabel('Message').fill('What does HTTP 429 mean?');
  // The error toast from the SSRF test may still sit over the Send button: close it like a user would.
  for (const dismiss of await page.getByRole('button', { name: 'Dismiss notification' }).all()) await dismiss.click();
  await page.getByRole('button', { name: 'Send', exact: true }).click({ timeout: 2_000 });
  const label = aiConfigured ? page.getByText(/^AI · /) : page.getByText('Built-in explanation (no AI provider configured)');
  await expect(label).toBeVisible({ timeout: aiConfigured ? 120_000 : 10_000 });
});

test('signing out ends the session and signing back in restores it', async () => {
  await page.getByRole('button', { name: 'Log out' }).click();
  await expect(page.getByRole('heading', { name: 'Sign in to DevFlow AI' })).toBeVisible();

  await page.goto('/tasks');
  await expect(page).toHaveURL(/\/login$/);
  await page.getByLabel('Email').fill(user.email);
  await page.getByLabel('Password').fill('wrong-password-1');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByText('Invalid email or password')).toBeVisible();

  await page.getByLabel('Password').fill(user.password);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Tasks' })).toBeVisible();
});

const PAGES: [label: string, slug: string][] = [
  ['Dashboard', 'dashboard'],
  ['Workspaces', 'workspaces'],
  ['Projects', 'projects'],
  ['Tasks', 'tasks'],
  ['API Workspace', 'api-workspace'],
  ['API Monitoring', 'monitoring'],
  ['Webhooks', 'webhooks'],
  ['GitHub', 'github'],
  ['AI Assistant', 'ai'],
  ['Settings', 'settings'],
];

for (const scheme of ['light', 'dark'] as const) {
  test(`every page renders without errors in ${scheme} mode`, async () => {
    await page.emulateMedia({ colorScheme: scheme });
    await expect(page.locator('html')).toHaveAttribute('data-theme', scheme);
    for (const [label, slug] of PAGES) {
      await goTo(label);
      await page.waitForLoadState('networkidle');
      await expect(page.getByRole('status').filter({ hasText: /Loading|Restoring/ })).toHaveCount(0);
      await expect(page.getByText("Couldn't load this")).toHaveCount(0);
      // Nothing may stick out sideways. The content scrolls inside <main>, so that's where overflow shows up;
      // wide things like the Kanban board scroll inside their own box and don't count.
      const overflow = await page.evaluate(() => {
        const main = document.querySelector('main')!;
        return Math.max(main.scrollWidth - main.clientWidth, document.documentElement.scrollWidth - document.documentElement.clientWidth);
      });
      expect.soft(overflow, `${slug} is wider than the screen`).toBeLessThanOrEqual(0);
      // Saved for a human to review the look of each page (git-ignored).
      const project = test.info().project.name;
      await page.screenshot({ path: `e2e-screenshots/${project}-${scheme}-${slug}.png`, fullPage: true, animations: 'disabled' });
    }
  });
}
