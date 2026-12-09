import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '../lib/api';
import type { Workspace } from '../lib/types';

interface WorkspaceContextValue {
  workspaces: Workspace[];
  current: Workspace | null;
  isLoading: boolean;
  error: unknown;
  select: (id: string) => void;
}

const WorkspaceContext = createContext<WorkspaceContextValue | null>(null);
const STORAGE_KEY = 'devflow-workspace';

export function WorkspaceProvider({ children }: { children: ReactNode }) {
  const [selectedId, setSelectedId] = useState<string | null>(() => localStorage.getItem(STORAGE_KEY));
  const query = useQuery({
    queryKey: ['workspaces'],
    queryFn: async () => (await api.get<Workspace[]>('/workspaces')).data,
  });

  const workspaces = useMemo(() => query.data ?? [], [query.data]);
  const current = workspaces.find((w) => w.id === selectedId) ?? workspaces[0] ?? null;

  useEffect(() => {
    if (current && current.id !== selectedId) {
      setSelectedId(current.id);
      localStorage.setItem(STORAGE_KEY, current.id);
    }
  }, [current, selectedId]);

  const select = useCallback((id: string) => {
    localStorage.setItem(STORAGE_KEY, id);
    setSelectedId(id);
  }, []);

  return (
    <WorkspaceContext.Provider value={{ workspaces, current, isLoading: query.isLoading, error: query.error, select }}>
      {children}
    </WorkspaceContext.Provider>
  );
}

export function useWorkspace() {
  const ctx = useContext(WorkspaceContext);
  if (!ctx) throw new Error('useWorkspace must be used inside WorkspaceProvider');
  return ctx;
}

/** The current workspace; only call inside pages rendered after the layout has ensured one exists. */
export function useCurrentWorkspace(): Workspace {
  const { current } = useWorkspace();
  if (!current) throw new Error('No workspace selected');
  return current;
}
