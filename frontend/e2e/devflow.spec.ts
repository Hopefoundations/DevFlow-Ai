import { createHmac } from 'node:crypto';
import { expect, test, type Locator, type Page, type Request } from '@playwright/test';

/*
 * One realistic user journey, run in order in a single browser tab:
 * register → project → Kanban task + drag-and-drop → API request → monitoring → AI assistant
 * → API environments + collections → webhooks → GitHub demo data → sign out/in → every page in
 * light and dark mode.
 *
 * Tests share one tab because the access token lives only in memory and refresh tokens are
 * single-use, exactly as in real usage. New tests belong in this journey: a separate file would need
 * its own sign-in, and those are limited to 10 per minute.
 *
 * Each run registers its own account, so it always starts from an empty workspace. The environment,
 * collection, webhook and GitHub tests also delete what they create.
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

/** Failed requests during the current test, e.g. "404 GET /api/workspaces/:id/webhooks". */
const failedRequests = new Set<string>();
let expectedFailures: string[] = [];
/** A test that provokes errors on purpose must list them here; any other failed request fails the test. */
const expectFailures = (...requests: string[]) => (expectedFailures = requests);
const describeRequest = (request: Request) => `${request.method()} ${new URL(request.url()).pathname.replace(/[0-9a-f-]{36}/g, ':id')}`;

test.beforeAll(async ({ browser }) => {
  page = await browser.newPage();
  page.on('pageerror', (err) => pageErrors.push(err.message));
  page.on('console', (message) => {
    // Browsers also log every failed request here, without saying which; those are checked below by address.
    if (message.type() === 'error' && !message.text().startsWith('Failed to load resource')) pageErrors.push(message.text());
  });
  page.on('response', (response) => {
    if (response.status() >= 400) failedRequests.add(`${response.status()} ${describeRequest(response.request())}`);
  });
  page.on('requestfailed', (request) => {
    // Leaving a page cancels whatever it was still loading, which is harmless. Cutting off a change is not:
    // the test can't know whether it was saved.
    const cancelled = request.failure()?.errorText.includes('ABORTED');
    if (!cancelled || request.method() !== 'GET') failedRequests.add(`no answer ${describeRequest(request)}`);
  });
});

test.afterAll(async () => {
  await page.close();
});

test.afterEach(() => {
  const failed = [...failedRequests].sort();
  const expected = expectedFailures.sort();
  failedRequests.clear();
  expectedFailures = [];
  expect(pageErrors, 'uncaught and console errors in the page').toEqual([]);
  expect(failed, 'failed requests').toEqual(expected);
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

/** Nothing may stick out sideways. Also saves a screenshot for a human to review (git-ignored). */
async function checkLayout(slug: string) {
  // The content scrolls inside <main> or an open dialog, so that's where overflow shows up; wide things
  // like the Kanban board scroll inside their own box and don't count.
  const overflow = await page.evaluate(() =>
    Math.max(...[...document.querySelectorAll('html, main, dialog[open], dialog[open] > *')].map((el) => el.scrollWidth - el.clientWidth)),
  );
  expect.soft(overflow, `${slug} is wider than the screen`).toBeLessThanOrEqual(0);
  await page.screenshot({ path: `e2e-screenshots/${test.info().project.name}-${slug}.png`, fullPage: true, animations: 'disabled' });
}

/** Row buttons such as "Delete" appear when the mouse is over the row. Touch screens have no hover, so there they must simply be visible. */
async function clickRowAction(row: Locator, name: string) {
  const button = row.getByRole('button', { name });
  if (!isMobile()) await row.hover();
  await expect.poll(() => opacityOf(button), `"${name}" can be seen`).toBe(1);
  await button.click();
}

/** 0 = fully transparent, 1 = fully shown. Playwright itself treats transparent buttons as visible. */
const opacityOf = (element: Locator) =>
  element.evaluate((el) => {
    let opacity = 1;
    for (let node: Element | null = el; node; node = node.parentElement) opacity *= Number(getComputedStyle(node).opacity);
    return opacity;
  });

/** The latest pop-up message with this text. */
const toast = (role: 'status' | 'alert', text: string) => page.getByRole(role).filter({ hasText: text }).last();

test('signed-out visitors are sent to the login page', async () => {
  expectFailures('401 POST /api/auth/refresh'); // how the app finds out that nobody is signed in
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
    // The card moves on screen before the server has answered, so wait for the answer before reloading.
    const moved = page.waitForResponse((r) => r.request().method() === 'PATCH' && r.url().endsWith('/move'));
    await dragAndDrop(card, done);
    const response = await moved;
    expect(response.status()).toBe(200);
    expect(await response.json()).toMatchObject({ title: taskTitle, status: 'DONE' });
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
  expectFailures('400 POST /api/workspaces/:id/api-execute');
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

// ---------------------------------------------------------------- API environments

const environment = `Staging ${run}`;
const host = `devflow-e2e-${run}.invalid`;
const secretValue = `not-a-real-secret-${run}`;

const environmentsDialog = () => page.getByRole('dialog', { name: 'Environments' });
const environmentSelect = () => page.getByRole('combobox', { name: 'Environment' });

/** Saves the open environment and returns what the server answered. */
async function saveEnvironment() {
  const saved = page.waitForResponse((r) => r.url().includes('/api-environments') && r.request().method() !== 'GET');
  await environmentsDialog().getByRole('button', { name: 'Save environment' }).click();
  return saved;
}

/** Sends the request in the editor and returns the server's raw answer. */
async function sendRequest(url: string) {
  await page.getByLabel('URL').fill(url);
  const executed = page.waitForResponse((r) => r.url().endsWith('/api-execute'));
  await page.getByRole('button', { name: 'Send', exact: true }).click();
  return (await executed).text();
}

test('an environment is validated, saved, and never shows its secret again', async () => {
  expectFailures('400 POST /api/workspaces/:id/api-environments'); // the duplicate variable name
  await goTo('API Workspace');
  await expect(environmentSelect().getByRole('option')).toHaveText(['No environment']);
  await page.getByRole('button', { name: 'Environments' }).click();
  const dialog = environmentsDialog();
  await dialog.getByRole('button', { name: 'New environment' }).click();
  await expect(dialog.getByRole('button', { name: 'Save environment' })).toBeDisabled(); // no name yet
  await dialog.getByLabel('Name', { exact: true }).fill(environment);

  const variables = { host, api_key: secretValue, region: 'eu-test' };
  for (const [i, [name, value]] of Object.entries(variables).entries()) {
    await dialog.getByRole('button', { name: 'Add variable' }).click();
    await dialog.getByLabel('Variable name').nth(i).fill(name);
    await dialog.getByLabel('Variable value').nth(i).fill(value);
  }
  const secretInput = dialog.getByLabel('Variable value').nth(1);
  await expect(secretInput).toHaveAttribute('type', 'text');
  await dialog.getByRole('checkbox', { name: 'Secret' }).nth(1).check();
  await expect(secretInput).toHaveAttribute('type', 'password');
  await checkLayout('environment-editor');

  // Two variables can't share a name; the dialog stays open so the mistake can be fixed.
  await dialog.getByLabel('Variable name').nth(2).fill('host');
  await saveEnvironment();
  await expect(toast('alert', 'Duplicate variable name: host')).toBeVisible();
  await dialog.getByLabel('Variable name').nth(2).fill('region');

  const response = await saveEnvironment();
  expect(response.ok()).toBe(true);
  expect(await response.text(), 'the server must not send the secret back').not.toContain(secretValue);
  await expect(secretInput).toHaveValue('');
  await expect(secretInput).toHaveAttribute('placeholder', /stored/);
  await expect(dialog.getByLabel('Variable value').nth(0)).toHaveValue(host); // ordinary values stay readable
  expect(await page.content(), 'the secret must be gone from the page').not.toContain(secretValue);

  await page.keyboard.press('Escape');
  await expect(dialog).toBeHidden();
});

test('undefined variables in the URL are named, with and without an environment', async () => {
  expectFailures('400 POST /api/workspaces/:id/api-execute');
  await sendRequest('http://{{host}}/{{version}}');
  await expect(toast('alert', 'Undefined variables in the URL: {{host}}, {{version}}.')).toBeVisible();

  await environmentSelect().selectOption({ label: environment }); // it defines host, but not version
  await sendRequest('http://{{host}}/{{version}}');
  await expect(toast('alert', 'Undefined variable in the URL: {{version}}.')).toBeVisible();
  await expect(page.getByText('No response yet')).toBeVisible();
  await environmentSelect().selectOption('');
});

test('the selected environment fills in variables, and secrets stay masked in the result', async () => {
  const params = { ref: '{{api_key}}', region: '{{region}}', other: '{{missing}}' };
  for (const [i, [name, value]] of Object.entries(params).entries()) {
    await page.getByLabel('Key', { exact: true }).nth(i).fill(name); // filling the blank last row adds the next one
    await page.getByLabel('Value', { exact: true }).nth(i).fill(value);
  }
  await expect(environmentSelect()).toHaveValue('');
  await sendRequest(`http://${host}/status`);
  await expect(page.getByText('Unresolved variables: {{api_key}}, {{missing}}, {{region}}.')).toBeVisible();

  await environmentSelect().selectOption({ label: environment });
  const result = await sendRequest('http://{{host}}/status');
  await expect(page.getByText(`Could not resolve host: ${host}`)).toBeVisible();
  await expect(page.getByText('Unresolved variables: {{missing}}.')).toBeVisible();
  const finalUrl = page.getByText(/^Final URL:/);
  await expect(finalUrl).toContainText('ref=[REDACTED]');
  await expect(finalUrl).toContainText('region=eu-test');
  expect(result, 'the server must not send the secret back').not.toContain(secretValue);
  await checkLayout('api-workspace-result');
});

test('environments can be edited without retyping a secret, switched between and deleted', async () => {
  await page.getByRole('button', { name: 'Environments' }).click();
  const dialog = environmentsDialog();
  await dialog.getByRole('button', { name: environment }).click();
  await dialog.getByLabel('Name', { exact: true }).fill(`${environment} edited`);
  await dialog.getByLabel('Variable value').nth(0).fill(`edited-${host}`);
  await dialog.getByRole('checkbox', { name: 'Enabled' }).nth(2).uncheck(); // region
  expect((await saveEnvironment()).ok()).toBe(true);
  await page.keyboard.press('Escape');

  // Still selected, under its new name. The secret was left blank, so the stored one is still used.
  await expect(environmentSelect().getByRole('option', { selected: true })).toHaveText(`${environment} edited`);
  await sendRequest('http://{{host}}/status');
  await expect(page.getByText(`Could not resolve host: edited-${host}`)).toBeVisible();
  await expect(page.getByText('Unresolved variables: {{missing}}, {{region}}.')).toBeVisible(); // region is switched off
  await expect(page.getByText(/^Final URL:/)).toContainText('ref=[REDACTED]');

  // A second environment with another host: each request uses the one that is selected.
  const production = `Production ${run}`;
  await page.getByRole('button', { name: 'Environments' }).click();
  await dialog.getByRole('button', { name: 'New environment' }).click();
  await dialog.getByLabel('Name', { exact: true }).fill(production);
  await dialog.getByRole('button', { name: 'Add variable' }).click();
  await dialog.getByLabel('Variable name').fill('host');
  await dialog.getByLabel('Variable value').fill(`production-${host}`);
  expect((await saveEnvironment()).ok()).toBe(true);
  await page.keyboard.press('Escape');
  await environmentSelect().selectOption({ label: production });
  await sendRequest('http://{{host}}/status');
  await expect(page.getByText(`Could not resolve host: production-${host}`)).toBeVisible();
  await environmentSelect().selectOption({ label: `${environment} edited` });
  await sendRequest('http://{{host}}/status');
  await expect(page.getByText(`Could not resolve host: edited-${host}`)).toBeVisible();

  const deleteEnvironment = async (name: string) => {
    await page.getByRole('button', { name: 'Environments' }).click();
    await dialog.getByRole('button', { name }).click();
    await dialog.getByRole('button', { name: 'Delete' }).click();
    await page.getByRole('dialog', { name: 'Delete environment?' }).getByRole('button', { name: 'Delete' }).click();
    await expect(dialog.getByRole('button', { name })).toHaveCount(0);
    await page.keyboard.press('Escape');
  };
  // The deleted environment was the selected one: requests must work again, without it and with the other one.
  await deleteEnvironment(`${environment} edited`);
  await expect(environmentSelect()).toHaveValue('');
  await sendRequest(`http://${host}/after-delete`);
  await expect(page.getByText(`Could not resolve host: ${host}`)).toBeVisible();
  await environmentSelect().selectOption({ label: production });
  await sendRequest('http://{{host}}/after-delete');
  await expect(page.getByText(`Could not resolve host: production-${host}`)).toBeVisible();
  await deleteEnvironment(production);
  await expect(environmentSelect().getByRole('option')).toHaveText(['No environment']);
});

/** Creates a collection, saves the request in the editor into it, and opens the collection in the list. */
async function saveInNewCollection(collection: string, request: string) {
  await page.getByRole('button', { name: 'New collection' }).click();
  await page.getByPlaceholder('Collection name').fill(collection);
  await page.getByRole('button', { name: 'Add', exact: true }).click();
  const collectionButton = page.getByRole('button', { name: collection });
  await expect(collectionButton).toBeVisible();
  await page.getByRole('button', { name: 'Save as…' }).click();
  const dialog = page.getByRole('dialog', { name: 'Save request' });
  await dialog.getByLabel('Name').fill(request);
  await dialog.getByLabel('Collection').selectOption({ label: collection });
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(dialog).toBeHidden();
  await collectionButton.click();
  return {
    collectionButton,
    collectionRow: page.locator('div.group', { has: collectionButton }),
    requestRow: page.getByRole('listitem').filter({ has: page.getByRole('button', { name: `Delete ${request}` }) }).last(),
  };
}

const deleteConfirmed = (what: string) =>
  page.getByRole('dialog', { name: `Delete ${what}?` }).getByRole('button', { name: 'Delete' }).click();
const savedBadge = (text: 'Saved' | 'Unsaved') => page.getByText(text, { exact: true });

/** The editor kept the text of a saved request that is gone; sending it must work like any new request. */
async function expectUnsavedButUsable() {
  await expect(savedBadge('Unsaved')).toBeVisible();
  await expect(page.getByLabel('URL')).toHaveValue(failingUrl);
  await sendRequest(failingUrl);
  await expect(page.getByText(`Could not resolve host: ${host}`)).toBeVisible();
}

test('a request can be saved in a collection, reopened and deleted', async () => {
  const request = `Health ${run}`;
  await page.getByLabel('URL').fill(failingUrl);
  const { collectionButton, collectionRow, requestRow } = await saveInNewCollection(`Smoke checks ${run}`, request);
  await page.getByRole('button', { name: 'New request' }).click();
  await expect(page.getByLabel('URL')).toHaveValue('');
  await requestRow.getByRole('button', { name: `GET ${request}` }).click();
  await expect(page.getByLabel('URL')).toHaveValue(failingUrl);

  page.once('dialog', (prompt) => prompt.accept('Nightly')); // the folder name is asked in a browser prompt
  await clickRowAction(collectionRow, 'New folder');
  const folderRow = page.locator('div.group', { hasText: 'Nightly' });
  await expect(folderRow).toBeVisible();
  await checkLayout('api-workspace-collection');
  if (!isMobile()) {
    // With the mouse elsewhere the row buttons are hidden, but the Tab key must still reach every one of them.
    await page.mouse.move(0, 0);
    await page.getByRole('button', { name: 'Import collection' }).focus();
    await expect.poll(() => opacityOf(collectionRow.getByRole('button', { name: 'New folder' }))).toBe(0);
    for (const next of [
      collectionButton,
      collectionRow.getByRole('button', { name: 'New folder' }),
      collectionRow.getByRole('button', { name: 'Export collection' }),
      collectionRow.getByRole('button', { name: 'Delete collection' }),
      folderRow.getByRole('button', { name: 'Delete folder Nightly' }),
      requestRow.getByRole('button', { name: `GET ${request}` }),
      requestRow.getByRole('button', { name: `Delete ${request}` }),
    ]) {
      await page.keyboard.press('Tab');
      await expect(next).toBeFocused();
      expect(await opacityOf(next), 'the focused button can be seen').toBe(1);
    }
  }

  await clickRowAction(folderRow, 'Delete folder Nightly');
  await deleteConfirmed('folder');
  await expect(folderRow).toHaveCount(0);
  await expect(savedBadge('Saved')).toBeVisible(); // the open request wasn't in that folder

  await clickRowAction(requestRow, `Delete ${request}`);
  await deleteConfirmed('request');
  await expect(page.getByText('Empty collection')).toBeVisible();
  await expectUnsavedButUsable();

  await clickRowAction(collectionRow, 'Delete collection');
  await deleteConfirmed('collection');
  await expect(page.getByText(/^No collections yet\./)).toBeVisible();
});

test('switching workspace or deleting the collection lets go of the open saved request', async () => {
  const second = `Second ${run}`;
  const switcher = page.getByRole('banner').getByRole('combobox');
  const first = await switcher.inputValue();
  await goTo('Workspaces');
  await page.getByRole('button', { name: 'New workspace' }).click();
  const dialog = page.getByRole('dialog', { name: 'New workspace' });
  await dialog.getByLabel('Name').fill(second);
  await dialog.getByRole('button', { name: 'Create workspace' }).click();
  await expect(switcher.getByRole('option')).toHaveCount(2);
  await switcher.selectOption(first);

  await goTo('API Workspace');
  await page.getByLabel('URL').fill(failingUrl);
  const request = `Shared ${run}`;
  const { collectionButton, collectionRow, requestRow } = await saveInNewCollection(`Team ${run}`, request);
  await expect(savedBadge('Saved')).toBeVisible();
  await switcher.selectOption({ label: second });
  await expect(page.getByText(/^No collections yet\./)).toBeVisible();
  await expectUnsavedButUsable();

  await switcher.selectOption(first);
  await collectionButton.click();
  await requestRow.getByRole('button', { name: `GET ${request}` }).click();
  await expect(savedBadge('Saved')).toBeVisible();
  await clickRowAction(collectionRow, 'Delete collection'); // still open, with the request on screen
  await deleteConfirmed('collection');
  await expect(page.getByText(/^No collections yet\./)).toBeVisible();
  await expectUnsavedButUsable();

  await goTo('Workspaces');
  await switcher.selectOption({ label: second });
  await page.getByRole('button', { name: 'Delete', exact: true }).click();
  await page.getByRole('dialog', { name: 'Delete workspace?' }).getByRole('button', { name: 'Delete workspace' }).click();
  await expect(switcher.getByRole('option')).toHaveCount(1);
  await expect(switcher).toHaveValue(first);
});

// ---------------------------------------------------------------- Webhooks

const endpointName = `Orders ${run}`;
let receivePath = '';
let signingSecret = '';

/** The innermost box with both the endpoint's title and its details. */
const endpointCard = (name = endpointName) =>
  page.locator('main div').filter({ has: page.getByRole('heading', { name }) }).filter({ hasText: 'Receive URL' }).last();
async function deleteEndpoint(name: string) {
  await endpointCard(name).getByRole('button', { name: 'Delete' }).click();
  await deleteConfirmed('endpoint');
  await expect(page.getByRole('heading', { name })).toHaveCount(0);
}
const deliveryLog = () => page.locator('section', { has: page.getByRole('heading', { name: 'Delivery log' }) });

/** Posts an event the way another service would, signed with the given secret. */
function deliver(secret: string) {
  const body = JSON.stringify({ event: 'order.created', id: `ord_${run}` });
  const timestamp = Math.floor(Date.now() / 1000).toString();
  const signature = createHmac('sha256', secret).update(`${timestamp}.${body}`).digest('hex');
  return page.request.post(receivePath, {
    headers: {
      'Content-Type': 'application/json',
      'X-DevFlow-Timestamp': timestamp,
      'X-DevFlow-Signature': `v1=${signature}`,
      'X-DevFlow-Event': 'order.created',
    },
    data: body,
  });
}

/** Reads the one-time secret, closes the dialog, and checks it's really gone. */
async function readSecretOnce() {
  const dialog = page.getByRole('dialog', { name: 'Signing secret' });
  await expect(dialog.getByText('will not be shown again')).toBeVisible();
  const secret = await dialog.getByText(/^whsec_/).innerText();
  await checkLayout('webhook-secret');
  await dialog.getByRole('button', { name: "I've saved it" }).click();
  await expect(dialog).toBeHidden();
  expect(await page.content(), 'the secret must be gone from the page').not.toContain(secret);
  return secret;
}

test('the Webhooks page recovers from a server error and shows its empty state', async () => {
  expectFailures('503 GET /api/workspaces/:id/webhooks');
  const endpoints = '**/api/workspaces/*/webhooks';
  await page.route(endpoints, (route) => route.fulfill({ status: 503, json: { message: 'Service is restarting' } }));
  await goTo('Webhooks');
  const error = page.getByRole('alert').filter({ hasText: "Couldn't load this" });
  await expect(error).toContainText('Service is restarting');
  await page.unroute(endpoints);
  await error.getByRole('button', { name: 'Try again' }).click();

  await expect(page.getByText('No webhook endpoints')).toBeVisible();
  await expect(deliveryLog().getByText('No deliveries yet')).toBeVisible();
});

test('a webhook endpoint needs a unique name and shows its secret only once', async () => {
  expectFailures('409 POST /api/workspaces/:id/webhooks'); // the duplicate name
  await page.getByRole('button', { name: 'Create endpoint' }).click(); // from the empty state
  const dialog = page.getByRole('dialog', { name: 'New webhook endpoint' });
  const create = dialog.getByRole('button', { name: 'Create endpoint' });
  await expect(create).toBeDisabled();
  await dialog.getByLabel('Name').fill('   ');
  await expect(create).toBeDisabled();
  await dialog.getByLabel('Name').fill(endpointName);
  await dialog.getByLabel('Description (optional)').fill('Created by the browser tests.');
  await checkLayout('webhook-form');
  await create.click();
  signingSecret = await readSecretOnce();

  const card = endpointCard();
  await expect(card).toContainText('Created by the browser tests.');
  await expect(card.getByText('Enabled', { exact: true })).toBeVisible();
  // The server may know itself by another address than the one under test, so only the path is used.
  receivePath = new URL(await card.getByText(/\/api\/hooks\//).innerText()).pathname;

  await page.getByRole('button', { name: 'New endpoint' }).click();
  await dialog.getByLabel('Name').fill(endpointName);
  await create.click();
  await expect(toast('alert', 'A webhook endpoint with this name already exists')).toBeVisible();
  await dialog.getByRole('button', { name: 'Cancel' }).click();
  await expect(dialog).toBeHidden();
});

test('deliveries are verified and listed, and forged ones are rejected without storing their content', async () => {
  await endpointCard().getByRole('button', { name: 'Send test event' }).click();
  await expect(toast('status', 'Test event processed')).toBeVisible();
  const log = deliveryLog();
  await log.getByRole('button', { name: `${endpointName} · devflow.test` }).click();
  const detail = page.getByRole('dialog', { name: 'Webhook delivery' });
  await expect(detail.getByText('Signature valid')).toBeVisible();
  await expect(detail.getByText('Hello from DevFlow')).toBeVisible();
  await checkLayout('webhook-delivery');
  await page.keyboard.press('Escape');
  await expect(detail).toBeHidden();

  expect((await deliver(signingSecret)).status()).toBe(202);
  expect((await deliver('whsec_wrong')).status()).toBe(401);

  // Choosing a filter asks the server again, so there's no need to wait for the page's own refresh.
  const entries = log.getByRole('row').filter({ hasText: endpointName });
  await log.getByLabel('Filter by status').selectOption('PROCESSED');
  await expect(entries).toHaveCount(2);
  await expect(entries.filter({ hasText: 'order.created' })).toHaveCount(1);
  await log.getByLabel('Filter by status').selectOption('FAILED');
  await expect(log.getByText('No deliveries yet')).toBeVisible();
  await log.getByLabel('Filter by status').selectOption('REJECTED');
  await expect(entries).toHaveCount(1);
  await checkLayout('webhooks-with-deliveries');

  await entries.getByRole('button').click();
  await expect(detail.getByText('Signature invalid')).toBeVisible();
  await expect(detail.getByText('Rejected deliveries are not stored')).toBeVisible();
  await expect(detail.getByText(`ord_${run}`)).toHaveCount(0);
  await page.keyboard.press('Escape');
  await log.getByLabel('Filter by status').selectOption('');
});

test('a webhook endpoint can be switched off and on, get a new secret, and be deleted', async () => {
  const card = endpointCard();
  await card.getByRole('button', { name: 'Disable' }).click();
  await expect(card.getByText('Disabled', { exact: true })).toBeVisible();
  await expect(card.getByRole('button', { name: 'Send test event' })).toBeDisabled();
  expect((await deliver(signingSecret)).status()).toBe(404);
  await card.getByRole('button', { name: 'Enable' }).click();
  await expect(card.getByText('Enabled', { exact: true })).toBeVisible();

  await card.getByRole('button', { name: 'Rotate secret' }).click();
  await page.getByRole('dialog', { name: 'Rotate signing secret?' }).getByRole('button', { name: 'Rotate secret' }).click();
  const newSecret = await readSecretOnce();
  expect((await deliver(signingSecret)).status(), 'the old secret must stop working').toBe(401);
  // The new secret is accepted, and the event is recognised as the one already received.
  expect(await (await deliver(newSecret)).json()).toMatchObject({ status: 'duplicate' });

  // Delete the endpoint that the delivery log is filtered by: the log must show the other endpoint's deliveries again.
  const otherName = `Payments ${run}`;
  await page.getByRole('button', { name: 'New endpoint' }).click();
  const dialog = page.getByRole('dialog', { name: 'New webhook endpoint' });
  await dialog.getByLabel('Name').fill(otherName);
  await dialog.getByRole('button', { name: 'Create endpoint' }).click();
  await readSecretOnce();
  await endpointCard(otherName).getByRole('button', { name: 'Send test event' }).click();
  const log = deliveryLog();
  const otherDelivery = log.getByRole('button', { name: `${otherName} · devflow.test` });
  await expect(otherDelivery).toBeVisible();
  await log.getByLabel('Filter by endpoint').selectOption({ label: endpointName });
  await expect(otherDelivery).toHaveCount(0);
  await deleteEndpoint(endpointName);
  await expect(otherDelivery).toBeVisible();
  await expect(log.getByRole('button', { name: endpointName })).toHaveCount(0); // its history went with it
  expect((await deliver(newSecret)).status()).toBe(404);

  await deleteEndpoint(otherName);
  await expect(page.getByText('No webhook endpoints')).toBeVisible();
  await expect(log.getByText('No deliveries yet')).toBeVisible();
});

// ---------------------------------------------------------------- GitHub (sample data only)

const DEMO_OFF = 'the server runs with DEVFLOW_GITHUB_DEMO_MODE=false';
let demoMode = false;

const repositoryRow = (name: string) => page.getByRole('listitem').filter({ has: page.getByRole('button', { name, exact: true }) });

test('GitHub starts disconnected, offers the ways to connect, and reports a failed sign-in', async () => {
  // Where GitHub sends the browser back to when the user refuses access.
  await page.goto('/github?status=error&message=GitHub+access+was+denied');
  const denied = toast('alert', 'GitHub access was denied');
  await expect(denied).toBeVisible();
  await denied.getByRole('button', { name: 'Dismiss notification' }).click(); // on a phone it covers the buttons below
  await expect(page).toHaveURL(/\/github$/);

  await expect(page.getByRole('heading', { name: 'Sign in with GitHub' })).toBeVisible();
  await expect(page.getByText('Not configured').or(page.getByRole('button', { name: 'Connect with GitHub' }))).toBeVisible();
  const connect = page.getByRole('button', { name: 'Connect with token' });
  await expect(connect).toBeDisabled();
  await page.getByLabel('Token').fill('not-a-real-token'); // never submitted: that would call the real GitHub
  await expect(page.getByLabel('Token')).toHaveAttribute('type', 'password');
  await expect(connect).toBeEnabled();
  await page.getByLabel('Token').fill('');
  await expect(connect).toBeDisabled();

  const useDemo = page.getByRole('button', { name: 'Use demo data' });
  await expect(useDemo.or(page.getByText('Demo mode is disabled on this server'))).toBeVisible();
  demoMode = await useDemo.isVisible();
});

test('GitHub demo mode is clearly labelled and repositories can be found and added', async () => {
  test.skip(!demoMode, DEMO_OFF);
  await page.getByRole('button', { name: 'Use demo data' }).click();
  await expect(page.getByText('Connected as @devflow-demo')).toBeVisible();
  await expect(page.getByText('Everything on this page is sample data, not a real GitHub account.')).toBeVisible();
  await expect(page.getByText('No repositories selected')).toBeVisible();

  await page.getByRole('button', { name: 'Add', exact: true }).click();
  const dialog = page.getByRole('dialog', { name: 'Add repositories' });
  await expect(dialog.getByRole('listitem')).toHaveCount(3);
  await checkLayout('github-add-repositories');
  await dialog.getByLabel('Filter repositories').fill('no-such-repository');
  await expect(dialog.getByText('No repositories found.')).toBeVisible();
  for (const name of ['payments-api', 'infra']) {
    await dialog.getByLabel('Filter repositories').fill(name);
    await expect(dialog.getByRole('listitem')).toHaveCount(1);
    await dialog.getByRole('button', { name: 'Add' }).click();
    await expect(dialog.getByRole('listitem').getByText('Added', { exact: true })).toBeVisible();
  }
  await dialog.getByRole('button', { name: 'Done' }).click();
  await expect(repositoryRow('devflow-demo/payments-api')).toBeVisible();
  await expect(repositoryRow('Private devflow-demo/infra')).toBeVisible();
});

test('a repository shows its pull requests, issues, commits and branches, and recovers when GitHub is down', async () => {
  test.skip(!demoMode, DEMO_OFF);
  await repositoryRow('devflow-demo/payments-api').getByRole('button', { name: 'devflow-demo/payments-api', exact: true }).click();
  await expect(page.getByRole('link', { name: 'devflow-demo/payments-api' })).toBeVisible();
  const entry = (text: string) => page.getByRole('listitem').filter({ hasText: text });

  await expect(entry('#42 Add idempotency keys to payment creation')).toContainText('feature/idempotency-keys → main');
  await expect(entry('#41 Fix timeout handling for slow upstreams').getByText('draft', { exact: true })).toBeVisible();
  await checkLayout('github-pull-requests');

  // Open, closed and all, like on GitHub: a merged pull request counts as closed.
  const show = (state: 'open' | 'closed' | 'all') => page.getByRole('button', { name: state, exact: true }).click();
  await expect(entry('#38')).toHaveCount(0);
  await show('closed');
  await expect(entry('#38 Return 409 on duplicate charge').getByText('merged', { exact: true })).toBeVisible();
  await expect(entry('#42')).toHaveCount(0);
  await show('all');
  await expect(entry('#42')).toBeVisible();
  await expect(entry('#38')).toBeVisible();

  await page.getByRole('tab', { name: 'Issues' }).click();
  await expect(entry('#17 Duplicate charges when client retries')).toBeVisible();
  await show('closed');
  await expect(page.getByText('Nothing here.')).toBeVisible();
  await show('open');
  await expect(entry('#17')).toBeVisible();

  await page.getByRole('tab', { name: 'Branches' }).click();
  await expect(entry('feature/idempotency-keys')).toBeVisible();
  await expect(entry('main').getByText('protected', { exact: true })).toBeVisible();

  expectFailures('502 GET /api/workspaces/:id/github/repositories/:id/commits');
  const commits = '**/github/repositories/*/commits';
  await page.route(commits, (route) => route.fulfill({ status: 502, json: { message: 'GitHub is not reachable' } }));
  await page.getByRole('tab', { name: 'Commits' }).click();
  const error = page.getByRole('alert').filter({ hasText: "Couldn't load this" });
  await expect(error).toContainText('GitHub is not reachable');
  await page.unroute(commits);
  await error.getByRole('button', { name: 'Try again' }).click();
  await expect(entry('Add idempotency key validation to POST /payments')).toContainText('a1b2c3d');
});

test('a repository can be removed and added again, and GitHub disconnected', async () => {
  test.skip(!demoMode, DEMO_OFF);
  const infra = repositoryRow('Private devflow-demo/infra'); // first in the list, but not the one on screen
  const addButton = page.getByRole('button', { name: 'Add', exact: true });
  if (isMobile()) {
    await clickRowAction(infra, 'Remove devflow-demo/infra');
  } else {
    const remove = infra.getByRole('button', { name: 'Remove devflow-demo/infra' });
    await page.mouse.move(0, 0);
    await expect.poll(() => opacityOf(remove)).toBe(0);
    await addButton.focus();
    await page.keyboard.press('Tab');
    await page.keyboard.press('Tab');
    await expect(remove).toBeFocused();
    expect(await opacityOf(remove), 'the focused button can be seen').toBe(1);
    await page.keyboard.press('Enter');
  }
  await expect(infra).toHaveCount(0);
  await expect(page.getByRole('link', { name: 'devflow-demo/payments-api' })).toBeVisible();

  await addButton.click();
  const dialog = page.getByRole('dialog', { name: 'Add repositories' });
  await dialog.getByRole('listitem').filter({ hasText: 'devflow-demo/infra' }).getByRole('button', { name: 'Add' }).click();
  await dialog.getByRole('button', { name: 'Done' }).click();
  await expect(infra).toBeVisible();
  await infra.getByRole('button', { name: 'Private devflow-demo/infra', exact: true }).click();
  await expect(page.getByRole('link', { name: 'devflow-demo/infra' })).toBeVisible();
  await clickRowAction(infra, 'Remove devflow-demo/infra'); // now the one on screen
  await expect(page.getByRole('link', { name: 'devflow-demo/payments-api' })).toBeVisible();

  await page.getByRole('button', { name: 'Disconnect' }).click();
  await page.getByRole('dialog', { name: 'Disconnect GitHub?' }).getByRole('button', { name: 'Disconnect' }).click();
  await expect(page.getByRole('button', { name: 'Use demo data' })).toBeVisible();
  await expect(page.getByText('Connected as @devflow-demo')).toHaveCount(0);
});

// ---------------------------------------------------------------- session + look of every page

test('signing out ends the session and signing back in restores it', async () => {
  expectFailures('401 POST /api/auth/refresh', '401 POST /api/auth/login'); // signed out, then the wrong password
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
      await checkLayout(`${scheme}-${slug}`);
    }
  });
}
