import { useState } from 'react';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { KeyRound, Plus, RotateCw, Send, Trash2, Webhook } from 'lucide-react';
import { api, errorMessage, qs } from '../lib/api';
import type { EndpointWithSecret, PageResponse, SignatureScheme, WebhookEndpoint, WebhookEventDetail, WebhookEventStatus, WebhookEventSummary } from '../lib/types';
import { atLeast } from '../lib/types';
import { useCurrentWorkspace } from '../workspace/WorkspaceProvider';
import { useToast } from '../components/toast';
import {
  Badge,
  Button,
  Card,
  CardHeader,
  ConfirmDialog,
  CopyButton,
  cx,
  EmptyState,
  ErrorState,
  Field,
  Input,
  Modal,
  Notice,
  PageHeader,
  QueryState,
  Select,
  Spinner,
  Textarea,
} from '../components/ui';
import { formatBytes, formatDateTime, prettyJson, timeAgo, titleCase } from '../lib/format';

const STATUS_TONE: Record<WebhookEventStatus, 'good' | 'critical' | 'warning' | 'neutral' | 'accent'> = {
  PROCESSED: 'good',
  FAILED: 'critical',
  REJECTED: 'warning',
  RECEIVED: 'neutral',
  PROCESSING: 'accent',
};

export function WebhookStatusBadge({ status }: { status: WebhookEventStatus }) {
  return <Badge tone={STATUS_TONE[status]}>{titleCase(status)}</Badge>;
}

const SCHEMES: { value: SignatureScheme; label: string }[] = [
  { value: 'DEVFLOW_HMAC_SHA256', label: 'DevFlow (timestamped HMAC-SHA256)' },
  { value: 'GITHUB_HMAC_SHA256', label: 'GitHub (X-Hub-Signature-256)' },
];

export function WebhooksPage() {
  const ws = useCurrentWorkspace();
  const isAdmin = atLeast(ws.myRole, 'ADMIN');
  const [creating, setCreating] = useState(false);
  const [secret, setSecret] = useState<EndpointWithSecret | null>(null);
  const endpoints = useQuery({ queryKey: ['webhooks', ws.id], queryFn: async () => (await api.get<WebhookEndpoint[]>(`/workspaces/${ws.id}/webhooks`)).data });

  return (
    <>
      <PageHeader
        title="Webhooks"
        description="Receive signed events from other services. Every delivery is verified, stored and de-duplicated."
        actions={isAdmin && <Button variant="primary" icon={<Plus className="size-4" />} onClick={() => setCreating(true)}>New endpoint</Button>}
      />
      <QueryState query={endpoints} loadingLabel="Loading endpoints…">
        {(list) =>
          list.length === 0 ? (
            <Card>
              <EmptyState
                icon={<Webhook className="size-8" />}
                title="No webhook endpoints"
                description={isAdmin ? 'Create an endpoint to get a receive URL and signing secret.' : 'Ask a workspace admin to create one.'}
                action={isAdmin && <Button variant="primary" onClick={() => setCreating(true)}>Create endpoint</Button>}
              />
            </Card>
          ) : (
            <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
              {list.map((e) => <EndpointCard key={e.id} endpoint={e} isAdmin={isAdmin} onSecret={setSecret} />)}
            </div>
          )
        }
      </QueryState>
      <EventsSection endpoints={endpoints.data ?? []} />
      {creating && <CreateEndpointModal onClose={() => setCreating(false)} onCreated={(r) => { setCreating(false); setSecret(r); }} />}
      {secret && <SecretModal data={secret} onClose={() => setSecret(null)} />}
    </>
  );
}

function EndpointCard({ endpoint: e, isAdmin, onSecret }: { endpoint: WebhookEndpoint; isAdmin: boolean; onSecret: (s: EndpointWithSecret) => void }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const [confirm, setConfirm] = useState<'delete' | 'rotate' | null>(null);
  const base = `/workspaces/${ws.id}/webhooks/${e.id}`;
  const invalidate = () => {
    void qc.invalidateQueries({ queryKey: ['webhooks', ws.id] });
    void qc.invalidateQueries({ queryKey: ['webhook-events', ws.id] });
    void qc.invalidateQueries({ queryKey: ['dashboard', ws.id] });
  };
  const toggle = useMutation({
    mutationFn: () => api.patch(base, { enabled: !e.enabled }),
    onSuccess: () => { toast.success(e.enabled ? 'Endpoint disabled' : 'Endpoint enabled'); invalidate(); },
    onError: (err) => toast.error(errorMessage(err)),
  });
  const test = useMutation({
    mutationFn: async () => (await api.post<WebhookEventSummary>(`${base}/test`)).data,
    onSuccess: (ev) => { toast.success(`Test event ${ev.status.toLowerCase()}`); invalidate(); },
    onError: (err) => toast.error(errorMessage(err)),
  });
  const rotate = useMutation({
    mutationFn: async () => (await api.post<EndpointWithSecret>(`${base}/rotate-secret`)).data,
    onSuccess: (r) => { setConfirm(null); onSecret(r); },
    onError: (err) => toast.error(errorMessage(err)),
  });
  const remove = useMutation({
    mutationFn: () => api.delete(base),
    onSuccess: () => { toast.success('Endpoint deleted'); setConfirm(null); invalidate(); },
    onError: (err) => toast.error(errorMessage(err)),
  });
  const counts = e.eventCounts ?? {};

  return (
    <Card>
      <CardHeader
        title={<span className="flex items-center gap-2">{e.name}{e.enabled ? <Badge tone="good">Enabled</Badge> : <Badge>Disabled</Badge>}</span>}
        subtitle={e.description || SCHEMES.find((s) => s.value === e.signatureScheme)?.label}
      />
      <div className="space-y-3 px-5 py-4">
        <div>
          <p className="mb-1 text-xs text-ink-2">Receive URL</p>
          <div className="flex items-center gap-2 rounded-md bg-surface-2 px-3 py-1.5">
            <code className="min-w-0 flex-1 truncate font-mono text-xs">{e.receiveUrl}</code>
            <CopyButton text={e.receiveUrl} />
          </div>
        </div>
        <div className="flex flex-wrap gap-x-4 gap-y-1 text-xs text-ink-2">
          {(['PROCESSED', 'FAILED', 'REJECTED'] as const).map((s) => <span key={s}>{titleCase(s)}: <span className="font-medium text-ink tabular-nums">{counts[s] ?? 0}</span></span>)}
          <span className="ml-auto">Last event {timeAgo(e.lastReceivedAt)}</span>
        </div>
        {isAdmin && (
          <div className="flex flex-wrap gap-2 pt-1">
            <Button size="sm" icon={<Send className="size-3.5" />} loading={test.isPending} disabled={!e.enabled} onClick={() => test.mutate()} title={e.enabled ? 'Send a signed test event through the real pipeline' : 'Enable the endpoint first'}>
              Send test event
            </Button>
            <Button size="sm" loading={toggle.isPending} onClick={() => toggle.mutate()}>{e.enabled ? 'Disable' : 'Enable'}</Button>
            <Button size="sm" variant="ghost" icon={<RotateCw className="size-3.5" />} onClick={() => setConfirm('rotate')}>Rotate secret</Button>
            <Button size="sm" variant="ghost" icon={<Trash2 className="size-3.5" />} onClick={() => setConfirm('delete')}>Delete</Button>
          </div>
        )}
      </div>
      <ConfirmDialog
        open={confirm === 'rotate'}
        title="Rotate signing secret?"
        message="A new secret is generated and the old one stops working immediately. Update the sender with the new secret."
        confirmLabel="Rotate secret"
        loading={rotate.isPending}
        onConfirm={() => rotate.mutate()}
        onClose={() => setConfirm(null)}
      />
      <ConfirmDialog
        open={confirm === 'delete'}
        title="Delete endpoint?"
        message={`"${e.name}" and its event history will be deleted. Senders will get 404 responses.`}
        loading={remove.isPending}
        onConfirm={() => remove.mutate()}
        onClose={() => setConfirm(null)}
      />
    </Card>
  );
}

function CreateEndpointModal({ onClose, onCreated }: { onClose: () => void; onCreated: (r: EndpointWithSecret) => void }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [scheme, setScheme] = useState<SignatureScheme>('DEVFLOW_HMAC_SHA256');
  const create = useMutation({
    mutationFn: async () => (await api.post<EndpointWithSecret>(`/workspaces/${ws.id}/webhooks`, { name: name.trim(), description, signatureScheme: scheme })).data,
    onSuccess: (r) => { void qc.invalidateQueries({ queryKey: ['webhooks', ws.id] }); onCreated(r); },
    onError: (e) => toast.error(errorMessage(e)),
  });
  return (
    <Modal
      open
      onClose={onClose}
      title="New webhook endpoint"
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" loading={create.isPending} disabled={!name.trim()} onClick={() => create.mutate()}>Create endpoint</Button></>}
    >
      <form className="space-y-4" onSubmit={(e) => { e.preventDefault(); create.mutate(); }}>
        <Field label="Name" htmlFor="wh-name"><Input id="wh-name" autoFocus maxLength={120} value={name} onChange={(e) => setName(e.target.value)} placeholder="e.g. Payment events" /></Field>
        <Field label="Description (optional)" htmlFor="wh-desc"><Textarea id="wh-desc" rows={2} maxLength={1000} value={description} onChange={(e) => setDescription(e.target.value)} /></Field>
        <Field label="Signature scheme" htmlFor="wh-scheme" hint="Use GitHub when pasting this URL into a GitHub repository's webhook settings.">
          <Select id="wh-scheme" value={scheme} onChange={(e) => setScheme(e.target.value as SignatureScheme)}>
            {SCHEMES.map((s) => <option key={s.value} value={s.value}>{s.label}</option>)}
          </Select>
        </Field>
      </form>
    </Modal>
  );
}

function SecretModal({ data, onClose }: { data: EndpointWithSecret; onClose: () => void }) {
  const url = data.endpoint.receiveUrl;
  const snippet =
    data.endpoint.signatureScheme === 'GITHUB_HMAC_SHA256'
      ? `# In GitHub: Settings → Webhooks → Add webhook
#   Payload URL:  ${url}
#   Content type: application/json
#   Secret:       ${data.secret}`
      : `SECRET='${data.secret}'
BODY='{"event":"order.created","id":"ord_123"}'
TS=$(date +%s)
SIG=$(printf '%s.%s' "$TS" "$BODY" | openssl dgst -sha256 -hmac "$SECRET" | sed 's/^.* //')
curl -X POST '${url}' \\
  -H 'Content-Type: application/json' \\
  -H "X-DevFlow-Timestamp: $TS" \\
  -H "X-DevFlow-Signature: v1=$SIG" \\
  -H 'X-DevFlow-Event: order.created' \\
  -H 'Idempotency-Key: ord_123' \\
  --data-binary "$BODY"`;
  return (
    <Modal open onClose={onClose} title="Signing secret" wide footer={<Button variant="primary" onClick={onClose}>I've saved it</Button>}>
      <div className="space-y-4">
        <Notice tone="warning" icon={<KeyRound className="size-4" />}>
          Copy this secret now — for security it is stored encrypted and <strong>will not be shown again</strong>. If you lose it, rotate the secret.
        </Notice>
        <div className="flex items-center gap-2 rounded-md bg-surface-2 px-3 py-2">
          <code className="min-w-0 flex-1 font-mono text-sm break-all">{data.secret}</code>
          <CopyButton text={data.secret} />
        </div>
        <div>
          <div className="mb-1 flex items-center justify-between">
            <p className="text-sm font-medium">{data.endpoint.signatureScheme === 'GITHUB_HMAC_SHA256' ? 'Connect GitHub' : 'Send a signed event (bash)'}</p>
            <CopyButton text={snippet} />
          </div>
          <pre className="overflow-x-auto rounded-lg bg-surface-2 p-3 font-mono text-xs">{snippet}</pre>
          {data.endpoint.signatureScheme === 'DEVFLOW_HMAC_SHA256' && (
            <p className="mt-2 text-xs text-ink-2">
              The signature is HMAC-SHA256 of <code className="font-mono">timestamp.body</code>. Timestamps older than 5 minutes are rejected to stop replays, and repeated Idempotency-Keys are stored only once.
            </p>
          )}
        </div>
      </div>
    </Modal>
  );
}

function EventsSection({ endpoints }: { endpoints: WebhookEndpoint[] }) {
  const ws = useCurrentWorkspace();
  const [endpointId, setEndpointId] = useState('');
  const [status, setStatus] = useState('');
  const [page, setPage] = useState(0);
  const [open, setOpen] = useState<string | null>(null);
  const events = useQuery({
    queryKey: ['webhook-events', ws.id, endpointId, status, page],
    queryFn: async () => (await api.get<PageResponse<WebhookEventSummary>>(`/workspaces/${ws.id}/webhook-events${qs({ endpointId, status, page, size: 20 })}`)).data,
    placeholderData: keepPreviousData,
    refetchInterval: 15_000,
  });
  return (
    <section className="mt-6 rounded-xl border border-line bg-surface">
      <div className="flex flex-wrap items-center gap-2 border-b border-line px-5 py-3">
        <h2 className="mr-auto text-sm font-semibold">Delivery log</h2>
        <Select className="h-8 w-44 text-xs" aria-label="Filter by endpoint" value={endpointId} onChange={(e) => { setEndpointId(e.target.value); setPage(0); }}>
          <option value="">All endpoints</option>
          {endpoints.map((e) => <option key={e.id} value={e.id}>{e.name}</option>)}
        </Select>
        <Select className="h-8 w-36 text-xs" aria-label="Filter by status" value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }}>
          <option value="">Any status</option>
          {(['PROCESSED', 'FAILED', 'REJECTED', 'RECEIVED', 'PROCESSING'] as const).map((s) => <option key={s} value={s}>{titleCase(s)}</option>)}
        </Select>
      </div>
      {events.isLoading ? (
        <Spinner />
      ) : events.error ? (
        <ErrorState error={events.error} onRetry={() => events.refetch()} />
      ) : events.data!.items.length === 0 ? (
        <EmptyState title="No deliveries yet" description="Events sent to your endpoints will appear here, including rejected ones." />
      ) : (
        <div className={cx('overflow-x-auto transition-opacity', events.isFetching && events.isPlaceholderData && 'opacity-60')}>
          <table className="w-full text-sm">
            <thead>
              <tr className="border-b border-line text-left text-xs text-ink-2">
                <th className="px-5 py-2 font-medium">Status</th>
                <th className="px-2 py-2 font-medium">Event</th>
                <th className="px-2 py-2 text-right font-medium">Attempts</th>
                <th className="px-2 py-2 text-right font-medium">Duplicates</th>
                <th className="px-5 py-2 text-right font-medium">Received</th>
              </tr>
            </thead>
            <tbody>
              {events.data!.items.map((e) => (
                <tr key={e.id} className="cursor-pointer border-b border-line/60 last:border-0 hover:bg-surface-2" onClick={() => setOpen(e.id)}>
                  <td className="px-5 py-2"><WebhookStatusBadge status={e.status} /></td>
                  <td className="max-w-[360px] px-2 py-2">
                    <button className="block w-full truncate text-left" onClick={() => setOpen(e.id)}>
                      <span className="font-medium">{e.endpointName}</span> <span className="text-ink-2">· {e.eventType ?? 'event'}</span>
                    </button>
                    {e.lastError && <p className="truncate text-xs text-critical">{e.lastError}</p>}
                  </td>
                  <td className="px-2 py-2 text-right text-xs tabular-nums">{e.attempts}</td>
                  <td className="px-2 py-2 text-right text-xs tabular-nums">{e.duplicateCount}</td>
                  <td className="px-5 py-2 text-right text-xs whitespace-nowrap text-ink-2" title={formatDateTime(e.receivedAt)}>{timeAgo(e.receivedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
          <div className="flex items-center justify-between px-5 py-3 text-xs text-ink-2">
            <span>Page {events.data!.page + 1} of {Math.max(1, events.data!.totalPages)}</span>
            <div className="flex gap-2">
              <Button size="sm" disabled={page === 0} onClick={() => setPage((p) => p - 1)}>Previous</Button>
              <Button size="sm" disabled={page + 1 >= events.data!.totalPages} onClick={() => setPage((p) => p + 1)}>Next</Button>
            </div>
          </div>
        </div>
      )}
      {open && <EventDetailModal id={open} onClose={() => setOpen(null)} />}
    </section>
  );
}

function EventDetailModal({ id, onClose }: { id: string; onClose: () => void }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const isAdmin = atLeast(ws.myRole, 'ADMIN');
  const ev = useQuery({ queryKey: ['webhook-event', id], queryFn: async () => (await api.get<WebhookEventDetail>(`/workspaces/${ws.id}/webhook-events/${id}`)).data });
  const retry = useMutation({
    mutationFn: async () => (await api.post<WebhookEventSummary>(`/workspaces/${ws.id}/webhook-events/${id}/retry`)).data,
    onSuccess: (r) => {
      toast.success(`Retried: ${r.status.toLowerCase()}`);
      void qc.invalidateQueries({ queryKey: ['webhook-event', id] });
      void qc.invalidateQueries({ queryKey: ['webhook-events', ws.id] });
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  return (
    <Modal open onClose={onClose} title="Webhook delivery" wide>
      {ev.isLoading ? (
        <Spinner />
      ) : ev.error || !ev.data ? (
        <ErrorState error={ev.error} />
      ) : (
        <div className="space-y-4">
          <div className="flex flex-wrap items-center gap-3">
            <WebhookStatusBadge status={ev.data.status} />
            <Badge tone={ev.data.signatureValid ? 'good' : 'critical'}>{ev.data.signatureValid ? 'Signature valid' : 'Signature invalid'}</Badge>
            <span className="text-sm font-medium">{ev.data.endpointName} · {ev.data.eventType ?? 'event'}</span>
            {isAdmin && ev.data.status === 'FAILED' && (
              <Button size="sm" className="ml-auto" icon={<RotateCw className="size-3.5" />} loading={retry.isPending} onClick={() => retry.mutate()}>Retry now</Button>
            )}
          </div>
          <dl className="grid grid-cols-2 gap-x-6 gap-y-1 text-xs sm:grid-cols-3">
            <div><dt className="text-ink-2">Received</dt><dd>{formatDateTime(ev.data.receivedAt)}</dd></div>
            <div><dt className="text-ink-2">Processed</dt><dd>{formatDateTime(ev.data.processedAt)}</dd></div>
            <div><dt className="text-ink-2">Next retry</dt><dd>{formatDateTime(ev.data.nextRetryAt)}</dd></div>
            <div><dt className="text-ink-2">Attempts</dt><dd>{ev.data.attempts}</dd></div>
            <div><dt className="text-ink-2">Duplicates ignored</dt><dd>{ev.data.duplicateCount}</dd></div>
            <div><dt className="text-ink-2">Payload size</dt><dd>{formatBytes(ev.data.payloadSize)}</dd></div>
            <div className="col-span-2 sm:col-span-3"><dt className="text-ink-2">Idempotency key</dt><dd className="font-mono break-all">{ev.data.idempotencyKey ?? '—'}</dd></div>
          </dl>
          {ev.data.lastError && <Notice tone="critical">{ev.data.lastError}</Notice>}
          <div>
            <h3 className="mb-1 text-sm font-semibold">Headers</h3>
            <table className="w-full text-xs">
              <tbody>
                {ev.data.headers.map((h, i) => (
                  <tr key={i} className="border-b border-line/60 last:border-0">
                    <td className="py-1 pr-4 align-top font-mono font-medium">{h.key}</td>
                    <td className="py-1 font-mono break-all text-ink-2">{h.value}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div>
            <h3 className="mb-1 text-sm font-semibold">Payload</h3>
            {ev.data.payload ? (
              <pre className="max-h-80 overflow-auto rounded-lg bg-surface-2 p-3 font-mono text-xs whitespace-pre-wrap break-all">{prettyJson(ev.data.payload)}</pre>
            ) : (
              <p className="text-xs text-ink-2">{ev.data.status === 'REJECTED' ? 'Rejected deliveries are not stored, so unverified data never enters DevFlow.' : 'No payload.'}</p>
            )}
          </div>
        </div>
      )}
    </Modal>
  );
}
