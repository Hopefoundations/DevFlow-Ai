import { useState } from 'react';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Search, Sparkles } from 'lucide-react';
import { api, errorMessage, qs } from '../lib/api';
import type { ChatResponse, LogDetail, LogSummary, Metrics, PageResponse } from '../lib/types';
import { useCurrentWorkspace } from '../workspace/WorkspaceProvider';
import { useToast } from '../components/toast';
import { Badge, Button, cx, EmptyState, ErrorState, Input, Modal, PageHeader, Select, Spinner, Tabs } from '../components/ui';
import { ChartFrame, DataTable, HBars, Legend, LineChart, SERIES, StackedColumns, StatTile } from '../components/charts';
import { formatBytes, formatCount, formatDateTime, formatMs, formatPercent, prettyJson, timeAgo } from '../lib/format';
import { AiAnswer } from './AiAssistantPage';

export function StatusCodeBadge({ code, success, text, compact }: { code?: number; success: boolean; text?: string; compact?: boolean }) {
  if (code === undefined || code === null) return <Badge tone="critical">{compact ? 'ERR' : 'No response'}</Badge>;
  const tone = success ? 'good' : code >= 500 ? 'critical' : 'warning';
  return <Badge tone={tone} className="tabular-nums">{code}{!compact && text ? ` ${text}` : ''}</Badge>;
}

const RANGES = [
  { days: 1, label: 'Last 24 hours' },
  { days: 7, label: 'Last 7 days' },
  { days: 30, label: 'Last 30 days' },
  { days: 90, label: 'Last 90 days' },
];

const shortDay = (iso: string) => {
  const [y, m, d] = iso.split('-').map(Number);
  return new Date(y, m - 1, d).toLocaleDateString(undefined, { month: 'short', day: 'numeric' });
};

export function MonitoringPage() {
  const ws = useCurrentWorkspace();
  const [days, setDays] = useState(7);
  const [statusClass, setStatusClass] = useState('');
  const [method, setMethod] = useState('');
  const [q, setQ] = useState('');
  const [page, setPage] = useState(0);
  const [openLog, setOpenLog] = useState<string | null>(null);
  const from = new Date(Date.now() - days * 86_400_000).toISOString();

  const metrics = useQuery({
    queryKey: ['metrics', ws.id, days],
    queryFn: async () => (await api.get<Metrics>(`/workspaces/${ws.id}/monitoring/metrics?days=${days}`)).data,
    placeholderData: keepPreviousData,
    refetchInterval: 30_000,
  });
  const filters = { statusClass, method, q: q.trim(), from, page, size: 20 };
  const logs = useQuery({
    queryKey: ['logs', ws.id, { ...filters, from: days }],
    queryFn: async () => (await api.get<PageResponse<LogSummary>>(`/workspaces/${ws.id}/monitoring/logs${qs(filters)}`)).data,
    placeholderData: keepPreviousData,
  });

  return (
    <>
      <PageHeader title="API Monitoring" description="Every request sent from the API Workspace, with timing and outcome." />

      {/* One filter row scopes everything below it. */}
      <div className="mb-6 flex flex-wrap items-center gap-2">
        <Select className="w-40" aria-label="Time range" value={days} onChange={(e) => { setDays(Number(e.target.value)); setPage(0); }}>
          {RANGES.map((r) => <option key={r.days} value={r.days}>{r.label}</option>)}
        </Select>
        <Select className="w-40" aria-label="Status" value={statusClass} onChange={(e) => { setStatusClass(e.target.value); setPage(0); }}>
          <option value="">Any status</option>
          <option value="2xx">2xx success</option>
          <option value="3xx">3xx redirect</option>
          <option value="4xx">4xx client error</option>
          <option value="5xx">5xx server error</option>
          <option value="error">No response</option>
        </Select>
        <Select className="w-36" aria-label="Method" value={method} onChange={(e) => { setMethod(e.target.value); setPage(0); }}>
          <option value="">Any method</option>
          {['GET', 'POST', 'PUT', 'PATCH', 'DELETE'].map((m) => <option key={m}>{m}</option>)}
        </Select>
        <div className="relative min-w-[200px] flex-1">
          <Search className="absolute top-2.5 left-2.5 size-4 text-ink-2" aria-hidden />
          <Input className="pl-8" placeholder="Search URL or error…" aria-label="Search logs" value={q} onChange={(e) => { setQ(e.target.value); setPage(0); }} />
        </div>
      </div>

      {metrics.isLoading ? (
        <Spinner label="Loading metrics…" />
      ) : metrics.error || !metrics.data ? (
        <ErrorState error={metrics.error} onRetry={() => metrics.refetch()} />
      ) : (
        <MetricsSection m={metrics.data} dimmed={metrics.isFetching && metrics.isPlaceholderData} />
      )}

      <section className="mt-6 rounded-xl border border-line bg-surface">
        <div className="flex items-center justify-between border-b border-line px-5 py-3.5">
          <h2 className="text-sm font-semibold">Request log</h2>
          {logs.data && <span className="text-xs text-ink-2">{formatCount(logs.data.totalItems)} matching</span>}
        </div>
        {logs.isLoading ? (
          <Spinner />
        ) : logs.error ? (
          <ErrorState error={logs.error} onRetry={() => logs.refetch()} />
        ) : logs.data!.items.length === 0 ? (
          <EmptyState title="No requests match" description="Try a wider time range or clear the filters." />
        ) : (
          <div className={cx('overflow-x-auto transition-opacity', logs.isFetching && 'opacity-60')}>
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-line text-left text-xs text-ink-2">
                  <th className="px-5 py-2 font-medium">Status</th>
                  <th className="px-2 py-2 font-medium">Request</th>
                  <th className="px-2 py-2 text-right font-medium">Time</th>
                  <th className="px-2 py-2 text-right font-medium">Size</th>
                  <th className="px-5 py-2 text-right font-medium">When</th>
                </tr>
              </thead>
              <tbody>
                {logs.data!.items.map((l) => (
                  <tr key={l.id} className="cursor-pointer border-b border-line/60 last:border-0 hover:bg-surface-2" onClick={() => setOpenLog(l.id)}>
                    <td className="px-5 py-2"><StatusCodeBadge code={l.statusCode} success={l.success} compact /></td>
                    <td className="max-w-[420px] px-2 py-2">
                      <button className="block w-full truncate text-left" onClick={() => setOpenLog(l.id)}>
                        <span className="mr-2 font-mono text-xs font-semibold text-ink-2">{l.method}</span>
                        {l.host}{l.path}
                      </button>
                      {l.errorMessage && <p className="truncate text-xs text-critical">{l.errorMessage}</p>}
                    </td>
                    <td className="px-2 py-2 text-right text-xs tabular-nums">{formatMs(l.durationMs)}</td>
                    <td className="px-2 py-2 text-right text-xs tabular-nums">{formatBytes(l.responseSizeBytes)}</td>
                    <td className="px-5 py-2 text-right text-xs whitespace-nowrap text-ink-2" title={formatDateTime(l.createdAt)}>{timeAgo(l.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            <div className="flex items-center justify-between px-5 py-3 text-xs text-ink-2">
              <span>Page {logs.data!.page + 1} of {Math.max(1, logs.data!.totalPages)}</span>
              <div className="flex gap-2">
                <Button size="sm" disabled={page === 0} onClick={() => setPage((p) => p - 1)}>Previous</Button>
                <Button size="sm" disabled={page + 1 >= logs.data!.totalPages} onClick={() => setPage((p) => p + 1)}>Next</Button>
              </div>
            </div>
          </div>
        )}
      </section>
      {openLog && <LogDetailModal id={openLog} onClose={() => setOpenLog(null)} />}
    </>
  );
}

function MetricsSection({ m, dimmed }: { m: Metrics; dimmed: boolean }) {
  if (m.total === 0) {
    return (
      <div className="rounded-xl border border-line bg-surface">
        <EmptyState title="No requests in this period" description="Send requests from the API Workspace and their metrics will show up here." />
      </div>
    );
  }
  const volume = m.daily.map((d) => ({ label: shortDay(d.day), values: [d.successes, d.failures] }));
  const series = [{ name: 'Successful', color: SERIES[0] }, { name: 'Failed', color: SERIES[1] }];
  return (
    <div className={cx('space-y-4 transition-opacity', dimmed && 'opacity-60')}>
      <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        <StatTile label="Requests" value={formatCount(m.total)} detail={`${formatCount(m.failures)} failed`} />
        <StatTile label="Success rate" value={formatPercent(m.successRate)} detail="Status below 400" />
        <StatTile label="Average response time" value={formatMs(m.avgDurationMs)} />
        <StatTile label="95th percentile" value={formatMs(m.p95DurationMs)} detail="95% of requests were faster" />
      </div>
      <div className="grid grid-cols-1 gap-4 xl:grid-cols-2">
        <ChartFrame
          title="Requests per day"
          subtitle="Successful and failed requests"
          legend={<Legend items={series} />}
          table={<DataTable columns={['Day', 'Successful', 'Failed', 'Total']} rows={m.daily.map((d) => [shortDay(d.day), d.successes, d.failures, d.total])} />}
        >
          <StackedColumns data={volume} series={series} />
        </ChartFrame>
        <ChartFrame
          title="Average response time"
          subtitle="Per day, in milliseconds"
          table={<DataTable columns={['Day', 'Average']} rows={m.daily.map((d) => [shortDay(d.day), formatMs(d.avgDurationMs)])} />}
        >
          <LineChart name="Average response time" data={m.daily.map((d) => ({ label: shortDay(d.day), value: Math.round(d.avgDurationMs) }))} formatValue={(v) => formatMs(v)} />
        </ChartFrame>
        <ChartFrame
          title="Status codes"
          subtitle="Responses by HTTP status (requests with no response are excluded)"
          table={<DataTable columns={['Status', 'Requests']} rows={m.statusCodes.map((s) => [s.statusCode, s.count])} />}
        >
          {m.statusCodes.length === 0 ? (
            <p className="py-6 text-center text-sm text-ink-2">No HTTP responses in this period.</p>
          ) : (
            <HBars name="Requests" items={m.statusCodes.map((s) => ({ label: String(s.statusCode), value: s.count }))} />
          )}
        </ChartFrame>
        <section className="rounded-xl border border-line bg-surface">
          <div className="px-5 pt-4">
            <h2 className="text-sm font-semibold">Top endpoints</h2>
            <p className="mt-0.5 text-xs text-ink-2">Most-called endpoints in this period</p>
          </div>
          <div className="max-h-72 overflow-auto px-5 pt-3 pb-4">
            <DataTable
              columns={['Endpoint', 'Calls', 'Failed', 'Avg']}
              rows={m.topEndpoints.map((e) => [`${e.method} ${e.host}${e.path}`, e.total, e.failures, formatMs(e.avgDurationMs)])}
            />
          </div>
        </section>
      </div>
    </div>
  );
}

function LogDetailModal({ id, onClose }: { id: string; onClose: () => void }) {
  const ws = useCurrentWorkspace();
  const toast = useToast();
  const [tab, setTab] = useState<'response' | 'request'>('response');
  const [analysis, setAnalysis] = useState<ChatResponse | null>(null);
  const [analyzing, setAnalyzing] = useState(false);
  const log = useQuery({ queryKey: ['log', id], queryFn: async () => (await api.get<LogDetail>(`/workspaces/${ws.id}/monitoring/logs/${id}`)).data });

  const analyze = async () => {
    setAnalyzing(true);
    try {
      setAnalysis((await api.post<ChatResponse>(`/workspaces/${ws.id}/ai/analyze-execution/${id}`, {})).data);
    } catch (e) {
      toast.error(errorMessage(e));
    } finally {
      setAnalyzing(false);
    }
  };

  return (
    <Modal open onClose={onClose} title="Request details" wide>
      {log.isLoading ? (
        <Spinner />
      ) : log.error || !log.data ? (
        <ErrorState error={log.error} />
      ) : (
        <div className="space-y-4">
          <div className="flex flex-wrap items-center gap-3 text-sm">
            <StatusCodeBadge code={log.data.statusCode} success={log.data.success} />
            <span className="font-mono text-xs font-semibold">{log.data.method}</span>
            <span className="min-w-0 flex-1 truncate font-mono text-xs" title={log.data.url}>{log.data.url}</span>
          </div>
          <div className="flex flex-wrap gap-4 text-xs text-ink-2">
            <span>{formatDateTime(log.data.createdAt)}</span>
            <span>Time {formatMs(log.data.durationMs)}</span>
            <span>Size {formatBytes(log.data.responseSizeBytes)}</span>
            <Button size="sm" className="ml-auto" icon={<Sparkles className="size-3.5" />} loading={analyzing} onClick={() => void analyze()}>Analyze with AI</Button>
          </div>
          {log.data.errorMessage && <p className="rounded-lg bg-critical/8 px-3 py-2 text-sm text-critical">{log.data.errorMessage}</p>}
          {analysis && <div className="rounded-lg border border-line p-3"><AiAnswer response={analysis} /></div>}
          <Tabs value={tab} onChange={setTab} tabs={[{ value: 'response', label: 'Response' }, { value: 'request', label: 'Request' }]} />
          {tab === 'response' ? (
            <HeadersAndBody headers={log.data.responseHeaders} body={log.data.responseBodyPreview} note={log.data.responseTruncated ? 'Only the first 32 KB of the response is stored.' : undefined} />
          ) : (
            <HeadersAndBody headers={log.data.requestHeaders} body={log.data.requestBody} note="Sensitive values (tokens, passwords, API keys) are redacted before logs are stored." />
          )}
        </div>
      )}
    </Modal>
  );
}

function HeadersAndBody({ headers, body, note }: { headers: { key: string; value: string }[]; body?: string; note?: string }) {
  return (
    <div className="space-y-3">
      {note && <p className="text-xs text-ink-2">{note}</p>}
      {headers.length > 0 && (
        <table className="w-full text-xs">
          <tbody>
            {headers.map((h, i) => (
              <tr key={i} className="border-b border-line/60 last:border-0">
                <td className="py-1 pr-4 align-top font-mono font-medium">{h.key}</td>
                <td className="py-1 font-mono break-all text-ink-2">{h.value}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {body ? <pre className="max-h-80 overflow-auto rounded-lg bg-surface-2 p-3 font-mono text-xs whitespace-pre-wrap break-all">{prettyJson(body)}</pre> : <p className="text-xs text-ink-2">No body.</p>}
    </div>
  );
}
