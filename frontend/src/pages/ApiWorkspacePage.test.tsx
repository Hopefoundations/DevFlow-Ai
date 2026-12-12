import { beforeEach, describe, expect, it } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderPage } from '../test/renderPage';
import { ApiWorkspacePage } from './ApiWorkspacePage';

const user = userEvent.setup();
const request = (id: string, folderId?: string) => ({
  id, collectionId: 'c1', folderId, name: `Request ${id}`, method: 'GET', url: `https://example.com/${id}`, headers: [], queryParams: [], bodyType: 'NONE',
});

/** A tiny in-memory server with one collection: r1 at the top, r2 inside folder "Outer" > "Inner". */
let db: { collections: string[]; folders: { id: string; parentFolderId?: string; name: string }[]; requests: ReturnType<typeof request>[]; environments: string[] };

function respond(call: string, body: unknown): unknown {
  const [method, path] = call.split(' ');
  const [, , ws, resource, id, sub, subId] = path.split(/[/?]/);
  if (ws !== 'ws1') return method === 'GET' ? [] : undefined;
  if (resource === 'api-environments') {
    if (method === 'DELETE') db.environments = db.environments.filter((e) => e !== id);
    return db.environments.map((e) => ({ id: e, name: `Env ${e}`, variables: [] }));
  }
  if (resource === 'api-execute') {
    const { requestId, environmentId } = body as { requestId?: string; environmentId?: string };
    if (requestId && !db.requests.some((r) => r.id === requestId)) return undefined;
    if (environmentId && !db.environments.includes(environmentId)) return undefined;
    return { logId: 'log', success: true, statusCode: 200, durationMs: 1, sizeBytes: 0, headers: [], bodyIsBinary: false, truncated: false, unresolvedVariables: [] };
  }
  if (resource === 'api-collections') {
    if (!id) return db.collections.map((c) => ({ id: c, name: `Collection ${c}`, requestCount: db.requests.length }));
    if (!db.collections.includes(id)) return undefined;
    if (method === 'DELETE' && !sub) Object.assign(db, { collections: [], folders: [], requests: [] });
    if (method === 'DELETE' && sub === 'requests') db.requests = db.requests.filter((r) => r.id !== subId);
    if (method === 'DELETE' && sub === 'folders') Object.assign(db, { folders: [], requests: db.requests.filter((r) => !r.folderId) });
    return { id, name: `Collection ${id}`, folders: db.folders, requests: db.requests };
  }
  return undefined;
}

beforeEach(() => {
  db = {
    collections: ['c1'],
    folders: [{ id: 'f1', name: 'Outer' }, { id: 'f2', parentFolderId: 'f1', name: 'Inner' }],
    requests: [request('r1'), request('r2', 'f2')],
    environments: ['e1', 'e2'],
  };
});

async function openRequest(id: string) {
  await user.click(await screen.findByRole('button', { name: /^Collection c1/ }));
  await user.click(await screen.findByRole('button', { name: new RegExp(`^GET ?Request ${id}$`) }));
  expect(screen.getByLabelText('URL')).toHaveValue(`https://example.com/${id}`);
  expect(screen.getByText('Saved')).toBeInTheDocument();
}

async function remove(button: string, title: string) {
  await user.click(screen.getByRole('button', { name: button }));
  await user.click(within(screen.getByRole('dialog', { name: title })).getByRole('button', { name: 'Delete' }));
  await waitFor(() => expect(screen.queryByRole('dialog', { name: title })).not.toBeInTheDocument());
}

const send = () => user.click(screen.getByRole('button', { name: 'Send' }));

describe('API Workspace after something was deleted', () => {
  it.each([
    ['request', 'r1', 'Delete Request r1', 'Delete request?'],
    ['folder around it', 'r2', 'Delete folder Outer', 'Delete folder?'],
    ['collection', 'r1', 'Delete collection', 'Delete collection?'],
  ])('keeps the open request as an unsaved one when its %s is deleted', async (_, open, button, title) => {
    const requests = renderPage(<ApiWorkspacePage />, respond);
    await openRequest(open);
    await remove(button, title);

    expect(await screen.findByText('Unsaved')).toBeInTheDocument();
    expect(screen.getByLabelText('URL')).toHaveValue(`https://example.com/${open}`);
    await send();
    expect(await screen.findByText(/^200/)).toBeInTheDocument();
    expect(requests.filter((r) => r.status === 404), 'requests for deleted things').toEqual([]);
  });

  it('leaves the open request alone when something else is deleted', async () => {
    const requests = renderPage(<ApiWorkspacePage />, respond);
    await openRequest('r1');
    await remove('Delete folder Outer', 'Delete folder?');
    await waitFor(() => expect(screen.queryByText('Outer')).not.toBeInTheDocument());

    expect(screen.getByText('Saved')).toBeInTheDocument();
    await send();
    expect(await screen.findByText(/^200/)).toBeInTheDocument();
    expect(requests.find((r) => r.request.endsWith('/api-execute'))!.body).toMatchObject({ requestId: 'r1' });
  });

  it('uses the chosen environment, and none after it was deleted', async () => {
    const requests = renderPage(<ApiWorkspacePage />, respond);
    const usedEnvironments = () => requests.filter((r) => r.request.endsWith('/api-execute')).map((r) => (r.body as { environmentId?: string }).environmentId);
    const select = screen.findByRole('combobox', { name: 'Environment' });
    await screen.findByRole('option', { name: 'Env e1' });
    await user.type(screen.getByLabelText('URL'), 'https://example.com');
    await user.selectOptions(await select, 'Env e2');
    await send();
    await user.selectOptions(await select, 'Env e1');
    await send();
    await waitFor(() => expect(usedEnvironments()).toEqual(['e2', 'e1']));

    await user.click(screen.getByRole('button', { name: 'Environments' }));
    await user.click(within(screen.getByRole('dialog', { name: 'Environments' })).getByRole('button', { name: 'Env e1' }));
    await remove('Delete', 'Delete environment?');
    await waitFor(() => expect(screen.queryByRole('option', { name: 'Env e1' })).not.toBeInTheDocument());
    expect(await select).toHaveValue('');
    await user.click(screen.getByRole('button', { name: 'Close' }));
    await send();
    await waitFor(() => expect(usedEnvironments()).toEqual(['e2', 'e1', undefined]));
    expect(requests.filter((r) => r.status === 404)).toEqual([]);
  });

  it("keeps the text but not the saved request's id when switching to another workspace", async () => {
    const requests = renderPage(<ApiWorkspacePage />, respond);
    await openRequest('r1');
    await user.click(screen.getByRole('button', { name: 'Switch workspace' }));

    expect(await screen.findByText('Unsaved')).toBeInTheDocument();
    expect(screen.getByLabelText('URL')).toHaveValue('https://example.com/r1');
    await send();
    await waitFor(() => expect(requests.at(-1)!.request).toContain('/workspaces/ws2/'));
    expect(requests.find((r) => r.request === 'POST /workspaces/ws2/api-execute')!.body).not.toHaveProperty('requestId');
  });
});
