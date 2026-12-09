/**
 * Small, dependency-free SVG charts that follow the data-viz spec used across DevFlow:
 * thin marks (bars <= 24px, 4px rounded data-end, square at the baseline), 2px lines,
 * a 2px surface gap between touching fills, recessive hairline grid, text in ink tokens
 * (never series colors), hover/focus tooltips, and a table view for every chart.
 * Series colors are the validated reference palette (see src/index.css).
 */
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { cx } from './ui';

export const SERIES = ['var(--series-1)', 'var(--series-2)', 'var(--series-3)', 'var(--series-4)', 'var(--series-5)'];

// ---------------------------------------------------------------- helpers

function useWidth<T extends HTMLElement>(): [React.RefObject<T | null>, number] {
  const ref = useRef<T>(null);
  const [width, setWidth] = useState(600);
  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    setWidth(el.clientWidth || 600);
    if (typeof ResizeObserver === 'undefined') return;
    const ro = new ResizeObserver(([entry]) => setWidth(Math.max(200, entry.contentRect.width)));
    ro.observe(el);
    return () => ro.disconnect();
  }, []);
  return [ref, width];
}

/** Clean axis ticks: 0 and multiples of 1/2/2.5/5 x 10^k. */
export function niceTicks(max: number, target = 4): number[] {
  if (max <= 0) return [0, 1];
  const raw = max / target;
  const pow = 10 ** Math.floor(Math.log10(raw));
  const step = [1, 2, 2.5, 5, 10].map((m) => m * pow).find((s) => s >= raw) ?? 10 * pow;
  const top = Math.ceil(max / step) * step;
  const ticks: number[] = [];
  for (let v = 0; v <= top + step / 2; v += step) ticks.push(Number(v.toFixed(6)));
  return ticks;
}

function tickLabel(v: number): string {
  if (Math.abs(v) >= 10_000) return new Intl.NumberFormat('en', { notation: 'compact' }).format(v);
  return new Intl.NumberFormat('en').format(v);
}

/** Path for a vertical bar with a rounded top (data end) and a square base. */
function columnPath(x: number, y: number, w: number, h: number, r: number): string {
  const rr = Math.min(r, w / 2, h);
  return `M${x},${y + h} V${y + rr} Q${x},${y} ${x + rr},${y} H${x + w - rr} Q${x + w},${y} ${x + w},${y + rr} V${y + h} Z`;
}

/** Path for a horizontal bar with a rounded right end (data end) and a square base on the left. */
function barPath(x: number, y: number, w: number, h: number, r: number): string {
  const rr = Math.min(r, h / 2, w);
  return `M${x},${y} H${x + w - rr} Q${x + w},${y} ${x + w},${y + rr} V${y + h - rr} Q${x + w},${y + h} ${x + w - rr},${y + h} H${x} Z`;
}

interface TooltipRow { color?: string; line?: boolean; name: string; value: string }
interface TooltipState { x: number; y: number; title: string; rows: TooltipRow[] }

function Tooltip({ state, containerWidth }: { state: TooltipState | null; containerWidth: number }) {
  if (!state) return null;
  const left = Math.min(Math.max(state.x + 12, 0), containerWidth - 180);
  return (
    <div
      className="pointer-events-none absolute z-10 min-w-[150px] rounded-lg border border-line bg-surface px-3 py-2 text-xs shadow-lg"
      style={{ left, top: Math.max(state.y - 10, 0) }}
      role="tooltip"
    >
      <p className="mb-1 text-ink-2">{state.title}</p>
      {state.rows.map((r) => (
        <div key={r.name} className="flex items-center gap-2 py-0.5">
          {r.color && (
            <span
              aria-hidden
              className={r.line ? 'h-0.5 w-3 rounded' : 'size-2.5 rounded-sm'}
              style={{ background: r.color }}
            />
          )}
          <span className="font-semibold tabular-nums text-ink">{r.value}</span>
          <span className="text-ink-2">{r.name}</span>
        </div>
      ))}
    </div>
  );
}

export function Legend({ items }: { items: { name: string; color: string; line?: boolean }[] }) {
  return (
    <ul className="flex flex-wrap gap-x-4 gap-y-1 text-xs text-ink-2">
      {items.map((i) => (
        <li key={i.name} className="flex items-center gap-1.5">
          <span aria-hidden className={i.line ? 'h-0.5 w-3 rounded' : 'size-2.5 rounded-sm'} style={{ background: i.color }} />
          {i.name}
        </li>
      ))}
    </ul>
  );
}

// ---------------------------------------------------------------- frame with table view

export function ChartFrame({
  title,
  subtitle,
  legend,
  table,
  children,
  dimmed,
}: {
  title: string;
  subtitle?: string;
  legend?: ReactNode;
  table: ReactNode;
  children: ReactNode;
  dimmed?: boolean;
}) {
  const [view, setView] = useState<'chart' | 'table'>('chart');
  return (
    <section className="rounded-xl border border-line bg-surface">
      <div className="flex items-start justify-between gap-3 px-5 pt-4">
        <div>
          <h2 className="text-sm font-semibold">{title}</h2>
          {subtitle && <p className="mt-0.5 text-xs text-ink-2">{subtitle}</p>}
        </div>
        <div className="flex rounded-md border border-line p-0.5 text-xs" role="group" aria-label="View">
          {(['chart', 'table'] as const).map((v) => (
            <button
              key={v}
              onClick={() => setView(v)}
              aria-pressed={view === v}
              className={cx('rounded px-2 py-0.5 capitalize', view === v ? 'bg-surface-2 font-medium text-ink' : 'text-ink-2 hover:text-ink')}
            >
              {v}
            </button>
          ))}
        </div>
      </div>
      {legend && view === 'chart' && <div className="px-5 pt-3">{legend}</div>}
      <div className={cx('px-5 pt-3 pb-4 transition-opacity', dimmed && 'opacity-50')}>
        {view === 'chart' ? children : <div className="max-h-72 overflow-auto">{table}</div>}
      </div>
    </section>
  );
}

export function DataTable({ columns, rows }: { columns: string[]; rows: (string | number)[][] }) {
  return (
    <table className="w-full text-sm">
      <thead>
        <tr className="border-b border-line text-left text-xs text-ink-2">
          {columns.map((c, i) => (
            <th key={c} className={cx('py-1.5 font-medium', i > 0 && 'text-right')}>
              {c}
            </th>
          ))}
        </tr>
      </thead>
      <tbody>
        {rows.map((r, ri) => (
          <tr key={ri} className="border-b border-line/60 last:border-0">
            {r.map((cell, ci) => (
              <td key={ci} className={cx('py-1.5', ci > 0 && 'text-right tabular-nums')}>
                {cell}
              </td>
            ))}
          </tr>
        ))}
      </tbody>
    </table>
  );
}

// ---------------------------------------------------------------- stat tile

export function StatTile({ label, value, detail, icon }: { label: string; value: ReactNode; detail?: ReactNode; icon?: ReactNode }) {
  return (
    <div className="rounded-xl border border-line bg-surface px-5 py-4">
      <div className="flex items-center justify-between text-sm text-ink-2">
        <span>{label}</span>
        {icon}
      </div>
      <p className="mt-2 text-2xl font-semibold tracking-tight">{value}</p>
      {detail && <p className="mt-1 text-xs text-ink-2">{detail}</p>}
    </div>
  );
}

// ---------------------------------------------------------------- stacked columns

const PAD = { top: 12, right: 8, bottom: 28, left: 40 };

export function StackedColumns({
  data,
  series,
  height = 220,
  formatValue = tickLabel,
}: {
  data: { label: string; values: number[] }[];
  series: { name: string; color: string }[];
  height?: number;
  formatValue?: (v: number) => string;
}) {
  const [ref, width] = useWidth<HTMLDivElement>();
  const [tip, setTip] = useState<TooltipState | null>(null);
  const [hover, setHover] = useState<number | null>(null);

  const totals = data.map((d) => d.values.reduce((a, b) => a + b, 0));
  const ticks = niceTicks(Math.max(...totals, 0));
  const max = ticks[ticks.length - 1];
  const plotW = width - PAD.left - PAD.right;
  const plotH = height - PAD.top - PAD.bottom;
  const band = plotW / Math.max(data.length, 1);
  const barW = Math.max(4, Math.min(24, band * 0.6));
  const y = (v: number) => PAD.top + plotH - (v / max) * plotH;
  const labelEvery = Math.ceil(data.length / Math.max(1, Math.floor(plotW / 56)));

  const show = (i: number, clientX: number, clientY: number) => {
    const rect = ref.current?.getBoundingClientRect();
    setHover(i);
    setTip({
      x: clientX - (rect?.left ?? 0),
      y: clientY - (rect?.top ?? 0),
      title: data[i].label,
      rows: [
        ...series.map((s, si) => ({ name: s.name, color: s.color, value: formatValue(data[i].values[si]) })),
        { name: 'Total', value: formatValue(totals[i]) },
      ],
    });
  };

  return (
    <div ref={ref} className="relative" onPointerLeave={() => { setTip(null); setHover(null); }}>
      <svg width={width} height={height} role="img" aria-label={`Stacked column chart of ${series.map((s) => s.name).join(' and ')}`}>
        {ticks.map((t) => (
          <g key={t}>
            <line x1={PAD.left} x2={width - PAD.right} y1={y(t)} y2={y(t)} stroke={t === 0 ? 'var(--axis)' : 'var(--line)'} strokeWidth={1} />
            <text x={PAD.left - 8} y={y(t)} dy="0.32em" textAnchor="end" fontSize={11} fill="var(--ink-2)" className="tabular-nums">
              {tickLabel(t)}
            </text>
          </g>
        ))}
        {data.map((d, i) => {
          const cx0 = PAD.left + band * i + (band - barW) / 2;
          let acc = 0;
          const top = d.values.reduce((last, v, si) => (v > 0 ? si : last), -1);
          return (
            <g key={d.label} opacity={hover === null || hover === i ? 1 : 0.55}>
              {d.values.map((v, si) => {
                if (v <= 0) return null;
                const y0 = y(acc);
                acc += v;
                const y1 = y(acc);
                const gap = si > 0 && acc - v > 0 ? 2 : 0; // 2px surface gap between stacked segments
                const h = Math.max(0, y0 - y1 - gap);
                return si === top ? (
                  <path key={si} d={columnPath(cx0, y1, barW, h, 4)} fill={series[si].color} />
                ) : (
                  <rect key={si} x={cx0} y={y1} width={barW} height={h} fill={series[si].color} />
                );
              })}
              {i % labelEvery === 0 && (
                <text x={cx0 + barW / 2} y={height - 8} textAnchor="middle" fontSize={11} fill="var(--ink-2)">
                  {d.label}
                </text>
              )}
              <rect
                x={PAD.left + band * i}
                y={PAD.top}
                width={band}
                height={plotH}
                fill="transparent"
                tabIndex={0}
                aria-label={`${d.label}: ${series.map((s, si) => `${s.name} ${formatValue(d.values[si])}`).join(', ')}`}
                onPointerMove={(e) => show(i, e.clientX, e.clientY)}
                onFocus={(e) => {
                  const r = (e.target as SVGRectElement).getBoundingClientRect();
                  show(i, r.left + r.width / 2, r.top + 20);
                }}
                onBlur={() => { setTip(null); setHover(null); }}
                style={{ outline: 'none' }}
              />
            </g>
          );
        })}
      </svg>
      <Tooltip state={tip} containerWidth={width} />
    </div>
  );
}

// ---------------------------------------------------------------- line chart (single series)

export function LineChart({
  data,
  height = 220,
  color = 'var(--series-1)',
  name,
  formatValue = tickLabel,
}: {
  data: { label: string; value: number }[];
  height?: number;
  color?: string;
  name: string;
  formatValue?: (v: number) => string;
}) {
  const [ref, width] = useWidth<HTMLDivElement>();
  const [idx, setIdx] = useState<number | null>(null);
  const ticks = niceTicks(Math.max(...data.map((d) => d.value), 0));
  const max = ticks[ticks.length - 1];
  const right = 56; // room for the end label
  const plotW = width - PAD.left - right;
  const plotH = height - PAD.top - PAD.bottom;
  const x = (i: number) => PAD.left + (data.length <= 1 ? plotW / 2 : (i / (data.length - 1)) * plotW);
  const y = (v: number) => PAD.top + plotH - (v / max) * plotH;
  const path = data.map((d, i) => `${i === 0 ? 'M' : 'L'}${x(i)},${y(d.value)}`).join(' ');
  const area = data.length > 1 ? `${path} L${x(data.length - 1)},${y(0)} L${x(0)},${y(0)} Z` : '';
  const last = data.length - 1;
  const labelEvery = Math.ceil(data.length / Math.max(1, Math.floor(plotW / 56)));

  const onMove = (clientX: number) => {
    const rect = ref.current?.getBoundingClientRect();
    if (!rect || data.length === 0) return;
    const px = clientX - rect.left;
    const i = data.length <= 1 ? 0 : Math.round(((px - PAD.left) / plotW) * (data.length - 1));
    setIdx(Math.min(Math.max(i, 0), last));
  };

  return (
    <div
      ref={ref}
      className="relative"
      tabIndex={0}
      aria-label={`${name} line chart`}
      onPointerMove={(e) => onMove(e.clientX)}
      onPointerLeave={() => setIdx(null)}
      onKeyDown={(e) => {
        if (e.key === 'ArrowRight') setIdx((i) => Math.min((i ?? -1) + 1, last));
        if (e.key === 'ArrowLeft') setIdx((i) => Math.max((i ?? data.length) - 1, 0));
      }}
      onBlur={() => setIdx(null)}
      style={{ outline: 'none' }}
    >
      <svg width={width} height={height} role="img" aria-label={`${name} over time`}>
        {ticks.map((t) => (
          <g key={t}>
            <line x1={PAD.left} x2={width - right} y1={y(t)} y2={y(t)} stroke={t === 0 ? 'var(--axis)' : 'var(--line)'} />
            <text x={PAD.left - 8} y={y(t)} dy="0.32em" textAnchor="end" fontSize={11} fill="var(--ink-2)" className="tabular-nums">
              {tickLabel(t)}
            </text>
          </g>
        ))}
        {data.map((d, i) =>
          i % labelEvery === 0 ? (
            <text key={d.label} x={x(i)} y={height - 8} textAnchor="middle" fontSize={11} fill="var(--ink-2)">
              {d.label}
            </text>
          ) : null,
        )}
        {area && <path d={area} fill={color} opacity={0.1} />}
        <path d={path} fill="none" stroke={color} strokeWidth={2} strokeLinejoin="round" strokeLinecap="round" />
        {idx !== null && <line x1={x(idx)} x2={x(idx)} y1={PAD.top} y2={PAD.top + plotH} stroke="var(--axis)" />}
        {data.length > 0 && (
          <>
            <circle cx={x(idx ?? last)} cy={y(data[idx ?? last].value)} r={5} fill={color} stroke="var(--surface)" strokeWidth={2} />
            <text x={x(last) + 9} y={y(data[last].value)} dy="0.32em" fontSize={11} fontWeight={600} fill="var(--ink)">
              {formatValue(data[last].value)}
            </text>
          </>
        )}
      </svg>
      {idx !== null && (
        <Tooltip
          containerWidth={width}
          state={{ x: x(idx), y: y(data[idx].value) - 40, title: data[idx].label, rows: [{ name, color, line: true, value: formatValue(data[idx].value) }] }}
        />
      )}
    </div>
  );
}

// ---------------------------------------------------------------- horizontal ranked bars (single series)

export function HBars({
  items,
  color = 'var(--series-1)',
  formatValue = tickLabel,
  name = 'Value',
}: {
  items: { label: string; value: number }[];
  color?: string;
  formatValue?: (v: number) => string;
  name?: string;
}) {
  const [ref, width] = useWidth<HTMLDivElement>();
  const [tip, setTip] = useState<TooltipState | null>(null);
  const [hover, setHover] = useState<number | null>(null);
  const labelW = 64;
  const valueW = 56;
  const rowH = 30;
  const barH = 16;
  const max = Math.max(...items.map((i) => i.value), 1);
  const plotW = width - labelW - valueW;

  return (
    <div ref={ref} className="relative" onPointerLeave={() => { setTip(null); setHover(null); }}>
      <svg width={width} height={items.length * rowH} role="img" aria-label={`${name} by category`}>
        <line x1={labelW} x2={labelW} y1={0} y2={items.length * rowH} stroke="var(--axis)" />
        {items.map((it, i) => {
          const w = Math.max(2, (it.value / max) * plotW);
          const yy = i * rowH + (rowH - barH) / 2;
          return (
            <g key={it.label} opacity={hover === null || hover === i ? 1 : 0.55}>
              <text x={labelW - 10} y={yy + barH / 2} dy="0.32em" textAnchor="end" fontSize={12} fill="var(--ink)" className="tabular-nums">
                {it.label}
              </text>
              <path d={barPath(labelW, yy, w, barH, 4)} fill={color} />
              <text x={labelW + w + 8} y={yy + barH / 2} dy="0.32em" fontSize={12} fill="var(--ink-2)" className="tabular-nums">
                {formatValue(it.value)}
              </text>
              <rect
                x={0}
                y={i * rowH}
                width={width}
                height={rowH}
                fill="transparent"
                tabIndex={0}
                aria-label={`${it.label}: ${formatValue(it.value)}`}
                style={{ outline: 'none' }}
                onPointerMove={(e) => {
                  const rect = ref.current?.getBoundingClientRect();
                  setHover(i);
                  setTip({ x: e.clientX - (rect?.left ?? 0), y: e.clientY - (rect?.top ?? 0), title: it.label, rows: [{ name, color, value: formatValue(it.value) }] });
                }}
                onFocus={() => {
                  setHover(i);
                  setTip({ x: labelW + w, y: i * rowH, title: it.label, rows: [{ name, color, value: formatValue(it.value) }] });
                }}
                onBlur={() => { setTip(null); setHover(null); }}
              />
            </g>
          );
        })}
      </svg>
      <Tooltip state={tip} containerWidth={width} />
    </div>
  );
}

// ---------------------------------------------------------------- tall segmented bar (part-to-whole)

/** Text color inside a fill: near-black on yellow in light mode, white otherwise (palette rule). */
function insideInk(color: string): string {
  const dark = document.documentElement.dataset.theme === 'dark';
  return color === 'var(--series-4)' && !dark ? '#0b0b0b' : '#ffffff';
}

export function SegmentedBar({ parts }: { parts: { name: string; value: number; color: string }[] }) {
  const [ref, width] = useWidth<HTMLDivElement>();
  const [tip, setTip] = useState<TooltipState | null>(null);
  const total = parts.reduce((a, p) => a + p.value, 0);
  const visible = parts.filter((p) => p.value > 0);
  const gap = 2;
  const usable = width - gap * Math.max(visible.length - 1, 0);
  let x = 0;

  return (
    <div>
      <div ref={ref} className="relative" onPointerLeave={() => setTip(null)}>
        <svg width={width} height={28} role="img" aria-label={parts.map((p) => `${p.name} ${p.value}`).join(', ')}>
          {total === 0 && <rect x={0} y={0} width={width} height={28} rx={4} fill="var(--surface-2)" />}
          {visible.map((p) => {
            const w = (p.value / total) * usable;
            const share = `${Math.round((p.value / total) * 100)}%`;
            const fits = w >= share.length * 7 + 12;
            const x0 = x;
            x += w + gap;
            const rows = [{ name: p.name, color: p.color, value: `${p.value} (${share})` }];
            return (
              <g
                key={p.name}
                tabIndex={0}
                aria-label={`${p.name}: ${p.value} tasks, ${share}`}
                style={{ outline: 'none' }}
                onPointerMove={(e) => {
                  const rect = ref.current?.getBoundingClientRect();
                  setTip({ x: e.clientX - (rect?.left ?? 0), y: 34, title: p.name, rows });
                }}
                onFocus={() => setTip({ x: x0, y: 34, title: p.name, rows })}
                onBlur={() => setTip(null)}
              >
                <rect x={x0} y={0} width={w} height={28} rx={4} fill={p.color} />
                {fits && (
                  <text x={x0 + 8} y={14} dy="0.32em" fontSize={12} fontWeight={600} fill={insideInk(p.color)}>
                    {share}
                  </text>
                )}
              </g>
            );
          })}
        </svg>
        <Tooltip state={tip} containerWidth={width} />
      </div>
      <div className="mt-3">
        <Legend items={parts.map((p) => ({ name: `${p.name} · ${p.value}`, color: p.color }))} />
      </div>
    </div>
  );
}
