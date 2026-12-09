import { describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ChartFrame, DataTable, SegmentedBar } from './charts';
import { KeyValueEditor } from './KeyValueEditor';
import { Input, Select } from './ui';
import { AiAnswer } from '../pages/AiAssistantPage';
import { useState } from 'react';
import type { KeyValue } from '../lib/types';

describe('form fields', () => {
  it('default to full width and standard height', () => {
    render(<Input aria-label="a" />);
    expect(screen.getByLabelText('a')).toHaveClass('w-full', 'h-9');
  });

  it('let a caller-provided width or height replace the default instead of competing with it', () => {
    render(
      <>
        <Select aria-label="s" className="w-48" />
        <Input aria-label="i" className="h-8 min-w-[180px]" />
      </>,
    );
    const select = screen.getByLabelText('s');
    expect(select).toHaveClass('w-48', 'h-9');
    expect(select).not.toHaveClass('w-full');
    const input = screen.getByLabelText('i');
    expect(input).toHaveClass('h-8', 'w-full');
    expect(input).not.toHaveClass('h-9');
  });
});

describe('AiAnswer', () => {
  it('labels fallback answers so they are never mistaken for AI output', () => {
    render(<AiAnswer response={{ source: 'FALLBACK', content: '### 401 Unauthorized', notice: 'not AI analysis', redacted: false }} />);
    expect(screen.getByText(/Built-in explanation/)).toBeInTheDocument();
    expect(screen.getByText('not AI analysis')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: '401 Unauthorized' })).toBeInTheDocument();
  });

  it('shows the model for real AI answers and does not render raw HTML', () => {
    render(<AiAnswer response={{ source: 'AI', model: 'claude-opus-5-5', content: 'Hi <img src=x onerror=alert(1)>', redacted: true }} />);
    expect(screen.getByText(/claude-opus-5-5/)).toBeInTheDocument();
    expect(screen.getByText(/Secrets redacted/)).toBeInTheDocument();
    expect(document.querySelector('img')).toBeNull();
  });
});

describe('ChartFrame', () => {
  it('switches between the chart and its table view', async () => {
    render(
      <ChartFrame title="Tasks" table={<DataTable columns={['Status', 'Tasks']} rows={[['Done', 3]]} />}>
        <SegmentedBar parts={[{ name: 'Done', value: 3, color: 'var(--series-1)' }, { name: 'To Do', value: 1, color: 'var(--series-2)' }]} />
      </ChartFrame>,
    );
    expect(screen.getByRole('img')).toBeInTheDocument();
    expect(screen.getByText('Done · 3')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'table' }));
    expect(screen.getByRole('table')).toBeInTheDocument();
    expect(screen.getByRole('cell', { name: 'Done' })).toBeInTheDocument();
  });
});

function EditorHarness() {
  const [rows, setRows] = useState<KeyValue[]>([]);
  return (
    <>
      <KeyValueEditor rows={rows} onChange={setRows} />
      <output data-testid="rows">{JSON.stringify(rows)}</output>
    </>
  );
}

describe('KeyValueEditor', () => {
  it('adds a row when typing into the trailing blank row and removes rows', async () => {
    render(<EditorHarness />);
    await userEvent.type(screen.getAllByLabelText('Key')[0], 'X-Trace');
    expect(screen.getByTestId('rows').textContent).toBe('[{"key":"X-Trace","value":"","enabled":true}]');
    expect(screen.getAllByLabelText('Key')).toHaveLength(2);
    await userEvent.click(screen.getAllByLabelText('Remove row')[0]);
    expect(screen.getByTestId('rows').textContent).toBe('[]');
  });
});
