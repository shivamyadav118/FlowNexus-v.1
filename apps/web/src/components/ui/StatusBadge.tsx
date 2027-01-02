import React from 'react';

export type BadgeTone = 'neutral' | 'green' | 'amber' | 'blue' | 'red';

interface StatusBadgeProps {
  label: string;
  tone?: BadgeTone;
}

export function StatusBadge({ label, tone = 'neutral' }: StatusBadgeProps) {
  const cls = tone === 'neutral' ? 'fn-status' : `fn-status ${tone}`;
  return <span className={cls}>{label}</span>;
}

export function toneFromStatus(status?: string | null): BadgeTone {
  const s = (status ?? '').toUpperCase();
  if (['ACTIVE', 'COMPLETED', 'PASS', 'QC_PASSED', 'PUBLISHED', 'IN_STOCK', 'READY_FOR_DISPATCH'].includes(s)) {
    return 'green';
  }
  if (['PENDING', 'PENDING_ACTIVATION', 'AWAITING_QC', 'AWAITING_PROCUREMENT', 'LOW_STOCK', 'WARNING', 'REVIEW'].includes(s)) {
    return 'amber';
  }
  if (['IN_PROGRESS', 'IN_PRODUCTION', 'SCHEDULED', 'MATERIALS_RESERVED', 'PROCESSING', 'DRAFT', 'CUSTOM', 'CLAIMED'].includes(s)) {
    return 'blue';
  }
  if (['REJECTED', 'FAILED', 'BREACHED', 'CANCELLED', 'SUSPENDED', 'QUARANTINED', 'ARCHIVED', 'COMPENSATION_FAILED'].includes(s)) {
    return 'red';
  }
  return 'neutral';
}
