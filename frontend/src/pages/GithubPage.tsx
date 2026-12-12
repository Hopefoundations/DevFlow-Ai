import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useSearchParams } from 'react-router';
import { CircleDot, ExternalLink, FlaskConical, GitBranch, GitCommitHorizontal, GitPullRequest, Lock, Plus, ShieldCheck, Star, Trash2 } from 'lucide-react';
import { api, errorMessage } from '../lib/api';
import type { AvailableRepo, GhBranch, GhCommit, GhIssue, GhPull, GithubConfig, GithubConnection, GithubRepo } from '../lib/types';
import { atLeast } from '../lib/types';
import { useCurrentWorkspace } from '../workspace/WorkspaceProvider';
import { useToast } from '../components/toast';
import { Badge, Button, Card, CardHeader, ConfirmDialog, cx, EmptyState, ErrorState, Field, Input, Modal, Notice, PageHeader, Spinner, Tabs } from '../components/ui';
import { timeAgo } from '../lib/format';

export function GithubPage() {
  const ws = useCurrentWorkspace();
  const toast = useToast();
  const qc = useQueryClient();
  const [params, setParams] = useSearchParams();
  const config = useQuery({ queryKey: ['github-config'], queryFn: async () => (await api.get<GithubConfig>('/github/config')).data });
  const connection = useQuery({
    queryKey: ['github-connection', ws.id],
    queryFn: async () => (await api.get<GithubConnection>(`/workspaces/${ws.id}/github/connection`)).data,
  });

  // Result of the OAuth redirect (?status=connected | error&message=...).
  useEffect(() => {
    const status = params.get('status');
    if (!status) return;
    if (status === 'connected') {
      toast.success('GitHub connected');
      void qc.invalidateQueries({ queryKey: ['github-connection'] });
    } else {
      toast.error(params.get('message') ?? 'GitHub connection failed');
    }
    setParams({}, { replace: true });
  }, [params, setParams, toast, qc]);

  return (
    <>
      <PageHeader title="GitHub" description="Connect a GitHub account to browse repositories and link pull requests and issues to tasks." />
      {config.isLoading || connection.isLoading ? (
        <Spinner />
      ) : config.error || connection.error ? (
        <ErrorState error={config.error ?? connection.error} onRetry={() => { void config.refetch(); void connection.refetch(); }} />
      ) : connection.data!.connected ? (
        <Connected connection={connection.data!} />
      ) : (
        <Connect config={config.data!} />
      )}
    </>
  );
}

function Connect({ config }: { config: GithubConfig }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const isAdmin = atLeast(ws.myRole, 'ADMIN');
  const [token, setToken] = useState('');
  const done = () => {
    toast.success('GitHub connected');
    void qc.invalidateQueries({ queryKey: ['github-connection', ws.id] });
    void qc.invalidateQueries({ queryKey: ['dashboard', ws.id] });
  };
  const oauth = useMutation({
    mutationFn: async () => (await api.post<{ authorizeUrl: string }>(`/workspaces/${ws.id}/github/oauth/start`)).data,
    onSuccess: (r) => { window.location.href = r.authorizeUrl; },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const pat = useMutation({
    mutationFn: () => api.post(`/workspaces/${ws.id}/github/connect-token`, { token: token.trim() }),
    onSuccess: () => { setToken(''); done(); },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const demo = useMutation({
    mutationFn: () => api.post(`/workspaces/${ws.id}/github/connect-demo`),
    onSuccess: done,
    onError: (e) => toast.error(errorMessage(e)),
  });

  if (!isAdmin) {
    return <Card><EmptyState icon={<GitBranch className="size-8" />} title="GitHub is not connected" description="A workspace admin can connect GitHub from this page." /></Card>;
  }

  return (
    <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
      <Card>
        <CardHeader title="Sign in with GitHub" subtitle="Recommended: OAuth authorization" />
        <div className="space-y-3 px-5 py-4 text-sm">
          {config.oauthConfigured ? (
            <>
              <p className="text-ink-2">You'll be sent to GitHub to approve read access, then brought back here.</p>
              <Button variant="primary" loading={oauth.isPending} onClick={() => oauth.mutate()}>Connect with GitHub</Button>
            </>
          ) : (
            <>
              <Badge tone="warning">Not configured</Badge>
              <p className="text-ink-2">
                OAuth needs a GitHub OAuth App. The server administrator must set <code className="font-mono text-xs">GITHUB_CLIENT_ID</code> and{' '}
                <code className="font-mono text-xs">GITHUB_CLIENT_SECRET</code> in <code className="font-mono text-xs">.env</code>, with this callback URL:
              </p>
              <code className="block rounded bg-surface-2 px-2 py-1 font-mono text-xs break-all">{config.callbackUrl}</code>
              <p className="text-xs text-ink-2">See docs/CONFIGURATION.md. Until then, use a personal access token.</p>
            </>
          )}
        </div>
      </Card>
      <Card>
        <CardHeader title="Personal access token" subtitle="Works without an OAuth App" />
        <form className="space-y-3 px-5 py-4" onSubmit={(e) => { e.preventDefault(); if (token.trim()) pat.mutate(); }}>
          <Field label="Token" htmlFor="gh-token" hint={<>Create a fine-grained token with read-only <em>Contents</em>, <em>Pull requests</em> and <em>Issues</em> access. It is encrypted before it is stored and never shown again.</>}>
            <Input id="gh-token" type="password" autoComplete="off" placeholder="github_pat_…" value={token} onChange={(e) => setToken(e.target.value)} />
          </Field>
          <Button type="submit" loading={pat.isPending} disabled={!token.trim()}>Connect with token</Button>
        </form>
      </Card>
      <Card>
        <CardHeader title="Demo data" subtitle="For trying DevFlow without a GitHub account" />
        <div className="space-y-3 px-5 py-4 text-sm">
          {config.demoModeEnabled ? (
            <>
              <p className="text-ink-2">Loads clearly-labelled sample repositories, commits and pull requests. No real GitHub calls are made.</p>
              <Button icon={<FlaskConical className="size-4" />} loading={demo.isPending} onClick={() => demo.mutate()}>Use demo data</Button>
            </>
          ) : (
            <p className="text-ink-2">Demo mode is disabled on this server (<code className="font-mono text-xs">DEVFLOW_GITHUB_DEMO_MODE=false</code>). It is meant for development only.</p>
          )}
        </div>
      </Card>
    </div>
  );
}

function Connected({ connection }: { connection: GithubConnection }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const isAdmin = atLeast(ws.myRole, 'ADMIN');
  const [confirm, setConfirm] = useState(false);
  const [adding, setAdding] = useState(false);
  const [selected, setSelected] = useState<string | null>(null);
  const repos = useQuery({ queryKey: ['github-repos', ws.id], queryFn: async () => (await api.get<GithubRepo[]>(`/workspaces/${ws.id}/github/repositories`)).data });
  const disconnect = useMutation({
    mutationFn: () => api.delete(`/workspaces/${ws.id}/github/connection`),
    onSuccess: () => {
      toast.success('GitHub disconnected');
      setConfirm(false);
      void qc.invalidateQueries({ queryKey: ['github-connection', ws.id] });
      void qc.invalidateQueries({ queryKey: ['github-repos', ws.id] });
      qc.removeQueries({ queryKey: ['github-available', ws.id] }); // the next account has other repositories
      void qc.invalidateQueries({ queryKey: ['dashboard', ws.id] });
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const remove = useMutation({
    mutationFn: (id: string) => api.delete(`/workspaces/${ws.id}/github/repositories/${id}`),
    onSuccess: (_, id) => {
      // Take it off the list right away, or the page could fall back to showing the repository that was just removed.
      qc.setQueryData<GithubRepo[]>(['github-repos', ws.id], (list) => list?.filter((r) => r.id !== id));
      void qc.invalidateQueries({ queryKey: ['github-repos', ws.id] });
      void qc.invalidateQueries({ queryKey: ['github-available', ws.id] }); // it can be added again
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const current = repos.data?.find((r) => r.id === selected) ?? repos.data?.[0];

  return (
    <div className="space-y-4">
      {connection.demo && (
        <Notice tone="warning" icon={<FlaskConical className="size-4" />}>
          <strong>Demo mode.</strong> Everything on this page is sample data, not a real GitHub account. Disconnect and connect a real account when you're ready.
        </Notice>
      )}
      {connection.status === 'ERROR' && (
        <Notice tone="critical">GitHub rejected the stored token{connection.lastError ? `: ${connection.lastError}` : ''}. Disconnect and connect again.</Notice>
      )}
      <Card>
        <div className="flex flex-wrap items-center gap-3 px-5 py-4">
          <ShieldCheck className="size-5 text-good" aria-hidden />
          <div className="min-w-0 flex-1">
            <p className="font-medium">Connected as @{connection.githubLogin}</p>
            <p className="text-xs text-ink-2">
              {connection.type === 'OAUTH' ? 'OAuth' : connection.type === 'PERSONAL_TOKEN' ? 'Personal access token' : 'Demo'} · scopes: {connection.scopes || 'n/a'} · connected {timeAgo(connection.connectedAt)}
            </p>
          </div>
          {isAdmin && <Button variant="ghost" onClick={() => setConfirm(true)}>Disconnect</Button>}
        </div>
      </Card>

      <div className="grid grid-cols-1 gap-4 lg:grid-cols-[300px_1fr]">
        <Card>
          <CardHeader title="Repositories" actions={isAdmin && <Button size="sm" icon={<Plus className="size-3.5" />} onClick={() => setAdding(true)}>Add</Button>} />
          {repos.isLoading ? (
            <Spinner />
          ) : (repos.data ?? []).length === 0 ? (
            <EmptyState title="No repositories selected" description={isAdmin ? 'Add the repositories this workspace works on.' : undefined} />
          ) : (
            <ul className="p-2">
              {repos.data!.map((r) => (
                <li key={r.id} className="group flex items-center">
                  <button
                    onClick={() => setSelected(r.id)}
                    className={cx('min-w-0 flex-1 rounded px-3 py-2 text-left text-sm', current?.id === r.id ? 'bg-accent/12 font-medium' : 'hover:bg-surface-2')}
                  >
                    <span className="flex items-center gap-1.5 truncate">{r.privateRepo && <Lock className="size-3.5 shrink-0 text-ink-2" aria-label="Private" />}{r.fullName}</span>
                  </button>
                  {isAdmin && (
                    <button className="p-1.5 text-ink-2 can-hover:opacity-0 group-hover:opacity-100 group-has-focus-visible:opacity-100 hover:text-critical" onClick={() => remove.mutate(r.id)} aria-label={`Remove ${r.fullName}`}>
                      <Trash2 className="size-3.5" />
                    </button>
                  )}
                </li>
              ))}
            </ul>
          )}
        </Card>
        {current ? <RepoDetail repo={current} /> : <Card><EmptyState title="Select a repository" /></Card>}
      </div>
      <ConfirmDialog
        open={confirm}
        title="Disconnect GitHub?"
        message="The stored token is deleted from DevFlow and selected repositories are removed. Existing task links remain. To fully revoke access, also remove the token or OAuth app in your GitHub settings."
        confirmLabel="Disconnect"
        loading={disconnect.isPending}
        onConfirm={() => disconnect.mutate()}
        onClose={() => setConfirm(false)}
      />
      {adding && <AddRepoModal onClose={() => setAdding(false)} />}
    </div>
  );
}

function AddRepoModal({ onClose }: { onClose: () => void }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const [filter, setFilter] = useState('');
  const available = useQuery({ queryKey: ['github-available', ws.id], queryFn: async () => (await api.get<AvailableRepo[]>(`/workspaces/${ws.id}/github/available-repositories`)).data });
  const add = useMutation({
    mutationFn: (fullName: string) => api.post(`/workspaces/${ws.id}/github/repositories`, { fullName }),
    onSuccess: (_, name) => {
      toast.success(`${name} added`);
      void qc.invalidateQueries({ queryKey: ['github-repos', ws.id] });
      void qc.invalidateQueries({ queryKey: ['github-available', ws.id] });
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const list = (available.data ?? []).filter((r) => r.fullName.toLowerCase().includes(filter.toLowerCase()));
  return (
    <Modal open onClose={onClose} title="Add repositories" wide footer={<Button onClick={onClose}>Done</Button>}>
      <Input className="mb-3" placeholder="Filter repositories…" aria-label="Filter repositories" value={filter} onChange={(e) => setFilter(e.target.value)} />
      {available.isLoading ? (
        <Spinner label="Loading repositories from GitHub…" />
      ) : available.error ? (
        <ErrorState error={available.error} onRetry={() => available.refetch()} />
      ) : list.length === 0 ? (
        <p className="py-6 text-center text-sm text-ink-2">No repositories found.</p>
      ) : (
        <ul className="divide-y divide-line rounded-lg border border-line">
          {list.map((r) => (
            <li key={r.githubRepoId} className="flex items-center gap-3 px-4 py-2.5 text-sm">
              <div className="min-w-0 flex-1">
                <p className="flex items-center gap-1.5 font-medium">{r.privateRepo && <Lock className="size-3.5 text-ink-2" aria-label="Private" />}{r.fullName}</p>
                <p className="truncate text-xs text-ink-2">{r.description || 'No description'}{r.language ? ` · ${r.language}` : ''} · ★ {r.stars}</p>
              </div>
              {r.selected ? <Badge tone="good">Added</Badge> : <Button size="sm" loading={add.isPending && add.variables === r.fullName} onClick={() => add.mutate(r.fullName)}>Add</Button>}
            </li>
          ))}
        </ul>
      )}
    </Modal>
  );
}

function RepoDetail({ repo }: { repo: GithubRepo }) {
  const ws = useCurrentWorkspace();
  const [tab, setTab] = useState<'pulls' | 'issues' | 'commits' | 'branches'>('pulls');
  const [state, setState] = useState<'open' | 'closed' | 'all'>('open');
  const base = `/workspaces/${ws.id}/github/repositories/${repo.id}`;
  const path = tab === 'pulls' || tab === 'issues' ? `${base}/${tab}?state=${state}` : `${base}/${tab}`;
  const data = useQuery({ queryKey: ['github', repo.id, tab, state], queryFn: async () => (await api.get(path)).data as unknown[] });

  return (
    <Card>
      <CardHeader
        title={<a href={repo.htmlUrl} target="_blank" rel="noreferrer noopener" className="inline-flex items-center gap-1.5 hover:underline">{repo.fullName}<ExternalLink className="size-3.5" aria-hidden /></a>}
        subtitle={<span className="inline-flex items-center gap-2">{repo.description || 'No description'}{repo.language && <> · {repo.language}</>} · <Star className="size-3" aria-hidden /> {repo.stars}</span>}
      />
      <div className="px-5 pt-2">
        <Tabs value={tab} onChange={setTab} tabs={[{ value: 'pulls', label: 'Pull requests' }, { value: 'issues', label: 'Issues' }, { value: 'commits', label: 'Commits' }, { value: 'branches', label: 'Branches' }]} />
        {(tab === 'pulls' || tab === 'issues') && (
          <div className="flex gap-1 pt-3 text-xs">
            {(['open', 'closed', 'all'] as const).map((s) => (
              <button key={s} onClick={() => setState(s)} className={cx('rounded px-2 py-1 capitalize', state === s ? 'bg-surface-2 font-medium' : 'text-ink-2 hover:text-ink')} aria-pressed={state === s}>{s}</button>
            ))}
          </div>
        )}
      </div>
      <div className="px-5 py-3">
        {data.isLoading ? (
          <Spinner />
        ) : data.error ? (
          <ErrorState error={data.error} onRetry={() => data.refetch()} />
        ) : data.data!.length === 0 ? (
          <p className="py-6 text-center text-sm text-ink-2">Nothing here.</p>
        ) : (
          <ul className="divide-y divide-line">
            {tab === 'pulls' && (data.data as GhPull[]).map((p) => (
              <Row key={p.number} icon={<GitPullRequest className="size-4" />} href={p.htmlUrl} title={`#${p.number} ${p.title}`} meta={`${p.author ?? ''} · ${p.headRef} → ${p.baseRef} · ${timeAgo(p.updatedAt ?? p.createdAt)}`} badge={<Badge tone={p.state === 'open' ? 'good' : 'neutral'}>{p.draft ? 'draft' : p.state}</Badge>} />
            ))}
            {tab === 'issues' && (data.data as GhIssue[]).map((i) => (
              <Row key={i.number} icon={<CircleDot className="size-4" />} href={i.htmlUrl} title={`#${i.number} ${i.title}`} meta={`${i.author ?? ''} · ${timeAgo(i.createdAt)}`} badge={<Badge tone={i.state === 'open' ? 'good' : 'neutral'}>{i.state}</Badge>} />
            ))}
            {tab === 'commits' && (data.data as GhCommit[]).map((c) => (
              <Row key={c.sha} icon={<GitCommitHorizontal className="size-4" />} href={c.htmlUrl} title={c.message.split('\n')[0]} meta={`${c.sha.slice(0, 7)} · ${c.authorLogin ?? c.authorName ?? ''} · ${timeAgo(c.date)}`} />
            ))}
            {tab === 'branches' && (data.data as GhBranch[]).map((b) => (
              <Row key={b.name} icon={<GitBranch className="size-4" />} title={b.name} meta={b.sha.slice(0, 7)} badge={b.protectedBranch ? <Badge>protected</Badge> : undefined} />
            ))}
          </ul>
        )}
      </div>
    </Card>
  );
}

function Row({ icon, title, meta, href, badge }: { icon: React.ReactNode; title: string; meta: string; href?: string; badge?: React.ReactNode }) {
  return (
    <li className="flex items-start gap-3 py-2.5 text-sm">
      <span className="mt-0.5 text-ink-2">{icon}</span>
      <div className="min-w-0 flex-1">
        {href ? <a href={href} target="_blank" rel="noreferrer noopener" className="block truncate font-medium hover:underline">{title}</a> : <p className="truncate font-medium">{title}</p>}
        <p className="truncate text-xs text-ink-2">{meta}</p>
      </div>
      {badge}
    </li>
  );
}
