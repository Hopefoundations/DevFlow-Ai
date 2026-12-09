import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router';
import { ArrowRight, CircleAlert, CircleCheck, GitBranch, Sparkles } from 'lucide-react';
import { api } from '../lib/api';
import type { Dashboard } from '../lib/types';
import { TASK_STATUSES } from '../lib/types';
import { useCurrentWorkspace } from '../workspace/WorkspaceProvider';
import { Badge, Card, CardHeader, EmptyState, PageHeader, QueryState } from '../components/ui';
import { ChartFrame, DataTable, SegmentedBar, SERIES, StatTile } from '../components/charts';
import { formatCount, formatMs, formatPercent, timeAgo } from '../lib/format';
import { StatusCodeBadge } from './MonitoringPage';
import { WebhookStatusBadge } from './WebhooksPage';

export function DashboardPage() {
  const ws = useCurrentWorkspace();
  const query = useQuery({
    queryKey: ['dashboard', ws.id],
    queryFn: async () => (await api.get<Dashboard>(`/workspaces/${ws.id}/dashboard`)).data,
    refetchInterval: 30_000,
  });

  return (
    <>
      <PageHeader title="Dashboard" description={`Overview of ${ws.name}`} />
      <QueryState query={query} loadingLabel="Loading dashboard…">
        {(d) => <DashboardContent d={d} />}
      </QueryState>
    </>
  );
}

function DashboardContent({ d }: { d: Dashboard }) {
  const openTasks = d.tasks.total - (d.tasks.byStatus.DONE ?? 0);
  return (
    <div className="space-y-6">
      <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        <StatTile label="Open tasks" value={formatCount(openTasks)} detail={`${d.tasks.assignedToMe} assigned to you · ${d.tasks.overdue} overdue`} />
        <StatTile label="Projects" value={formatCount(d.projects)} detail={`${d.members} workspace member${d.members === 1 ? '' : 's'}`} />
        <StatTile
          label="API calls (7 days)"
          value={formatCount(d.api.callsLast7Days)}
          detail={d.api.callsLast7Days ? `${formatPercent(d.api.successRateLast7Days)} success · avg ${formatMs(d.api.avgDurationMsLast7Days)}` : 'No requests sent yet'}
        />
        <StatTile label="Saved API requests" value={formatCount(d.api.requests)} detail={`${d.api.collections} collection${d.api.collections === 1 ? '' : 's'} · ${d.webhooks.endpoints} webhook endpoint${d.webhooks.endpoints === 1 ? '' : 's'}`} />
      </div>

      {d.tasks.total === 0 ? (
        <Card>
          <CardHeader title="Tasks by status" />
          <EmptyState
            title="No tasks yet"
            description="Create a project, then add tasks on the board."
            action={<Link to="/projects" className="text-sm font-medium text-accent-ink hover:underline">Go to projects</Link>}
          />
        </Card>
      ) : (
        <ChartFrame
          title="Tasks by status"
          subtitle={`${d.tasks.total} task${d.tasks.total === 1 ? '' : 's'} across all projects`}
          table={
            <DataTable
              columns={['Status', 'Tasks', 'Share']}
              rows={TASK_STATUSES.map((s) => {
                const n = d.tasks.byStatus[s.value] ?? 0;
                return [s.label, n, formatPercent((n / d.tasks.total) * 100)];
              })}
            />
          }
        >
          <SegmentedBar parts={TASK_STATUSES.map((s, i) => ({ name: s.label, value: d.tasks.byStatus[s.value] ?? 0, color: SERIES[i] }))} />
        </ChartFrame>
      )}

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
        <Card>
          <CardHeader
            title="Recent API calls"
            actions={<Link to="/monitoring" className="text-xs font-medium text-accent-ink hover:underline">View all</Link>}
          />
          {d.api.recentCalls.length === 0 ? (
            <EmptyState title="No API calls yet" description="Send a request from the API Workspace to see it here." />
          ) : (
            <ul className="divide-y divide-line">
              {d.api.recentCalls.map((c) => (
                <li key={c.id} className="flex items-center gap-3 px-5 py-2.5 text-sm">
                  <span className="w-14 shrink-0 font-mono text-xs font-semibold text-ink-2">{c.method}</span>
                  <span className="min-w-0 flex-1 truncate" title={c.url}>{c.host}{c.path}</span>
                  <StatusCodeBadge code={c.statusCode} success={c.success} />
                  <span className="w-16 shrink-0 text-right text-xs text-ink-2 tabular-nums">{formatMs(c.durationMs)}</span>
                </li>
              ))}
            </ul>
          )}
        </Card>

        <Card>
          <CardHeader
            title="Recent webhook events"
            actions={<Link to="/webhooks" className="text-xs font-medium text-accent-ink hover:underline">View all</Link>}
          />
          {d.webhooks.recentEvents.length === 0 ? (
            <EmptyState title="No webhook events yet" description="Create an endpoint on the Webhooks page and send it a signed event." />
          ) : (
            <ul className="divide-y divide-line">
              {d.webhooks.recentEvents.map((e) => (
                <li key={e.id} className="flex items-center gap-3 px-5 py-2.5 text-sm">
                  <span className="min-w-0 flex-1 truncate">
                    <span className="font-medium">{e.endpointName ?? 'Endpoint'}</span>
                    <span className="text-ink-2"> · {e.eventType ?? 'event'}</span>
                  </span>
                  <WebhookStatusBadge status={e.status} />
                  <span className="w-24 shrink-0 text-right text-xs text-ink-2">{timeAgo(e.receivedAt)}</span>
                </li>
              ))}
            </ul>
          )}
        </Card>
      </div>

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <CardHeader title="Recent activity" />
          {d.recentActivity.length === 0 ? (
            <EmptyState title="Nothing has happened yet" />
          ) : (
            <ul className="divide-y divide-line">
              {d.recentActivity.map((a) => (
                <li key={a.id} className="flex items-start gap-3 px-5 py-2.5 text-sm">
                  <span className="min-w-0 flex-1">
                    <span className="font-medium">{a.actor?.displayName ?? 'System'}</span>{' '}
                    <span className="text-ink-2">{a.summary}</span>
                  </span>
                  <span className="shrink-0 text-xs text-ink-2">{timeAgo(a.createdAt)}</span>
                </li>
              ))}
            </ul>
          )}
        </Card>

        <Card>
          <CardHeader title="Integrations" />
          <div className="space-y-4 px-5 py-4 text-sm">
            <IntegrationRow
              icon={<GitBranch className="size-4" />}
              name="GitHub"
              ok={d.github.connection.connected && d.github.connection.status === 'ACTIVE'}
              status={
                d.github.connection.connected
                  ? `${d.github.connection.demo ? 'Demo data' : `@${d.github.connection.githubLogin}`} · ${d.github.repositories} repo${d.github.repositories === 1 ? '' : 's'}`
                  : 'Not connected'
              }
              to="/github"
            />
            <IntegrationRow
              icon={<Sparkles className="size-4" />}
              name="AI provider"
              ok={d.ai.configured}
              status={d.ai.configured ? `${d.ai.provider === 'ANTHROPIC' ? 'Anthropic' : 'OpenAI-compatible'} · ${d.ai.model}` : 'Not configured — built-in explanations only'}
              to="/ai"
            />
          </div>
        </Card>
      </div>
    </div>
  );
}

function IntegrationRow({ icon, name, ok, status, to }: { icon: React.ReactNode; name: string; ok: boolean; status: string; to: string }) {
  return (
    <Link to={to} className="group flex items-start gap-3">
      <span className="mt-0.5 text-ink-2">{icon}</span>
      <span className="min-w-0 flex-1">
        <span className="flex items-center gap-2 font-medium">
          {name}
          {ok ? (
            <Badge tone="good"><CircleCheck className="size-3" aria-hidden />Connected</Badge>
          ) : (
            <Badge><CircleAlert className="size-3" aria-hidden />Not set up</Badge>
          )}
        </span>
        <span className="mt-0.5 block truncate text-xs text-ink-2">{status}</span>
      </span>
      <ArrowRight className="mt-1 size-4 text-ink-2 opacity-0 transition group-hover:opacity-100" aria-hidden />
    </Link>
  );
}
