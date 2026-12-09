import { createBrowserRouter, Navigate, Outlet, RouterProvider, useLocation } from 'react-router';
import { useAuth } from './auth/AuthProvider';
import { WorkspaceProvider } from './workspace/WorkspaceProvider';
import { Layout } from './components/Layout';
import { Spinner } from './components/ui';
import { LoginPage, RegisterPage } from './pages/AuthPages';
import { DashboardPage } from './pages/DashboardPage';
import { WorkspacesPage } from './pages/WorkspacesPage';
import { ProjectsPage } from './pages/ProjectsPage';
import { TasksPage } from './pages/TasksPage';
import { ApiWorkspacePage } from './pages/ApiWorkspacePage';
import { MonitoringPage } from './pages/MonitoringPage';
import { WebhooksPage } from './pages/WebhooksPage';
import { GithubPage } from './pages/GithubPage';
import { AiAssistantPage } from './pages/AiAssistantPage';
import { SettingsPage } from './pages/SettingsPage';
import { NotFoundPage } from './pages/NotFoundPage';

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
  return <Outlet />;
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
