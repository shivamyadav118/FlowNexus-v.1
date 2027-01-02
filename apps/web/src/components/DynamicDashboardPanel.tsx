import React, { useCallback, useEffect, useState } from 'react';
import {
  addDashboardWidget,
  createDynamicDashboard,
  DynamicDashboardItem,
  DynamicWidgetDataItem,
  fetchDynamicDashboardData,
  fetchDynamicDashboards,
  fetchRegisteredWidgetTypes,
} from '../api/client';

interface DynamicDashboardPanelProps {
  token: string;
  onNotice: (msg: string) => void;
  onError: (msg: string) => void;
}

export function DynamicDashboardPanel({ token, onNotice, onError }: DynamicDashboardPanelProps) {
  const [dashboards, setDashboards] = useState<DynamicDashboardItem[]>([]);
  const [widgetTypes, setWidgetTypes] = useState<string[]>([]);
  const [selectedId, setSelectedId] = useState<string>('');
  const [widgets, setWidgets] = useState<DynamicWidgetDataItem[]>([]);
  const [newName, setNewName] = useState('');
  const [widgetType, setWidgetType] = useState('ORG_STRUCTURE_KPI');
  const [widgetTitle, setWidgetTitle] = useState('');

  const loadDashboards = useCallback(async () => {
    try {
      const [boards, types] = await Promise.all([
        fetchDynamicDashboards(token),
        fetchRegisteredWidgetTypes(token),
      ]);
      const arr = Array.isArray(boards) ? boards : [];
      setDashboards(arr);
      setWidgetTypes(Array.isArray(types) ? types : []);
      if (arr.length > 0 && !selectedId) setSelectedId(arr[0].id);
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to load dynamic dashboards');
    }
  }, [token, selectedId, onError]);

  useEffect(() => {
    void loadDashboards();
  }, [loadDashboards]);

  useEffect(() => {
    if (!selectedId) {
      setWidgets([]);
      return;
    }
    void fetchDynamicDashboardData(token, selectedId)
      .then((list) => setWidgets(Array.isArray(list) ? list : []))
      .catch(() => setWidgets([]));
  }, [token, selectedId]);

  return (
    <div style={{ display: 'grid', gap: 16 }}>
      <div className="card">
        <div className="card-title">
          <span>Dynamic Dashboards (SPI-Backed)</span>
          <span className="status-chip">{widgetTypes.length} SPI providers</span>
        </div>
        <form
          className="inline-form"
          onSubmit={async (e) => {
            e.preventDefault();
            try {
              const created = await createDynamicDashboard(token, { name: newName });
              setNewName('');
              setSelectedId(created.id);
              onNotice(`Created dynamic dashboard "${created.name}".`);
              await loadDashboards();
            } catch (err) {
              onError(err instanceof Error ? err.message : 'Failed to create dashboard');
            }
          }}
        >
          <input id="dyn-board-name" name="newBoardName" aria-label="New dashboard name" value={newName} onChange={(e) => setNewName(e.target.value)} placeholder="New dashboard name" required />
          <button type="submit" className="btn-primary">+ Create Dashboard</button>
        </form>

        {dashboards.length > 0 && (
          <div className="action-row" style={{ gap: 8, marginTop: 12 }}>
            <label htmlFor="dyn-active-board">Active Board:</label>
            <select id="dyn-active-board" name="selectedDashboardId" value={selectedId} onChange={(e) => setSelectedId(e.target.value)}>
              {dashboards.map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
            </select>
          </div>
        )}
      </div>

      {selectedId && (
        <div className="card">
          <div className="card-title"><span>Widgets</span></div>
          <form
            className="inline-form"
            onSubmit={async (e) => {
              e.preventDefault();
              try {
                await addDashboardWidget(token, selectedId, {
                  widgetType,
                  title: widgetTitle,
                  positionOrder: widgets.length + 1,
                });
                setWidgetTitle('');
                const refreshed = await fetchDynamicDashboardData(token, selectedId);
                setWidgets(Array.isArray(refreshed) ? refreshed : []);
                onNotice('Added widget.');
              } catch (err) {
                onError(err instanceof Error ? err.message : 'Failed to add widget');
              }
            }}
          >
            <select id="dyn-widget-type" name="widgetType" aria-label="Widget type" value={widgetType} onChange={(e) => setWidgetType(e.target.value)}>
              {widgetTypes.map((wt) => <option key={wt} value={wt}>{wt}</option>)}
            </select>
            <input id="dyn-widget-title" name="widgetTitle" aria-label="Widget title" value={widgetTitle} onChange={(e) => setWidgetTitle(e.target.value)} placeholder="Widget title" required />
            <button type="submit" className="btn-primary">+ Add Widget</button>
          </form>

          <div className="kpi-grid" style={{ marginTop: 14 }}>
            {widgets.map((w) => (
              <div key={w.id} className="card">
                <div className="kpi-label">{w.title} ({w.widgetType})</div>
                <pre style={{ fontSize: 12, margin: '8px 0 0', whiteSpace: 'pre-wrap' }}>
                  {JSON.stringify(w.data, null, 2)}
                </pre>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
