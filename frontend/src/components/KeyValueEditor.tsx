import { Trash2 } from 'lucide-react';
import type { KeyValue } from '../lib/types';
import { Input } from './ui';

/** Editable key/value rows (headers, query params). A blank row at the end lets you add more. */
export function KeyValueEditor({
  rows,
  onChange,
  keyPlaceholder = 'Key',
  valuePlaceholder = 'Value',
}: {
  rows: KeyValue[];
  onChange: (rows: KeyValue[]) => void;
  keyPlaceholder?: string;
  valuePlaceholder?: string;
}) {
  const display = [...rows, { key: '', value: '', enabled: true }];
  const update = (i: number, patch: Partial<KeyValue>) => {
    const next = display.map((r, idx) => (idx === i ? { ...r, ...patch } : r));
    onChange(next.filter((r, idx) => idx < next.length - 1 || r.key !== '' || r.value !== ''));
  };
  return (
    <div className="space-y-1.5">
      {display.map((r, i) => {
        const isNew = i === display.length - 1;
        return (
          <div key={i} className="flex items-center gap-2">
            <input
              type="checkbox"
              className="size-4 accent-[var(--accent)]"
              checked={r.enabled}
              disabled={isNew}
              onChange={(e) => update(i, { enabled: e.target.checked })}
              aria-label={`Enable ${r.key || 'row'}`}
            />
            <Input className="h-8 flex-1 font-mono text-xs" placeholder={keyPlaceholder} value={r.key} onChange={(e) => update(i, { key: e.target.value })} aria-label="Key" />
            <Input className="h-8 flex-[2] font-mono text-xs" placeholder={valuePlaceholder} value={r.value} onChange={(e) => update(i, { value: e.target.value })} aria-label="Value" />
            <button
              className="rounded p-1.5 text-ink-2 hover:bg-surface-2 hover:text-critical disabled:invisible"
              disabled={isNew}
              onClick={() => onChange(rows.filter((_, idx) => idx !== i))}
              aria-label="Remove row"
            >
              <Trash2 className="size-3.5" />
            </button>
          </div>
        );
      })}
    </div>
  );
}
