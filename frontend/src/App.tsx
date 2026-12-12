import { createBrowserRouter, Navigate, Outlet, RouterProvider, useLocation } from 'react-router';
import { useAuth } from './auth/AuthProvider';
import { WorkspaceProvider } from './workspace/WorkspaceProvider';
import { Layout } from './components/Layout';
import { lazyPage, PageOutlet } from './components/pageLoading';
import { Spinner } from './components/ui';
import { NotFoundPage } from './pages/NotFoundPage';

// Each page is its own file, downloaded when first opened. Login and register share one. To keep it that
// way, pages must not import from each other: shared pieces belong in components/.
const LoginPage = lazyPage(() => import('./pages/AuthPages').then((m) => m.LoginPage));
const RegisterPage = lazyPage(() => import('./pages/AuthPages').then((m) => m.RegisterPage));
const DashboardPage = lazyPage(() => import('./pages/DashboardPage').then((m) => m.DashboardPage));
const WorkspacesPage = lazyPage(() => import('./pages/WorkspacesPage').then((m) => m.WorkspacesPage));
const ProjectsPage = lazyPage(() => import('./pages/ProjectsPage').then((m) => m.ProjectsPage));
const TasksPage = lazyPage(() => import('./pages/TasksPage').then((m) => m.TasksPage));
const ApiWorkspacePage = lazyPage(() => import('./pages/ApiWorkspacePage').then((m) => m.ApiWorkspacePage));
const MonitoringPage = lazyPage(() => import('./pages/MonitoringPage').then((m) => m.MonitoringPage));
const WebhooksPage = lazyPage(() => import('./pages/WebhooksPage').then((m) => m.WebhooksPage));
const GithubPage = lazyPage(() => import('./pages/GithubPage').then((m) => m.GithubPage));
const AiAssistantPage = lazyPage(() => import('./pages/AiAssistantPage').then((m) => m.AiAssistantPage));
const SettingsPage = lazyPage(() => import('./pages/SettingsPage').then((m) => m.SettingsPage));

function RequireAuth() {
  const { status } = useAuth();
  const location = useLocation();
  if (status === 'loading') return <Spinner label="Restoring your session…" />;
  if (status === 'anonymous') return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  return (
    <WorkspaceProvider>
      <Outlet />
    </WorkspaceProvider>
  );
}

/**
 * Login and register pages. As soon as the user is signed in this sends them on, to the page they
 * originally asked for (set by RequireAuth) or the dashboard. It is the only post-login redirect, so
 * there is no race between competing navigations.
 */
function AnonymousOnly() {
  const { status } = useAuth();
  const location = useLocation();
  if (status === 'loading') return <Spinner label="Loading…" />;
  if (status === 'authenticated') {
    const from = (location.state as { from?: string } | null)?.from;
    return <Navigate to={from?.startsWith('/') && !from.startsWith('//') ? from : '/'} replace />;
  }
  return <PageOutlet />;
}

const router = createBrowserRouter([
  {
    element: <AnonymousOnly />,
    children: [
      { path: '/login', element: <LoginPage /> },
      { path: '/register', element: <RegisterPage /> },
    ],
  },
  {
    element: <RequireAuth />,
    children: [
      {
        element: <Layout />,
        children: [
          { index: true, element: <DashboardPage /> },
          { path: 'workspaces', element: <WorkspacesPage /> },
          { path: 'projects', element: <ProjectsPage /> },
          { path: 'tasks', element: <TasksPage /> },
          { path: 'api-workspace', element: <ApiWorkspacePage /> },
          { path: 'monitoring', element: <MonitoringPage /> },
          { path: 'webhooks', element: <WebhooksPage /> },
          { path: 'github', element: <GithubPage /> },
          { path: 'ai', element: <AiAssistantPage /> },
          { path: 'settings', element: <SettingsPage /> },
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
  },
]);

export function App() {
  return <RouterProvider router={router} />;
}
