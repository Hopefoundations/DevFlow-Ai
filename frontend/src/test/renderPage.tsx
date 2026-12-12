import type { ReactNode } from 'react';
import { afterEach } from 'vitest';
import { AxiosError } from 'axios';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { api } from '../lib/api';
import { ToastProvider } from '../components/toast';
import { useWorkspace, WorkspaceProvider } from '../workspace/WorkspaceProvider';

const originalAdapter = api.defaults.adapter;
afterEach(() => {
  api.defaults.adapter = originalAdapter;
});

function WhenReady({ children }: { children: ReactNode }) {
  const { current, select } = useWorkspace();
  if (!current) return null;
  return (
    <>
      <button onClick={() => select('ws2')}>Switch workspace</button>
      {children}
    </>
  );
}

/**
 * Renders a page for the owner of workspaces "ws1" (selected) and "ws2", using the app's real cache settings.
 * `respond` plays the server: it gets e.g. "DELETE /workspaces/ws1/webhooks/w1" and the request body, and
 * returns the response data, or undefined for "404 Not Found". Returns the list of requests, as they happen.
 */
export function renderPage(page: ReactNode, respond: (request: string, body: unknown) => unknown) {
  const requests: { request: string; body: unknown; status: number }[] = [];
  api.defaults.adapter = async (config) => {
    const request = `${config.method!.toUpperCase()} ${config.url}`;
    const body: unknown = config.data ? JSON.parse(config.data as string) : undefined;
    const data = request === 'GET /workspaces' ? ['ws1', 'ws2'].map((id) => ({ id, name: id, myRole: 'OWNER' })) : respond(request, body);
    const status = data === undefined ? 404 : 200;
    requests.push({ request, body, status });
    await new Promise((resolve) => setTimeout(resolve, 5)); // like a real server, answer only after the page has re-rendered
    const response = { data: structuredClone(data), status, statusText: '', headers: {}, config };
    if (status === 404) throw new AxiosError('Not found', 'ERR_BAD_REQUEST', config, null, response);
    return response;
  };
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { staleTime: 15_000, retry: false } } })}>
      <ToastProvider>
        <MemoryRouter>
          <WorkspaceProvider>
            <WhenReady>{page}</WhenReady>
          </WorkspaceProvider>
        </MemoryRouter>
      </ToastProvider>
    </QueryClientProvider>,
  );
  return requests;
}
