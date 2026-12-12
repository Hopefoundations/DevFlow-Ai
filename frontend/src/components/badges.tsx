import type { WebhookEventStatus } from '../lib/types';
import { titleCase } from '../lib/format';
import { Badge } from './ui';

export function StatusCodeBadge({ code, success, text, compact }: { code?: number; success: boolean; text?: string; compact?: boolean }) {
  if (code === undefined || code === null) return <Badge tone="critical">{compact ? 'ERR' : 'No response'}</Badge>;
  const tone = success ? 'good' : code >= 500 ? 'critical' : 'warning';
  return <Badge tone={tone} className="tabular-nums">{code}{!compact && text ? ` ${text}` : ''}</Badge>;
}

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
