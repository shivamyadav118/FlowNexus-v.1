import React from 'react';

interface DrawerModalProps {
  open: boolean;
  title: string;
  onClose: () => void;
  children: React.ReactNode;
}

export function DrawerModal({ open, title, onClose, children }: DrawerModalProps) {
  if (!open) return null;
  return (
    <div className="fn-modal-backdrop" role="dialog" aria-modal="true" aria-label={title}>
      <div className="fn-modal">
        <div className="fn-panel-head">
          <h2>{title}</h2>
          <button type="button" className="fn-btn fn-btn-small" onClick={onClose}>
            Close
          </button>
        </div>
        {children}
      </div>
    </div>
  );
}
