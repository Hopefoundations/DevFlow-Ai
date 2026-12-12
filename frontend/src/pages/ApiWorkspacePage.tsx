import { useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  ChevronDown,
  ChevronRight,
  Download,
  FilePlus,
  Folder as FolderIcon,
  FolderPlus,
  History,
  Plus,
  Save,
  Send,
  Settings2,
  Sparkles,
  Trash2,
  TriangleAlert,
  Upload,
} from 'lucide-react';
import { api, errorMessage } from '../lib/api';
import type {
  BodyType,
  ChatResponse,
  Collection,
  CollectionTree,
  Environment,
  ExecutionResult,
  HttpMethod,
  KeyValue,
  LogDetail,
  LogSummary,
  PageResponse,
  SavedRequest,
} from '../lib/types';
import { atLeast } from '../lib/types';
import { useCurrentWorkspace } from '../workspace/WorkspaceProvider';
import { useToast } from '../components/toast';
import { AiAnswer } from '../components/AiAnswer';
import { StatusCodeBadge } from '../components/badges';
import { KeyValueEditor } from '../components/KeyValueEditor';
import {
  Badge,
  Button,
  ConfirmDialog,
  CopyButton,
  cx,
  EmptyState,
  Field,
  Input,
  Modal,
  Notice,
  Select,
  Spinner,
  Tabs,
  Textarea,
} from '../components/ui';
import { formatBytes, formatMs, prettyJson, timeAgo } from '../lib/format';

const METHODS: HttpMethod[] = ['GET', 'POST', 'PUT', 'PATCH', 'DELETE'];
const methodColor: Record<string, string> = {
  GET: 'text-good-ink',
  POST: 'text-accent-ink',
  PUT: 'text-serious',
  PATCH: 'text-serious',
  DELETE: 'text-critical',
};

interface Draft {
  id?: string;
  collectionId?: string;
  folderId?: string;
  name: string;
  method: HttpMethod;
  url: string;
  headers: KeyValue[];
  queryParams: KeyValue[];
  body: string;
  bodyType: BodyType;
}

const emptyDraft = (): Draft => ({ name: 'Untitled request', method: 'GET', url: '', headers: [], queryParams: [], body: '', bodyType: 'NONE' });
/** Keeps what was typed but forgets the saved request it came from, which is gone. Sending or saving with its id would fail. */
const asUnsaved = (d: Draft): Draft => ({ ...d, id: undefined, collectionId: undefined, folderId: undefined });

export function ApiWorkspacePage() {
  const ws = useCurrentWorkspace();
  const canEdit = atLeast(ws.myRole, 'MEMBER');
  const toast = useToast();
  const qc = useQueryClient();
  const [draft, setDraft] = useState<Draft>(emptyDraft);
  const [envId, setEnvId] = useState('');
  const [timeoutMs, setTimeoutMs] = useState(15000);
  const [tab, setTab] = useState<'params' | 'headers' | 'body'>('params');
  const [sideTab, setSideTab] = useState<'collections' | 'history'>('collections');
  const [result, setResult] = useState<ExecutionResult | null>(null);
  const [saving, setSaving] = useState(false);
  const [envOpen, setEnvOpen] = useState(false);
  const [analysis, setAnalysis] = useState<ChatResponse | 'loading' | null>(null);
  const set = (patch: Partial<Draft>) => setDraft((d) => ({ ...d, ...patch }));

  // Saved requests and results belong to one workspace, so switching to another lets go of them.
  const [shownWorkspace, setShownWorkspace] = useState(ws.id);
  if (shownWorkspace !== ws.id) {
    setShownWorkspace(ws.id);
    setDraft(asUnsaved);
    setResult(null);
    setAnalysis(null);
  }

  const environments = useQuery({
    queryKey: ['environments', ws.id],
    queryFn: async () => (await api.get<Environment[]>(`/workspaces/${ws.id}/api-environments`)).data,
  });
  // The selected environment may have been deleted since; sending its id would make every request fail.
  const activeEnvId = environments.data?.some((env) => env.id === envId) ? envId : '';

  const execute = useMutation({
    mutationFn: async () =>
      (
        await api.post<ExecutionResult>(`/workspaces/${ws.id}/api-execute`, {
          method: draft.method,
          url: draft.url.trim(),
          headers: draft.headers,
          queryParams: draft.queryParams,
          body: draft.bodyType === 'NONE' ? undefined : draft.body,
          bodyType: draft.bodyType,
          environmentId: activeEnvId || undefined,
          requestId: draft.id,
          timeoutMs,
        })
      ).data,
    onSuccess: (r) => {
      setResult(r);
      setAnalysis(null);
      void qc.invalidateQueries({ queryKey: ['history', ws.id] });
      void qc.invalidateQueries({ queryKey: ['dashboard', ws.id] });
    },
    onError: (e) => {
      setResult(null);
      toast.error(errorMessage(e));
    },
  });

  const update = useMutation({
    mutationFn: () => api.put(`/workspaces/${ws.id}/api-collections/${draft.collectionId}/requests/${draft.id}`, toSave(draft)),
    onSuccess: () => {
      toast.success('Request saved');
      void qc.invalidateQueries({ queryKey: ['collection', draft.collectionId] });
    },
    onError: (e) => toast.error(errorMessage(e)),
  });

  const analyze = async () => {
    if (!result) return;
    setAnalysis('loading');
    try {
      const res = await api.post<ChatResponse>(`/workspaces/${ws.id}/ai/analyze-execution/${result.logId}`, {});
      setAnalysis(res.data);
    } catch (e) {
      setAnalysis(null);
      toast.error(errorMessage(e));
    }
  };

  return (
    <div className="-my-2">
      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold tracking-tight">API Workspace</h1>
          <p className="mt-1 text-sm text-ink-2">Requests run on the DevFlow server with timeouts, size limits and SSRF protection.</p>
        </div>
        <div className="flex items-center gap-2">
          <Select className="w-48" aria-label="Environment" value={activeEnvId} onChange={(e) => setEnvId(e.target.value)}>
            <option value="">No environment</option>
            {(environments.data ?? []).map((env) => <option key={env.id} value={env.id}>{env.name}</option>)}
          </Select>
          <Button icon={<Settings2 className="size-4" />} onClick={() => setEnvOpen(true)}>Environments</Button>
        </div>
      </div>

      <div className="grid grid-cols-1 gap-4 lg:grid-cols-[280px_1fr]">
        <aside className="rounded-xl border border-line bg-surface">
          <div className="px-2 pt-1">
            <Tabs
              value={sideTab}
              onChange={setSideTab}
              tabs={[
                { value: 'collections', label: 'Collections' },
                { value: 'history', label: <span className="inline-flex items-center gap-1"><History className="size-3.5" aria-hidden />History</span> },
              ]}
            />
          </div>
          <div className="max-h-[70vh] overflow-y-auto p-2">
            {sideTab === 'collections' ? (
              <CollectionsSidebar
                canEdit={canEdit}
                activeRequestId={draft.id}
                onOpen={(r) => {
                  setDraft({
                    id: r.id,
                    collectionId: r.collectionId,
                    folderId: r.folderId,
                    name: r.name,
                    method: r.method,
                    url: r.url,
                    headers: r.headers ?? [],
                    queryParams: r.queryParams ?? [],
                    body: r.body ?? '',
                    bodyType: r.bodyType,
                  });
                  setResult(null);
                }}
                onNew={() => { setDraft(emptyDraft()); setResult(null); }}
                onDeleted={(wasDeleted) => setDraft((d) => (wasDeleted(d) ? asUnsaved(d) : d))}
              />
            ) : (
              <HistorySidebar
                onOpen={(log) => {
                  setDraft({ ...emptyDraft(), name: `${log.method} ${log.path}`, method: log.method as HttpMethod, url: log.url, body: log.requestBody ?? '', bodyType: log.requestBody ? 'JSON' : 'NONE' });
                  setResult(null);
                  toast.info('Loaded from history. Sensitive headers were redacted in history, so re-add them if needed.');
                }}
              />
            )}
          </div>
        </aside>

        <div className="min-w-0 space-y-4">
          <section className="rounded-xl border border-line bg-surface p-4">
            <div className="mb-3 flex items-center gap-2">
              <Input
                className="h-8 max-w-sm border-transparent bg-transparent px-1 font-medium hover:border-line"
                aria-label="Request name"
                value={draft.name}
                onChange={(e) => set({ name: e.target.value })}
              />
              {draft.id ? <Badge tone="accent">Saved</Badge> : <Badge>Unsaved</Badge>}
            </div>
            <form
              className="flex flex-wrap gap-2"
              onSubmit={(e) => {
                e.preventDefault();
                if (draft.url.trim()) execute.mutate();
              }}
            >
              <Select
                className={cx('w-28 font-mono font-semibold', methodColor[draft.method])}
                aria-label="HTTP method"
                value={draft.method}
                onChange={(e) => set({ method: e.target.value as HttpMethod })}
              >
                {METHODS.map((m) => <option key={m}>{m}</option>)}
              </Select>
              <Input
                className="min-w-[240px] flex-1 font-mono text-xs"
                placeholder="https://api.example.com/v1/users  (use {{variables}} from the environment)"
                aria-label="URL"
                value={draft.url}
                onChange={(e) => set({ url: e.target.value })}
              />
              <Button type="submit" variant="primary" icon={<Send className="size-4" />} loading={execute.isPending} disabled={!draft.url.trim()}>
                Send
              </Button>
              {canEdit &&
                (draft.id ? (
                  <Button icon={<Save className="size-4" />} loading={update.isPending} onClick={() => update.mutate()}>Save</Button>
                ) : (
                  <Button icon={<Save className="size-4" />} onClick={() => setSaving(true)}>Save as…</Button>
                ))}
            </form>

            <div className="mt-4">
              <Tabs
                value={tab}
                onChange={setTab}
                tabs={[
                  { value: 'params', label: `Params${count(draft.queryParams)}` },
                  { value: 'headers', label: `Headers${count(draft.headers)}` },
                  { value: 'body', label: `Body${draft.bodyType !== 'NONE' ? ' •' : ''}` },
                ]}
              />
              <div className="pt-3">
                {tab === 'params' && <KeyValueEditor rows={draft.queryParams} onChange={(queryParams) => set({ queryParams })} keyPlaceholder="Parameter" />}
                {tab === 'headers' && (
                  <KeyValueEditor rows={draft.headers} onChange={(headers) => set({ headers })} keyPlaceholder="Header (e.g. Authorization)" valuePlaceholder="Value (e.g. Bearer {{token}})" />
                )}
                {tab === 'body' && (
                  <div className="space-y-2">
                    <div className="flex items-center gap-4 text-sm">
                      {(['NONE', 'JSON', 'TEXT'] as BodyType[]).map((bt) => (
                        <label key={bt} className="flex items-center gap-1.5">
                          <input type="radio" name="bodyType" className="accent-[var(--accent)]" checked={draft.bodyType === bt} onChange={() => set({ bodyType: bt })} />
                          {bt === 'NONE' ? 'None' : bt === 'JSON' ? 'JSON' : 'Text'}
                        </label>
                      ))}
                      {draft.bodyType === 'JSON' && (
                        <Button size="sm" variant="ghost" className="ml-auto" onClick={() => set({ body: prettyJson(draft.body) })}>Format JSON</Button>
                      )}
                    </div>
                    {draft.bodyType !== 'NONE' && (
                      <Textarea
                        rows={10}
                        className="font-mono text-xs"
                        spellCheck={false}
                        aria-label="Request body"
                        placeholder={draft.bodyType === 'JSON' ? '{\n  "name": "Ada"\n}' : ''}
                        value={draft.body}
                        onChange={(e) => set({ body: e.target.value })}
                      />
                    )}
                  </div>
                )}
              </div>
              <div className="mt-3 flex items-center gap-2 text-xs text-ink-2">
                <label htmlFor="timeout">Timeout</label>
                <Select id="timeout" className="h-7 w-24 text-xs" value={timeoutMs} onChange={(e) => setTimeoutMs(Number(e.target.value))}>
                  {[5000, 15000, 30000].map((t) => <option key={t} value={t}>{t / 1000} s</option>)}
                </Select>
              </div>
            </div>
          </section>

          <ResponsePanel result={result} loading={execute.isPending} onAnalyze={analyze} analyzing={analysis === 'loading'} />
          {analysis && analysis !== 'loading' && (
            <section className="rounded-xl border border-line bg-surface p-4">
              <h2 className="mb-2 flex items-center gap-2 text-sm font-semibold"><Sparkles className="size-4 text-accent" aria-hidden />Analysis</h2>
              <AiAnswer response={analysis} />
            </section>
          )}
        </div>
      </div>

      {saving && (
        <SaveRequestModal
          draft={draft}
          onClose={() => setSaving(false)}
          onSaved={(r) => {
            setDraft((d) => ({ ...d, id: r.id, collectionId: r.collectionId, folderId: r.folderId, name: r.name }));
            setSaving(false);
          }}
        />
      )}
      {envOpen && <EnvironmentsModal canEdit={canEdit} onClose={() => setEnvOpen(false)} />}
    </div>
  );
}

const count = (rows: KeyValue[]) => (rows.length ? ` (${rows.length})` : '');

function toSave(d: Draft) {
  return {
    name: d.name.trim() || 'Untitled request',
    method: d.method,
    url: d.url.trim() || 'https://',
    headers: d.headers,
    queryParams: d.queryParams,
    body: d.bodyType === 'NONE' ? null : d.body,
    bodyType: d.bodyType,
    folderId: d.folderId,
  };
}

// ---------------------------------------------------------------- response

function ResponsePanel({ result, loading, onAnalyze, analyzing }: { result: ExecutionResult | null; loading: boolean; onAnalyze: () => void; analyzing: boolean }) {
  const [tab, setTab] = useState<'body' | 'headers'>('body');
  if (loading) return <section className="rounded-xl border border-line bg-surface"><Spinner label="Sending request…" /></section>;
  if (!result)
    return (
      <section className="rounded-xl border border-line bg-surface">
        <EmptyState icon={<Send className="size-8" />} title="No response yet" description="Enter a URL and press Send. Responses, timing and size appear here." />
      </section>
    );
  const body = result.contentType?.includes('json') ? prettyJson(result.body) : result.body ?? '';
  return (
    <section className="rounded-xl border border-line bg-surface">
      <div className="flex flex-wrap items-center gap-3 border-b border-line px-4 py-3 text-sm">
        <StatusCodeBadge code={result.statusCode} success={result.success} text={result.statusText} />
        <span className="text-ink-2">Time <span className="font-medium text-ink tabular-nums">{formatMs(result.durationMs)}</span></span>
        <span className="text-ink-2">Size <span className="font-medium text-ink tabular-nums">{formatBytes(result.sizeBytes)}</span></span>
        <Button size="sm" className="ml-auto" icon={<Sparkles className="size-3.5" />} loading={analyzing} onClick={onAnalyze}>
          Analyze with AI
        </Button>
      </div>
      <div className="space-y-2 px-4 pt-3">
        {result.errorMessage && <Notice tone="critical" icon={<TriangleAlert className="size-4 text-critical" />}>{result.errorMessage}</Notice>}
        {result.unresolvedVariables.length > 0 && (
          <Notice tone="warning" icon={<TriangleAlert className="size-4" />}>
            Unresolved variables: {result.unresolvedVariables.map((v) => `{{${v}}}`).join(', ')}. Select an environment that defines them.
          </Notice>
        )}
        {result.truncated && <Notice tone="warning">The response was larger than the 1 MB limit and has been truncated.</Notice>}
      </div>
      <div className="px-4 pt-2">
        <Tabs value={tab} onChange={setTab} tabs={[{ value: 'body', label: 'Body' }, { value: 'headers', label: `Headers (${result.headers.length})` }]} />
      </div>
      <div className="p-4">
        {tab === 'body' ? (
          result.bodyIsBinary ? (
            <p className="text-sm text-ink-2">Binary response ({result.contentType ?? 'unknown type'}) — not displayed.</p>
          ) : body ? (
            <div className="relative">
              <div className="absolute top-1 right-1"><CopyButton text={body} /></div>
              <pre className="max-h-[480px] overflow-auto rounded-lg bg-surface-2 p-3 font-mono text-xs whitespace-pre-wrap break-all">{body}</pre>
            </div>
          ) : (
            <p className="text-sm text-ink-2">Empty body.</p>
          )
        ) : (
          <table className="w-full text-xs">
            <tbody>
              {result.headers.map((h, i) => (
                <tr key={i} className="border-b border-line/60 last:border-0">
                  <td className="py-1.5 pr-4 align-top font-mono font-medium">{h.key}</td>
                  <td className="py-1.5 font-mono break-all text-ink-2">{h.value}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
        {result.finalUrl && <p className="mt-3 truncate text-xs text-ink-2" title={result.finalUrl}>Final URL: {result.finalUrl}</p>}
      </div>
    </section>
  );
}

// ---------------------------------------------------------------- sidebar: collections

/** Called after a deletion with a test for "was this request part of what was deleted?". */
type OnDeleted = (wasDeleted: (d: Draft) => boolean) => void;

function CollectionsSidebar({ canEdit, activeRequestId, onOpen, onNew, onDeleted }: { canEdit: boolean; activeRequestId?: string; onOpen: (r: SavedRequest) => void; onNew: () => void; onDeleted: OnDeleted }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const fileRef = useRef<HTMLInputElement>(null);
  const [creating, setCreating] = useState(false);
  const [name, setName] = useState('');
  const collections = useQuery({
    queryKey: ['collections', ws.id],
    queryFn: async () => (await api.get<Collection[]>(`/workspaces/${ws.id}/api-collections`)).data,
  });
  const create = useMutation({
    mutationFn: () => api.post(`/workspaces/${ws.id}/api-collections`, { name: name.trim() }),
    onSuccess: () => {
      setName('');
      setCreating(false);
      void qc.invalidateQueries({ queryKey: ['collections', ws.id] });
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const importFile = useMutation({
    mutationFn: async (file: File) => {
      if (file.size > 5 * 1024 * 1024) throw new Error('File is larger than 5 MB');
      let doc: unknown;
      try {
        doc = JSON.parse(await file.text());
      } catch {
        throw new Error('That file is not valid JSON');
      }
      return (await api.post<Collection>(`/workspaces/${ws.id}/api-collections/import`, doc)).data;
    },
    onSuccess: (c) => {
      toast.success(`Imported "${c.name}" with ${c.requestCount} request(s)`);
      void qc.invalidateQueries({ queryKey: ['collections', ws.id] });
    },
    onError: (e) => toast.error(e instanceof Error && !('isAxiosError' in e) ? e.message : errorMessage(e)),
  });

  return (
    <div>
      <div className="mb-2 flex gap-1">
        <Button size="sm" variant="ghost" icon={<FilePlus className="size-3.5" />} onClick={onNew}>New request</Button>
        {canEdit && (
          <>
            <Button size="sm" variant="ghost" icon={<Plus className="size-3.5" />} onClick={() => setCreating(true)} aria-label="New collection" title="New collection" />
            <Button size="sm" variant="ghost" icon={<Upload className="size-3.5" />} loading={importFile.isPending} onClick={() => fileRef.current?.click()} title="Import a DevFlow or Postman v2.x collection" aria-label="Import collection" />
            <input
              ref={fileRef}
              type="file"
              accept="application/json,.json"
              className="hidden"
              onChange={(e) => {
                const f = e.target.files?.[0];
                if (f) importFile.mutate(f);
                e.target.value = '';
              }}
            />
          </>
        )}
      </div>
      {creating && (
        <form className="mb-2 flex gap-1" onSubmit={(e) => { e.preventDefault(); if (name.trim()) create.mutate(); }}>
          <Input className="h-8 text-xs" autoFocus placeholder="Collection name" value={name} onChange={(e) => setName(e.target.value)} maxLength={120} />
          <Button size="sm" type="submit" variant="primary" loading={create.isPending}>Add</Button>
        </form>
      )}
      {collections.isLoading ? (
        <Spinner />
      ) : (collections.data ?? []).length === 0 ? (
        <p className="px-2 py-4 text-xs text-ink-2">No collections yet. Create one or import a Postman collection, then save requests into it.</p>
      ) : (
        <ul>
          {collections.data!.map((c) => <CollectionNode key={c.id} collection={c} canEdit={canEdit} activeRequestId={activeRequestId} onOpen={onOpen} onDeleted={onDeleted} />)}
        </ul>
      )}
    </div>
  );
}

function CollectionNode({ collection, canEdit, activeRequestId, onOpen, onDeleted }: { collection: Collection; canEdit: boolean; activeRequestId?: string; onOpen: (r: SavedRequest) => void; onDeleted: OnDeleted }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [confirm, setConfirm] = useState<{ kind: 'collection' | 'folder' | 'request'; id: string; name: string } | null>(null);
  const base = `/workspaces/${ws.id}/api-collections/${collection.id}`;
  const tree = useQuery({ queryKey: ['collection', collection.id], enabled: open, queryFn: async () => (await api.get<CollectionTree>(base)).data });

  const invalidate = () => {
    void qc.invalidateQueries({ queryKey: ['collection', collection.id] });
    void qc.invalidateQueries({ queryKey: ['collections', ws.id] });
  };
  const remove = useMutation({
    mutationFn: (c: NonNullable<typeof confirm>) =>
      api.delete(c.kind === 'collection' ? base : c.kind === 'folder' ? `${base}/folders/${c.id}` : `${base}/requests/${c.id}`),
    onSuccess: (_, c) => {
      toast.success('Deleted');
      setConfirm(null);
      if (c.kind === 'collection') {
        onDeleted((d) => d.collectionId === c.id);
        // Take it off the list right away. Refreshing its contents, as below, would ask for a collection that no longer exists.
        qc.setQueryData<Collection[]>(['collections', ws.id], (list) => list?.filter((x) => x.id !== c.id));
        void qc.invalidateQueries({ queryKey: ['collections', ws.id] });
        return;
      }
      onDeleted((d) => (c.kind === 'request' ? d.id === c.id : isInFolder(c.id, d.folderId)));
      invalidate();
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const isInFolder = (folderId: string, current?: string): boolean =>
    current !== undefined && (current === folderId || isInFolder(folderId, tree.data?.folders.find((f) => f.id === current)?.parentFolderId));
  const addFolder = useMutation({
    mutationFn: (name: string) => api.post(`${base}/folders`, { name }),
    onSuccess: () => { setOpen(true); invalidate(); },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const exportIt = async () => {
    try {
      const res = await api.get(`${base}/export`);
      const blob = new Blob([JSON.stringify(res.data, null, 2)], { type: 'application/json' });
      const a = document.createElement('a');
      a.href = URL.createObjectURL(blob);
      a.download = `${collection.name.replace(/[^A-Za-z0-9._-]+/g, '_')}.devflow.json`;
      a.click();
      URL.revokeObjectURL(a.href);
    } catch (e) {
      toast.error(errorMessage(e));
    }
  };

  const renderRequests = (folderId?: string) =>
    (tree.data?.requests ?? [])
      .filter((r) => (r.folderId ?? undefined) === folderId)
      .map((r) => (
        <li key={r.id} className="group flex items-center">
          <button
            onClick={() => onOpen(r)}
            className={cx('flex min-w-0 flex-1 items-center gap-2 rounded px-2 py-1 text-left text-xs', r.id === activeRequestId ? 'bg-accent/12 text-ink' : 'hover:bg-surface-2')}
          >
            <span className={cx('w-11 shrink-0 font-mono text-[10px] font-bold', methodColor[r.method])}>{r.method}</span>
            <span className="truncate">{r.name}</span>
          </button>
          {canEdit && (
            <button className="p-1 text-ink-2 can-hover:opacity-0 group-hover:opacity-100 group-has-focus-visible:opacity-100 hover:text-critical" onClick={() => setConfirm({ kind: 'request', id: r.id, name: r.name })} aria-label={`Delete ${r.name}`}>
              <Trash2 className="size-3" />
            </button>
          )}
        </li>
      ));

  const renderFolders = (parentId?: string, depth = 0): React.ReactNode =>
    (tree.data?.folders ?? [])
      .filter((f) => (f.parentFolderId ?? undefined) === parentId)
      .map((f) => (
        <li key={f.id}>
          <div className="group flex items-center gap-1.5 px-2 py-1 text-xs text-ink-2">
            <FolderIcon className="size-3.5" aria-hidden />
            <span className="flex-1 truncate">{f.name}</span>
            {canEdit && (
              <button className="p-0.5 can-hover:opacity-0 group-hover:opacity-100 group-has-focus-visible:opacity-100 hover:text-critical" onClick={() => setConfirm({ kind: 'folder', id: f.id, name: f.name })} aria-label={`Delete folder ${f.name}`}>
                <Trash2 className="size-3" />
              </button>
            )}
          </div>
          <ul className="ml-3 border-l border-line pl-1">
            {depth < 6 && renderFolders(f.id, depth + 1)}
            {renderRequests(f.id)}
          </ul>
        </li>
      ));

  return (
    <li className="mb-1">
      <div className="group flex items-center rounded hover:bg-surface-2">
        <button className="flex min-w-0 flex-1 items-center gap-1 px-1 py-1.5 text-left text-sm font-medium" onClick={() => setOpen((o) => !o)} aria-expanded={open}>
          {open ? <ChevronDown className="size-4 shrink-0" aria-hidden /> : <ChevronRight className="size-4 shrink-0" aria-hidden />}
          <span className="truncate">{collection.name}</span>
          <span className="ml-1 text-xs font-normal text-ink-2">{collection.requestCount}</span>
        </button>
        <div className="flex can-hover:opacity-0 group-hover:opacity-100 group-has-focus-visible:opacity-100">
          {canEdit && (
            <button
              className="p-1 text-ink-2 hover:text-ink"
              title="New folder"
              aria-label="New folder"
              onClick={() => {
                const n = window.prompt('Folder name');
                if (n?.trim()) addFolder.mutate(n.trim().slice(0, 120));
              }}
            >
              <FolderPlus className="size-3.5" />
            </button>
          )}
          <button className="p-1 text-ink-2 hover:text-ink" title="Export" aria-label="Export collection" onClick={() => void exportIt()}>
            <Download className="size-3.5" />
          </button>
          {canEdit && (
            <button className="p-1 text-ink-2 hover:text-critical" title="Delete collection" aria-label="Delete collection" onClick={() => setConfirm({ kind: 'collection', id: collection.id, name: collection.name })}>
              <Trash2 className="size-3.5" />
            </button>
          )}
        </div>
      </div>
      {open && (
        <ul className="ml-2">
          {tree.isLoading ? <li className="px-2 py-1 text-xs text-ink-2">Loading…</li> : (
            <>
              {renderFolders()}
              {renderRequests(undefined)}
              {tree.data && tree.data.requests.length === 0 && tree.data.folders.length === 0 && <li className="px-2 py-1 text-xs text-ink-2">Empty collection</li>}
            </>
          )}
        </ul>
      )}
      <ConfirmDialog
        open={confirm !== null}
        title={`Delete ${confirm?.kind}?`}
        message={<>“{confirm?.name}” {confirm?.kind === 'request' ? '' : 'and everything inside it '}will be deleted. Execution history is kept.</>}
        loading={remove.isPending}
        onConfirm={() => confirm && remove.mutate(confirm)}
        onClose={() => setConfirm(null)}
      />
    </li>
  );
}

function SaveRequestModal({ draft, onClose, onSaved }: { draft: Draft; onClose: () => void; onSaved: (r: SavedRequest) => void }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const [name, setName] = useState(draft.name);
  const [collectionId, setCollectionId] = useState('');
  const [folderId, setFolderId] = useState('');
  const collections = useQuery({ queryKey: ['collections', ws.id], queryFn: async () => (await api.get<Collection[]>(`/workspaces/${ws.id}/api-collections`)).data });
  const effectiveCollection = collectionId || collections.data?.[0]?.id || '';
  const tree = useQuery({
    queryKey: ['collection', effectiveCollection],
    enabled: !!effectiveCollection,
    queryFn: async () => (await api.get<CollectionTree>(`/workspaces/${ws.id}/api-collections/${effectiveCollection}`)).data,
  });
  const save = useMutation({
    mutationFn: async () =>
      (await api.post<SavedRequest>(`/workspaces/${ws.id}/api-collections/${effectiveCollection}/requests`, { ...toSave({ ...draft, name }), folderId: folderId || undefined })).data,
    onSuccess: (r) => {
      toast.success('Request saved');
      void qc.invalidateQueries({ queryKey: ['collection', effectiveCollection] });
      void qc.invalidateQueries({ queryKey: ['collections', ws.id] });
      onSaved(r);
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  return (
    <Modal
      open
      onClose={onClose}
      title="Save request"
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" loading={save.isPending} disabled={!effectiveCollection || !name.trim()} onClick={() => save.mutate()}>Save</Button>
        </>
      }
    >
      {collections.data?.length === 0 ? (
        <p className="text-sm text-ink-2">Create a collection first (the + button in the Collections sidebar).</p>
      ) : (
        <div className="space-y-4">
          <Field label="Name" htmlFor="sr-name"><Input id="sr-name" value={name} maxLength={160} onChange={(e) => setName(e.target.value)} /></Field>
          <Field label="Collection" htmlFor="sr-col">
            <Select id="sr-col" value={effectiveCollection} onChange={(e) => { setCollectionId(e.target.value); setFolderId(''); }}>
              {(collections.data ?? []).map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
            </Select>
          </Field>
          <Field label="Folder (optional)" htmlFor="sr-folder">
            <Select id="sr-folder" value={folderId} onChange={(e) => setFolderId(e.target.value)}>
              <option value="">Collection root</option>
              {(tree.data?.folders ?? []).map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}
            </Select>
          </Field>
        </div>
      )}
    </Modal>
  );
}

// ---------------------------------------------------------------- sidebar: history

function HistorySidebar({ onOpen }: { onOpen: (log: LogDetail) => void }) {
  const ws = useCurrentWorkspace();
  const toast = useToast();
  const history = useQuery({
    queryKey: ['history', ws.id],
    queryFn: async () => (await api.get<PageResponse<LogSummary>>(`/workspaces/${ws.id}/monitoring/logs?size=40`)).data,
  });
  const open = async (id: string) => {
    try {
      onOpen((await api.get<LogDetail>(`/workspaces/${ws.id}/monitoring/logs/${id}`)).data);
    } catch (e) {
      toast.error(errorMessage(e));
    }
  };
  if (history.isLoading) return <Spinner />;
  const items = history.data?.items ?? [];
  if (items.length === 0) return <p className="px-2 py-4 text-xs text-ink-2">Requests you send appear here.</p>;
  return (
    <ul>
      {items.map((l) => (
        <li key={l.id}>
          <button onClick={() => void open(l.id)} className="w-full rounded px-2 py-1.5 text-left hover:bg-surface-2">
            <div className="flex items-center gap-2 text-xs">
              <span className={cx('w-11 shrink-0 font-mono text-[10px] font-bold', methodColor[l.method])}>{l.method}</span>
              <span className="min-w-0 flex-1 truncate">{l.host}{l.path}</span>
              <StatusCodeBadge code={l.statusCode} success={l.success} compact />
            </div>
            <p className="mt-0.5 pl-[3.25rem] text-[11px] text-ink-2">{timeAgo(l.createdAt)} · {formatMs(l.durationMs)}</p>
          </button>
        </li>
      ))}
    </ul>
  );
}

// ---------------------------------------------------------------- environments

interface VarRow { key: string; value: string; enabled: boolean; secret: boolean; hasValue: boolean }

function EnvironmentsModal({ canEdit, onClose }: { canEdit: boolean; onClose: () => void }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const envs = useQuery({ queryKey: ['environments', ws.id], queryFn: async () => (await api.get<Environment[]>(`/workspaces/${ws.id}/api-environments`)).data });
  const [selected, setSelected] = useState<string | 'new' | null>(null);
  const [name, setName] = useState('');
  const [vars, setVars] = useState<VarRow[]>([]);
  const [confirmDelete, setConfirmDelete] = useState(false);

  const load = (env: Environment | null) => {
    setSelected(env ? env.id : 'new');
    setName(env?.name ?? '');
    setVars(env ? env.variables.map((v) => ({ key: v.key, value: v.secret ? '' : v.value ?? '', enabled: v.enabled, secret: v.secret, hasValue: v.hasValue })) : []);
  };

  const save = useMutation({
    mutationFn: () => {
      const body = {
        name: name.trim(),
        variables: vars
          .filter((v) => v.key.trim())
          // A blank secret that already has a stored value is sent as null so the server keeps it.
          .map((v) => ({ key: v.key.trim(), value: v.secret && v.hasValue && v.value === '' ? null : v.value, enabled: v.enabled, secret: v.secret })),
      };
      return selected === 'new' ? api.post<Environment>(`/workspaces/${ws.id}/api-environments`, body) : api.put<Environment>(`/workspaces/${ws.id}/api-environments/${selected}`, body);
    },
    onSuccess: (res) => {
      toast.success('Environment saved');
      void qc.invalidateQueries({ queryKey: ['environments', ws.id] });
      load(res.data);
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const remove = useMutation({
    mutationFn: () => api.delete(`/workspaces/${ws.id}/api-environments/${selected}`),
    onSuccess: () => {
      toast.success('Environment deleted');
      setConfirmDelete(false);
      setSelected(null);
      void qc.invalidateQueries({ queryKey: ['environments', ws.id] });
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const setVar = (i: number, patch: Partial<VarRow>) => setVars((vs) => vs.map((v, idx) => (idx === i ? { ...v, ...patch } : v)));

  return (
    <Modal open onClose={onClose} title="Environments" wide>
      <p className="mb-4 text-sm text-ink-2">
        Use <code className="rounded bg-surface-2 px-1 font-mono text-xs">{'{{name}}'}</code> in URLs, headers and bodies. Secret values are encrypted on the server and never shown again.
      </p>
      <div className="grid grid-cols-1 gap-4 md:grid-cols-[180px_1fr]">
        <ul className="space-y-1">
          {(envs.data ?? []).map((env) => (
            <li key={env.id}>
              <button onClick={() => load(env)} className={cx('w-full rounded px-2 py-1.5 text-left text-sm', selected === env.id ? 'bg-accent/12 font-medium' : 'hover:bg-surface-2')}>
                {env.name}
              </button>
            </li>
          ))}
          {canEdit && <li><Button size="sm" variant="ghost" icon={<Plus className="size-3.5" />} onClick={() => load(null)}>New environment</Button></li>}
        </ul>
        {selected === null ? (
          <p className="text-sm text-ink-2">Select an environment{canEdit ? ' or create a new one' : ''}.</p>
        ) : (
          <div className="space-y-3">
            <Field label="Name" htmlFor="env-name"><Input id="env-name" disabled={!canEdit} value={name} maxLength={120} onChange={(e) => setName(e.target.value)} /></Field>
            <div className="space-y-1.5">
              <div className="grid grid-cols-[1fr_1.5fr_auto_auto_auto] gap-2 text-xs text-ink-2"><span>Variable</span><span>Value</span><span>On</span><span>Secret</span><span /></div>
              {vars.map((v, i) => (
                <div key={i} className="grid grid-cols-[1fr_1.5fr_auto_auto_auto] items-center gap-2">
                  <Input className="h-8 font-mono text-xs" disabled={!canEdit} value={v.key} onChange={(e) => setVar(i, { key: e.target.value })} aria-label="Variable name" />
                  <Input
                    className="h-8 font-mono text-xs"
                    disabled={!canEdit}
                    type={v.secret ? 'password' : 'text'}
                    placeholder={v.secret && v.hasValue ? '•••••• stored (leave blank to keep)' : ''}
                    value={v.value}
                    onChange={(e) => setVar(i, { value: e.target.value })}
                    aria-label="Variable value"
                  />
                  <input type="checkbox" className="size-4 accent-[var(--accent)]" disabled={!canEdit} checked={v.enabled} onChange={(e) => setVar(i, { enabled: e.target.checked })} aria-label="Enabled" />
                  <input type="checkbox" className="size-4 accent-[var(--accent)]" disabled={!canEdit} checked={v.secret} onChange={(e) => setVar(i, { secret: e.target.checked })} aria-label="Secret" />
                  <button className="p-1 text-ink-2 hover:text-critical disabled:invisible" disabled={!canEdit} onClick={() => setVars((vs) => vs.filter((_, idx) => idx !== i))} aria-label="Remove variable">
                    <Trash2 className="size-3.5" />
                  </button>
                </div>
              ))}
              {canEdit && <Button size="sm" variant="ghost" icon={<Plus className="size-3.5" />} onClick={() => setVars((vs) => [...vs, { key: '', value: '', enabled: true, secret: false, hasValue: false }])}>Add variable</Button>}
            </div>
            {canEdit && (
              <div className="flex gap-2 pt-2">
                <Button variant="primary" loading={save.isPending} disabled={!name.trim()} onClick={() => save.mutate()}>Save environment</Button>
                {selected !== 'new' && <Button variant="ghost" icon={<Trash2 className="size-4" />} onClick={() => setConfirmDelete(true)}>Delete</Button>}
              </div>
            )}
          </div>
        )}
      </div>
      <ConfirmDialog open={confirmDelete} title="Delete environment?" message={`"${name}" and its variables will be deleted.`} loading={remove.isPending} onConfirm={() => remove.mutate()} onClose={() => setConfirmDelete(false)} />
    </Modal>
  );
}
