import { lazy, Suspense, type ComponentType } from 'react';
import { Outlet, useLocation } from 'react-router';
import { CircleAlert } from 'lucide-react';
import { Button, EmptyState, Spinner } from './ui';

/** Shown in place of a page whose code couldn't be downloaded. The browser remembers the failure, so only a reload retries it. */
function PageLoadError() {
  return (
    <div role="alert">
      <EmptyState
        icon={<CircleAlert className="size-8 text-critical" aria-hidden />}
        title="Couldn't load this page"
        description="Your connection may have dropped, or DevFlow was updated since you opened it."
        action={<Button onClick={() => window.location.reload()}>Reload</Button>}
      />
    </div>
  );
}

/**
 * A page whose code is downloaded the first time it is opened. Only download failures are handled
 * here; errors thrown while a page renders still reach the router as before.
 */
export function lazyPage(load: () => Promise<ComponentType>) {
  return lazy(() =>
    load().then(
      (page) => ({ default: page }),
      (error: unknown) => {
        console.error('Could not load page', error);
        return { default: PageLoadError };
      },
    ),
  );
}

/**
 * An <Outlet> for lazy pages. The key gives every page its own Suspense boundary: the router navigates
 * in a transition, and with a shared boundary React would keep the old page up, with no sign that the
 * click worked, until the new page's code arrived.
 */
export function PageOutlet() {
  const { pathname } = useLocation();
  return (
    <Suspense key={pathname} fallback={<Spinner />}>
      <Outlet />
    </Suspense>
  );
}
