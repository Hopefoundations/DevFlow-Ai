import { useState } from 'react';
import { NavLink, useLocation } from 'react-router';
import {
  Activity,
  Building2,
  FolderKanban,
  GitBranch,
  LayoutDashboard,
  LogOut,
  Menu,
  Monitor,
  Moon,
  Send,
  Settings,
  Sparkles,
  SquareKanban,
  Sun,
  Webhook,
  X,
} from 'lucide-react';
import { useAuth } from '../auth/AuthProvider';
import { useWorkspace } from '../workspace/WorkspaceProvider';
import { useTheme, type ThemePreference } from '../lib/theme';
import { cx, ErrorState, Spinner } from './ui';
import { CreateWorkspaceCard } from './CreateWorkspaceCard';
import { PageOutlet } from './pageLoading';

const NAV = [
  { to: '/', label: 'Dashboard', icon: LayoutDashboard, end: true },
  { to: '/workspaces', label: 'Workspaces', icon: Building2 },
  { to: '/projects', label: 'Projects', icon: FolderKanban },
  { to: '/tasks', label: 'Tasks', icon: SquareKanban },
  { to: '/api-workspace', label: 'API Workspace', icon: Send },
  { to: '/monitoring', label: 'API Monitoring', icon: Activity },
  { to: '/webhooks', label: 'Webhooks', icon: Webhook },
  { to: '/github', label: 'GitHub', icon: GitBranch },
  { to: '/ai', label: 'AI Assistant', icon: Sparkles },
  { to: '/settings', label: 'Settings', icon: Settings },
];

const THEME_NEXT: Record<ThemePreference, ThemePreference> = { light: 'dark', dark: 'system', system: 'light' };
const THEME_ICON = { light: Sun, dark: Moon, system: Monitor };

function ThemeToggle() {
  const { preference, setPreference } = useTheme();
  const Icon = THEME_ICON[preference];
  return (
    <button
      onClick={() => setPreference(THEME_NEXT[preference])}
      className="rounded-md p-2 text-ink-2 hover:bg-surface-2 hover:text-ink"
      title={`Theme: ${preference} (click to change)`}
      aria-label={`Theme: ${preference}. Switch to ${THEME_NEXT[preference]}`}
    >
      <Icon className="size-4" />
    </button>
  );
}

function Sidebar({ onNavigate }: { onNavigate?: () => void }) {
  return (
    <nav className="flex h-full flex-col gap-1 p-3" aria-label="Main">
      <div className="mb-4 flex items-center gap-2 px-2 pt-1">
        <img src="/favicon.svg" alt="" className="size-7" />
        <span className="font-semibold tracking-tight">DevFlow AI</span>
      </div>
      {NAV.map(({ to, label, icon: Icon, end }) => (
        <NavLink
          key={to}
          to={to}
          end={end}
          onClick={onNavigate}
          className={({ isActive }) =>
            cx(
              'flex items-center gap-3 rounded-md px-3 py-2 text-sm transition',
              isActive ? 'bg-accent/12 font-medium text-accent-ink' : 'text-ink-2 hover:bg-surface-2 hover:text-ink',
            )
          }
        >
          <Icon className="size-4 shrink-0" aria-hidden />
          {label}
        </NavLink>
      ))}
    </nav>
  );
}

export function Layout() {
  const { user, logout } = useAuth();
  const { workspaces, current, select, isLoading, error } = useWorkspace();
  const [mobileOpen, setMobileOpen] = useState(false);
  const location = useLocation();

  let content;
  if (isLoading) content = <Spinner label="Loading workspaces…" />;
  else if (error) content = <ErrorState error={error} />;
  else if (!current && location.pathname !== '/settings') {
    content = (
      <div className="mx-auto max-w-lg pt-12">
        <CreateWorkspaceCard title="Create your first workspace" />
      </div>
    );
  } else content = <PageOutlet />;

  return (
    <div className="flex h-full">
      <aside className="hidden w-60 shrink-0 border-r border-line bg-surface md:block">
        <Sidebar />
      </aside>

      {mobileOpen && (
        <div className="fixed inset-0 z-50 md:hidden">
          <div className="absolute inset-0 bg-black/50" onClick={() => setMobileOpen(false)} />
          <aside className="absolute inset-y-0 left-0 w-64 border-r border-line bg-surface">
            <button className="absolute top-3 right-3 p-1 text-ink-2" onClick={() => setMobileOpen(false)} aria-label="Close menu">
              <X className="size-5" />
            </button>
            <Sidebar onNavigate={() => setMobileOpen(false)} />
          </aside>
        </div>
      )}

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex h-14 shrink-0 items-center gap-3 border-b border-line bg-surface px-4">
          <button className="p-1 text-ink-2 md:hidden" onClick={() => setMobileOpen(true)} aria-label="Open menu">
            <Menu className="size-5" />
          </button>
          {workspaces.length > 0 && (
            <label className="flex items-center gap-2 text-sm">
              <span className="hidden text-ink-2 sm:inline">Workspace</span>
              <select
                value={current?.id ?? ''}
                onChange={(e) => select(e.target.value)}
                className="h-8 max-w-[14rem] rounded-md border border-line bg-surface px-2 text-sm font-medium"
              >
                {workspaces.map((w) => (
                  <option key={w.id} value={w.id}>
                    {w.name}
                  </option>
                ))}
              </select>
            </label>
          )}
          <div className="ml-auto flex items-center gap-1">
            <ThemeToggle />
            <span className="mx-2 hidden max-w-[12rem] truncate text-sm text-ink-2 sm:inline" title={user?.email}>
              {user?.displayName}
            </span>
            <button
              onClick={() => void logout()}
              aria-label="Log out"
              title="Log out"
              className="flex items-center gap-1.5 rounded-md px-2 py-1.5 text-sm text-ink-2 hover:bg-surface-2 hover:text-ink"
            >
              <LogOut className="size-4" aria-hidden />
              <span className="hidden sm:inline">Log out</span>
            </button>
          </div>
        </header>
        <main className="min-h-0 flex-1 overflow-y-auto">
          <div className="mx-auto max-w-7xl px-4 py-6 sm:px-6 lg:px-8">{content}</div>
        </main>
      </div>
    </div>
  );
}
