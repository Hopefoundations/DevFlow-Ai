import { beforeEach, describe, expect, it } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderPage } from '../test/renderPage';
import { GithubPage } from './GithubPage';

const user = userEvent.setup();
const ALL = ['demo/api', 'demo/infra', 'demo/web'];

/** A tiny in-memory server. A repository's id is its name with "/" replaced by "-". */
let db: { connected: boolean; repos: string[] };
const toRepo = (fullName: string) => ({ id: fullName.replace('/', '-'), fullName, htmlUrl: `https://github.com/${fullName}`, stars: 0, privateRepo: false });

function respond(call: string, body: unknown): unknown {
  const [method, path] = call.split(' ');
  if (path === '/github/config') return { oauthConfigured: false, demoModeEnabled: true, callbackUrl: 'http://localhost/callback' };
  const [, , , , resource, id, tab, state] = path.split(/[/?]/);
  if (resource === 'connection') {
    if (method === 'DELETE') db = { connected: false, repos: [] };
    return { connected: db.connected, demo: true, githubLogin: 'demo', type: 'DEMO', status: 'ACTIVE' };
  }
  if (resource === 'connect-demo') return (db.connected = true);
  if (resource === 'available-repositories') return ALL.map((r, i) => ({ ...toRepo(r), githubRepoId: i, selected: db.repos.includes(r) }));
  if (resource === 'repositories') {
    if (method === 'POST') db.repos = [...db.repos, (body as { fullName: string }).fullName].sort();
    if (!id) return db.repos.map(toRepo);
    const repo = db.repos.find((r) => toRepo(r).id === id);
    if (!repo) return undefined;
    if (method === 'DELETE') db.repos = db.repos.filter((r) => r !== repo);
    if (tab === 'commits') return [{ sha: `sha-${id}`, message: `Commit in ${repo}` }];
    if (tab === 'pulls') return state === 'state=closed' ? [] : [{ number: 1, title: `Pull in ${repo}`, state: 'open' }];
    return [];
  }
  return undefined;
}

beforeEach(() => {
  db = { connected: true, repos: ['demo/api', 'demo/infra'] };
});

describe('GitHub page', () => {
  it('shows another repository after one was removed, without asking for the removed one again', async () => {
    const requests = renderPage(<GithubPage />, respond);
    await user.click(await screen.findByRole('button', { name: 'demo/infra' }));
    await user.click(screen.getByRole('tab', { name: 'Commits' }));
    await screen.findByText('Commit in demo/infra');

    // "demo/api" is first in the list, so it's what the page falls back to; remove it, then the one on screen.
    await user.click(screen.getByRole('button', { name: 'Remove demo/api' }));
    await waitFor(() => expect(screen.queryByRole('button', { name: 'demo/api' })).not.toBeInTheDocument());
    expect(screen.getByText('Commit in demo/infra')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Remove demo/infra' }));
    expect(await screen.findByText('No repositories selected')).toBeInTheDocument();

    expect(requests.filter((r) => r.status === 404), 'requests for removed repositories').toEqual([]);
  });

  it('lets a removed repository be added again straight away', async () => {
    renderPage(<GithubPage />, respond);
    const row = async () => {
      await user.click(await screen.findByRole('button', { name: 'Add' }));
      const dialog = screen.getByRole('dialog', { name: 'Add repositories' });
      return within((await within(dialog).findByText('demo/api')).closest('li')!);
    };
    expect((await row()).getByText('Added')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Done' }));
    await user.click(screen.getByRole('button', { name: 'Remove demo/api' }));
    await waitFor(() => expect(screen.queryByRole('button', { name: 'demo/api' })).not.toBeInTheDocument());

    expect(await (await row()).findByRole('button', { name: 'Add' })).toBeInTheDocument();
  });

  it('disconnects without failed requests, and a new connection starts empty', async () => {
    const requests = renderPage(<GithubPage />, respond);
    await screen.findByText('#1 Pull in demo/api');
    await user.click(screen.getByRole('button', { name: 'Disconnect' }));
    await user.click(within(screen.getByRole('dialog', { name: 'Disconnect GitHub?' })).getByRole('button', { name: 'Disconnect' }));
    await user.click(await screen.findByRole('button', { name: 'Use demo data' }));

    expect(await screen.findByText('No repositories selected')).toBeInTheDocument();
    expect(requests.filter((r) => r.status === 404)).toEqual([]);
  });

  it('asks for the chosen state and says when there is nothing', async () => {
    renderPage(<GithubPage />, respond);
    await screen.findByText('#1 Pull in demo/api');
    await user.click(screen.getByRole('button', { name: 'closed' }));
    expect(await screen.findByText('Nothing here.')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'all' }));
    expect(await screen.findByText('#1 Pull in demo/api')).toBeInTheDocument();
  });
});
