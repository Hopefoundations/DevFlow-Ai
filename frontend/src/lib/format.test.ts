import { describe, expect, it } from 'vitest';
import { formatBytes, formatCount, formatMs, isOverdue, prettyJson, timeAgo, titleCase } from './format';
import { niceTicks } from '../components/charts';
import { atLeast } from './types';

describe('format helpers', () => {
  it('formats counts in full below 10,000 and compact above', () => {
    expect(formatCount(1284)).toBe('1,284');
    expect(formatCount(12_900)).toBe('12.9K');
  });

  it('formats bytes and durations', () => {
    expect(formatBytes(512)).toBe('512 B');
    expect(formatBytes(2048)).toBe('2.0 KB');
    expect(formatBytes(1048576)).toBe('1.00 MB');
    expect(formatMs(87)).toBe('87 ms');
    expect(formatMs(1530)).toBe('1.53 s');
  });

  it('describes relative times', () => {
    const now = new Date('2026-12-09T12:00:00Z');
    expect(timeAgo('2026-12-09T11:59:50Z', now)).toBe('just now');
    expect(timeAgo('2026-12-09T11:55:00Z', now)).toBe('5 minutes ago');
    expect(timeAgo(undefined, now)).toBe('—');
  });

  it('detects overdue calendar dates without timezone drift', () => {
    const today = new Date(2026, 11, 9);
    expect(isOverdue('2026-12-08', today)).toBe(true);
    expect(isOverdue('2026-12-09', today)).toBe(false);
    expect(isOverdue(undefined, today)).toBe(false);
  });

  it('pretty-prints JSON and leaves other text alone', () => {
    expect(prettyJson('{"a":1}')).toBe('{\n  "a": 1\n}');
    expect(prettyJson('not json')).toBe('not json');
  });

  it('title-cases enum names', () => {
    expect(titleCase('IN_PROGRESS')).toBe('In Progress');
  });
});

describe('chart ticks', () => {
  it('produces clean, round tick values that cover the max', () => {
    expect(niceTicks(87)).toEqual([0, 25, 50, 75, 100]);
    expect(niceTicks(4)).toEqual([0, 1, 2, 3, 4]);
    expect(niceTicks(0)).toEqual([0, 1]);
    const t = niceTicks(12_345);
    expect(t[t.length - 1]).toBeGreaterThanOrEqual(12_345);
  });
});

describe('workspace roles', () => {
  it('compares roles by rank', () => {
    expect(atLeast('ADMIN', 'MEMBER')).toBe(true);
    expect(atLeast('VIEWER', 'MEMBER')).toBe(false);
    expect(atLeast(undefined, 'VIEWER')).toBe(false);
  });
});
