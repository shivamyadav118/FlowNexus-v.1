import React from 'react';

interface PanelProps {
  title?: string;
  subtitle?: string;
  actions?: React.ReactNode;
  children: React.ReactNode;
  style?: React.CSSProperties;
}

export function Panel({ title, subtitle, actions, children, style }: PanelProps) {
  return (
    <div className="fn-panel" style={style}>
      {(title || actions) && (
        <div className="fn-panel-head">
          <div>
            {title && <h2>{title}</h2>}
            {subtitle && <p className="fn-muted" style={{ marginTop: 2 }}>{subtitle}</p>}
          </div>
          {actions}
        </div>
      )}
      {children}
    </div>
  );
}
