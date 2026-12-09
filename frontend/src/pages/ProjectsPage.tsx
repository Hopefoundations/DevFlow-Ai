import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router';
import { FolderKanban, Pencil, Plus, Trash2 } from 'lucide-react';
import { api, errorMessage } from '../lib/api';
import type { Activity, Member, PageResponse, Project, ProjectStatus } from '../lib/types';
import { atLeast, PROJECT_STATUSES, TASK_STATUSES } from '../lib/types';
import { useCurrentWorkspace } from '../workspace/WorkspaceProvider';
import { useToast } from '../components/toast';
import {
  Badge,
  Button,
  ConfirmDialog,
  EmptyState,
  Field,
  Input,
  Modal,
  PageHeader,
  QueryState,
  Select,
  Tabs,
  Textarea,
} from '../components/ui';
import { timeAgo, titleCase } from '../lib/format';

const statusTone: Record<ProjectStatus, 'neutral' | 'accent' | 'good' | 'warning'> = {
  PLANNED: 'neutral',
  ACTIVE: 'accent',
  ON_HOLD: 'warning',
  COMPLETED: 'good',
  ARCHIVED: 'neutral',
};

interface ProjectMember { id: string; user: { id: string; displayName: string; email: string }; role: 'LEAD' | 'MEMBER'; addedAt: string }

export function ProjectsPage() {
  const ws = useCurrentWorkspace();
  const canEdit = atLeast(ws.myRole, 'MEMBER');
  const [editing, setEditing] = useState<Project | 'new' | null>(null);
  const [open, setOpen] = useState<Project | null>(null);
  const projects = useQuery({
    queryKey: ['projects', ws.id],
    queryFn: async () => (await api.get<Project[]>(`/workspaces/${ws.id}/projects`)).data,
  });

  return (
    <>
      <PageHeader
        title="Projects"
        description="Group related tasks and track progress."
        actions={canEdit && <Button variant="primary" icon={<Plus className="size-4" />} onClick={() => setEditing('new')}>New project</Button>}
      />
      <QueryState query={projects} loadingLabel="Loading projects…">
        {(list) =>
          list.length === 0 ? (
            <EmptyState
              icon={<FolderKanban className="size-8" />}
              title="No projects yet"
              description="Projects hold your Kanban tasks. Create one to get started."
              action={canEdit && <Button variant="primary" onClick={() => setEditing('new')}>Create a project</Button>}
            />
          ) : (
            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-3">
              {list.map((p) => {
                const done = p.taskCounts.DONE ?? 0;
                const pct = p.totalTasks ? Math.round((done / p.totalTasks) * 100) : 0;
                return (
                  <button
                    key={p.id}
                    onClick={() => setOpen(p)}
                    className="rounded-xl border border-line bg-surface p-5 text-left transition hover:border-axis"
                  >
                    <div className="flex items-start justify-between gap-2">
                      <h2 className="font-semibold">{p.name}</h2>
                      <Badge tone={statusTone[p.status]}>{titleCase(p.status)}</Badge>
                    </div>
                    <p className="mt-1 line-clamp-2 min-h-[2.5rem] text-sm text-ink-2">{p.description || 'No description'}</p>
                    <div className="mt-4">
                      <div className="flex justify-between text-xs text-ink-2">
                        <span>{done} of {p.totalTasks} tasks done</span>
                        <span>{pct}%</span>
                      </div>
                      <div className="mt-1.5 h-2 rounded-full bg-accent/15" aria-hidden>
                        <div className="h-2 rounded-full bg-accent" style={{ width: `${pct}%` }} />
                      </div>
                    </div>
                  </button>
                );
              })}
            </div>
          )
        }
      </QueryState>
      {editing && <ProjectForm project={editing === 'new' ? null : editing} onClose={() => setEditing(null)} />}
      {open && (
        <ProjectDetail
          project={projects.data?.find((p) => p.id === open.id) ?? open}
          onClose={() => setOpen(null)}
          onEdit={(p) => { setOpen(null); setEditing(p); }}
        />
      )}
    </>
  );
}

function ProjectForm({ project, onClose }: { project: Project | null; onClose: () => void }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const [name, setName] = useState(project?.name ?? '');
  const [description, setDescription] = useState(project?.description ?? '');
  const [status, setStatus] = useState<ProjectStatus>(project?.status ?? 'ACTIVE');
  const save = useMutation({
    mutationFn: () => {
      const body = { name: name.trim(), description, status };
      return project ? api.patch(`/workspaces/${ws.id}/projects/${project.id}`, body) : api.post(`/workspaces/${ws.id}/projects`, body);
    },
    onSuccess: () => {
      toast.success(project ? 'Project updated' : 'Project created');
      void qc.invalidateQueries({ queryKey: ['projects', ws.id] });
      onClose();
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  return (
    <Modal
      open
      onClose={onClose}
      title={project ? 'Edit project' : 'New project'}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" loading={save.isPending} disabled={!name.trim()} onClick={() => save.mutate()}>
            {project ? 'Save changes' : 'Create project'}
          </Button>
        </>
      }
    >
      <form className="space-y-4" onSubmit={(e) => { e.preventDefault(); save.mutate(); }}>
        <Field label="Name" htmlFor="p-name">
          <Input id="p-name" required maxLength={120} autoFocus value={name} onChange={(e) => setName(e.target.value)} />
        </Field>
        <Field label="Description" htmlFor="p-desc">
          <Textarea id="p-desc" rows={3} maxLength={4000} value={description} onChange={(e) => setDescription(e.target.value)} />
        </Field>
        <Field label="Status" htmlFor="p-status">
          <Select id="p-status" value={status} onChange={(e) => setStatus(e.target.value as ProjectStatus)}>
            {PROJECT_STATUSES.map((s) => <option key={s} value={s}>{titleCase(s)}</option>)}
          </Select>
        </Field>
      </form>
    </Modal>
  );
}

function ProjectDetail({ project, onClose, onEdit }: { project: Project; onClose: () => void; onEdit: (p: Project) => void }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const [tab, setTab] = useState<'overview' | 'members' | 'activity'>('overview');
  const [confirmDelete, setConfirmDelete] = useState(false);
  const base = `/workspaces/${ws.id}/projects/${project.id}`;

  const remove = useMutation({
    mutationFn: () => api.delete(base),
    onSuccess: () => {
      toast.success('Project deleted');
      void qc.invalidateQueries({ queryKey: ['projects', ws.id] });
      void qc.invalidateQueries({ queryKey: ['tasks', ws.id] });
      onClose();
    },
    onError: (e) => toast.error(errorMessage(e)),
  });

  return (
    <Modal open onClose={onClose} title={project.name} wide>
      <div className="mb-4 flex flex-wrap items-center gap-2">
        <Badge tone={statusTone[project.status]}>{titleCase(project.status)}</Badge>
        <span className="text-xs text-ink-2">Created by {project.createdBy?.displayName ?? 'unknown'} · updated {timeAgo(project.updatedAt)}</span>
        <div className="ml-auto flex gap-2">
          <Link to={`/tasks?project=${project.id}`} className="inline-flex h-8 items-center rounded-md bg-accent px-3 text-xs font-medium text-white hover:brightness-110">
            Open board
          </Link>
          {atLeast(ws.myRole, 'MEMBER') && <Button size="sm" icon={<Pencil className="size-3.5" />} onClick={() => onEdit(project)}>Edit</Button>}
          {atLeast(ws.myRole, 'ADMIN') && <Button size="sm" variant="ghost" icon={<Trash2 className="size-3.5" />} onClick={() => setConfirmDelete(true)}>Delete</Button>}
        </div>
      </div>
      <Tabs
        value={tab}
        onChange={setTab}
        tabs={[
          { value: 'overview', label: 'Overview' },
          { value: 'members', label: 'Members' },
          { value: 'activity', label: 'Activity' },
        ]}
      />
      <div className="pt-4">
        {tab === 'overview' && (
          <div className="space-y-4">
            <p className="text-sm whitespace-pre-wrap text-ink-2">{project.description || 'No description.'}</p>
            <dl className="grid grid-cols-5 gap-2">
              {TASK_STATUSES.map((s) => (
                <div key={s.value} className="rounded-lg bg-surface-2 px-3 py-2">
                  <dt className="text-xs text-ink-2">{s.label}</dt>
                  <dd className="text-lg font-semibold">{project.taskCounts[s.value] ?? 0}</dd>
                </div>
              ))}
            </dl>
          </div>
        )}
        {tab === 'members' && <ProjectMembers base={base} />}
        {tab === 'activity' && <ProjectActivity base={base} />}
      </div>
      <ConfirmDialog
        open={confirmDelete}
        title="Delete project?"
        message={<>This deletes <strong>{project.name}</strong> and all of its {project.totalTasks} task(s).</>}
        loading={remove.isPending}
        onConfirm={() => remove.mutate()}
        onClose={() => setConfirmDelete(false)}
      />
    </Modal>
  );
}

function ProjectMembers({ base }: { base: string }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const [userId, setUserId] = useState('');
  const [role, setRole] = useState<'LEAD' | 'MEMBER'>('MEMBER');
  const canEdit = atLeast(ws.myRole, 'MEMBER');
  const members = useQuery({ queryKey: ['project-members', base], queryFn: async () => (await api.get<ProjectMember[]>(`${base}/members`)).data });
  const wsMembers = useQuery({ queryKey: ['workspace-members', ws.id], queryFn: async () => (await api.get<Member[]>(`/workspaces/${ws.id}/members`)).data });
  const add = useMutation({
    mutationFn: () => api.post(`${base}/members`, { userId, role }),
    onSuccess: () => {
      toast.success('Member added to project');
      setUserId('');
      void qc.invalidateQueries({ queryKey: ['project-members', base] });
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const remove = useMutation({
    mutationFn: (id: string) => api.delete(`${base}/members/${id}`),
    onSuccess: () => void qc.invalidateQueries({ queryKey: ['project-members', base] }),
    onError: (e) => toast.error(errorMessage(e)),
  });
  const existing = new Set(members.data?.map((m) => m.user.id));
  const candidates = (wsMembers.data ?? []).filter((m) => !existing.has(m.user.id));

  return (
    <div className="space-y-4">
      {canEdit && (
        <div className="flex flex-wrap gap-2">
          <Select className="min-w-[200px] flex-1" value={userId} onChange={(e) => setUserId(e.target.value)} aria-label="Workspace member">
            <option value="">Choose a workspace member…</option>
            {candidates.map((m) => <option key={m.user.id} value={m.user.id}>{m.user.displayName} ({m.user.email})</option>)}
          </Select>
          <Select className="w-28" value={role} onChange={(e) => setRole(e.target.value as 'LEAD' | 'MEMBER')} aria-label="Project role">
            <option value="MEMBER">Member</option>
            <option value="LEAD">Lead</option>
          </Select>
          <Button variant="primary" disabled={!userId} loading={add.isPending} onClick={() => add.mutate()}>Add</Button>
        </div>
      )}
      <QueryState query={members}>
        {(list) =>
          list.length === 0 ? (
            <p className="text-sm text-ink-2">No project members yet. Every workspace member can still see and work on this project.</p>
          ) : (
            <ul className="divide-y divide-line rounded-lg border border-line">
              {list.map((m) => (
                <li key={m.id} className="flex items-center gap-3 px-4 py-2.5 text-sm">
                  <span className="flex-1">{m.user.displayName} <span className="text-ink-2">· {m.user.email}</span></span>
                  <Badge tone={m.role === 'LEAD' ? 'accent' : 'neutral'}>{titleCase(m.role)}</Badge>
                  {canEdit && <Button size="sm" variant="ghost" onClick={() => remove.mutate(m.id)}>Remove</Button>}
                </li>
              ))}
            </ul>
          )
        }
      </QueryState>
    </div>
  );
}

function ProjectActivity({ base }: { base: string }) {
  const activity = useQuery({
    queryKey: ['project-activity', base],
    queryFn: async () => (await api.get<PageResponse<Activity>>(`${base}/activity?size=50`)).data,
  });
  return (
    <QueryState query={activity}>
      {(page) =>
        page.items.length === 0 ? (
          <p className="text-sm text-ink-2">No activity yet.</p>
        ) : (
          <ul className="space-y-2">
            {page.items.map((a) => (
              <li key={a.id} className="flex gap-3 text-sm">
                <span className="flex-1"><span className="font-medium">{a.actor?.displayName ?? 'System'}</span> <span className="text-ink-2">{a.summary}</span></span>
                <span className="shrink-0 text-xs text-ink-2">{timeAgo(a.createdAt)}</span>
              </li>
            ))}
          </ul>
        )
      }
    </QueryState>
  );
}
