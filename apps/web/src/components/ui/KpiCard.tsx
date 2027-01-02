import React from 'react';
import { StatusBadge, BadgeTone } from './StatusBadge';

interface KpiCardProps {
  label: string;
  value: string | number;
  delta?: string;
  badge?: { label: string; tone: BadgeTone };
}

export function KpiCard({ label, value, delta, badge }: KpiCardProps) {
  return (
    <div className="fn-panel">
      <div className="fn-label">{label}</div>
      <div className="fn-metric">{value}</div>
      {delta && <span className="fn-up">{delta}</span>}
      {badge && <StatusBadge label={badge.label} tone={badge.tone} />}
    </div>
  );
}
