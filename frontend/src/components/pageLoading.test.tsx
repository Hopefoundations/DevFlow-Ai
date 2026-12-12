import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createMemoryRouter, Link, RouterProvider } from 'react-router';
import type { ComponentType } from 'react';
import { lazyPage, PageOutlet } from './pageLoading';

/** A layout with a link to /next, whose page arrives only when the test says so. */
function renderApp(initialPath: string) {
  let arrive!: (page: ComponentType) => void;
  let fail!: (error: Error) => void;
  const Next = lazyPage(() => new Promise<ComponentType>((resolve, reject) => { arrive = resolve; fail = reject; }));
  const router = createMemoryRouter(
    [
      {
        element: <><Link to="/next">Go</Link><PageOutlet /></>,
        children: [
          { path: '/', element: <p>First page</p> },
          { path: '/next', element: <Next /> },
        ],
      },
    ],
    { initialEntries: [initialPath] },
  );
  render(<RouterProvider router={router} />);
  return { arrive: (page: ComponentType) => arrive(page), fail: (error: Error) => fail(error) };
}

describe('lazy pages', () => {
  it('show the loading state, then the page, when opened by a deep link', async () => {
    const page = renderApp('/next');
    expect(await screen.findByRole('status')).toHaveTextContent('Loading…');
    expect(screen.getByRole('link', { name: 'Go' })).toBeInTheDocument(); // the layout stays up
    page.arrive(() => <p>Next page</p>);
    expect(await screen.findByText('Next page')).toBeInTheDocument();
    expect(screen.queryByRole('status')).toBeNull();
  });

  it('replace the previous page with the loading state as soon as a link is clicked', async () => {
    const page = renderApp('/');
    await userEvent.click(screen.getByRole('link', { name: 'Go' }));
    expect(await screen.findByRole('status')).toBeInTheDocument();
    expect(screen.queryByText('First page')).toBeNull();
    page.arrive(() => <p>Next page</p>);
    expect(await screen.findByText('Next page')).toBeInTheDocument();
  });

  it('offer a reload inside the layout when the page cannot be downloaded', async () => {
    const log = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    const page = renderApp('/next');
    await screen.findByRole('status');
    page.fail(new TypeError('Failed to fetch dynamically imported module'));
    expect(await screen.findByRole('alert')).toHaveTextContent("Couldn't load this page");
    expect(screen.getByRole('button', { name: 'Reload' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Go' })).toBeInTheDocument();
    expect(log).toHaveBeenCalledWith('Could not load page', expect.any(TypeError));
    log.mockRestore();
  });
});
