import { useMemo, useState, type DragEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useSearchParams } from 'react-router';
import { CalendarClock, GitPullRequest, MessageSquare, Plus, Search, Trash2, CircleDot } from 'lucide-react';
import { api, errorMessage, qs } from '../lib/api';
import type { Comment, GithubConnection, GithubRepo, Member, Project, Task, TaskPriority, TaskStatus } from '../lib/types';
import { atLeast, TASK_PRIORITIES, TASK_STATUSES } from '../lib/types';
import { useAuth } from '../auth/AuthProvider';
import { useCurrentWorkspace } from '../workspace/WorkspaceProvider';
import { useToast } from '../components/toast';
import {
  Badge,
  Button,
  ConfirmDialog,
  cx,
  EmptyState,
  ErrorState,
  Field,
  Input,
  Modal,
  PageHeader,
  Select,
  Spinner,
  Textarea,
} from '../components/ui';
import { formatDate, isOverdue, timeAgo, titleCase } from '../lib/format';

const priorityTone: Record<TaskPriority, 'neutral' | 'accent' | 'warning' | 'critical'> = {
  LOW: 'neutral',
  MEDIUM: 'accent',
  HIGH: 'warning',
  URGENT: 'critical',
};

export function PriorityBadge({ p }: { p: TaskPriority }) {
  return <Badge tone={priorityTone[p]}>{titleCase(p)}</Badge>;
}

function useWorkspaceData() {
  const ws = useCurrentWorkspace();
  const projects = useQuery({ queryKey: ['projects', ws.id], queryFn: async () => (await api.get<Project[]>(`/workspaces/${ws.id}/projects`)).data });
  const members = useQuery({ queryKey: ['workspace-members', ws.id], queryFn: async () => (await api.get<Member[]>(`/workspaces/${ws.id}/members`)).data });
  return { ws, projects: projects.data ?? [], members: members.data ?? [] };
}

export function TasksPage() {
  const { ws, projects, members } = useWorkspaceData();
  const qc = useQueryClient();
  const toast = useToast();
  const [params, setParams] = useSearchParams();
  const projectId = params.get('project') ?? '';
  const [priority, setPriority] = useState('');
  const [assignee, setAssignee] = useState('');
  const [q, setQ] = useState('');
  const [creating, setCreating] = useState<TaskStatus | null>(null);
  const [openId, setOpenId] = useState<string | null>(null);
  const [dragId, setDragId] = useState<string | null>(null);
  const [drop, setDrop] = useState<{ status: TaskStatus; index: number } | null>(null);
  const canEdit = atLeast(ws.myRole, 'MEMBER');

  const filters = {
    projectId: projectId || undefined,
    priority: priority || undefined,
    assigneeId: assignee && assignee !== 'none' ? assignee : undefined,
    unassigned: assignee === 'none' ? true : undefined,
    q: q.trim() || undefined,
  };
  const key = ['tasks', ws.id, filters];
  const tasks = useQuery({
    queryKey: key,
    queryFn: async () => (await api.get<Task[]>(`/workspaces/${ws.id}/tasks${qs(filters)}`)).data,
    placeholderData: (prev) => prev,
  });

  const columns = useMemo(() => {
    const map = new Map<TaskStatus, Task[]>(TASK_STATUSES.map((s) => [s.value, []]));
    for (const t of tasks.data ?? []) map.get(t.status)?.push(t);
    for (const list of map.values()) list.sort((a, b) => a.position - b.position || a.createdAt.localeCompare(b.createdAt));
    return map;
  }, [tasks.data]);

  const move = useMutation({
    mutationFn: ({ id, status, position }: { id: string; status: TaskStatus; position: number }) =>
      api.patch(`/workspaces/${ws.id}/tasks/${id}/move`, { status, position }),
    onError: (e) => toast.error(errorMessage(e)),
    onSettled: () => {
      void qc.invalidateQueries({ queryKey: ['tasks', ws.id] });
      void qc.invalidateQueries({ queryKey: ['dashboard', ws.id] });
      void qc.invalidateQueries({ queryKey: ['projects', ws.id] });
    },
  });

  const onDrop = (status: TaskStatus) => {
    const task = tasks.data?.find((t) => t.id === dragId);
    const target = drop?.status === status ? drop.index : columns.get(status)!.length;
    setDragId(null);
    setDrop(null);
    if (!task) return;
    const above = columns.get(status)!.slice(0, target).filter((t) => t.id !== task.id);
    // The backend orders tasks per project, so its position counts same-project cards above the drop point.
    const position = above.filter((t) => t.projectId === task.projectId).length;
    // Optimistic update: rebuild the target column in its new order so the card moves instantly.
    const reordered = [...above, { ...task, status }, ...columns.get(status)!.slice(target).filter((t) => t.id !== task.id)];
    const renumbered = new Map(reordered.map((t, i) => [t.id, { ...t, position: i }]));
    qc.setQueryData<Task[]>(key, (old) => old?.map((t) => renumbered.get(t.id) ?? t));
    move.mutate({ id: task.id, status, position });
  };

  const onCardDragOver = (e: DragEvent, status: TaskStatus, index: number) => {
    e.preventDefault();
    const rect = (e.currentTarget as HTMLElement).getBoundingClientRect();
    const after = e.clientY > rect.top + rect.height / 2;
    setDrop({ status, index: index + (after ? 1 : 0) });
  };

  return (
    <>
      <PageHeader
        title="Tasks"
        description={canEdit ? 'Drag cards between columns to update their status, or open a card to change it.' : 'You have read-only access in this workspace.'}
        actions={
          canEdit && (
            <Button variant="primary" icon={<Plus className="size-4" />} disabled={projects.length === 0} onClick={() => setCreating('TODO')}>
              New task
            </Button>
          )
        }
      />

      <div className="mb-4 flex flex-wrap items-center gap-2">
        <Select
          className="w-48"
          aria-label="Filter by project"
          value={projectId}
          onChange={(e) => setParams(e.target.value ? { project: e.target.value } : {})}
        >
          <option value="">All projects</option>
          {projects.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
        </Select>
        <Select className="w-36" aria-label="Filter by priority" value={priority} onChange={(e) => setPriority(e.target.value)}>
          <option value="">Any priority</option>
          {TASK_PRIORITIES.map((p) => <option key={p} value={p}>{titleCase(p)}</option>)}
        </Select>
        <Select className="w-44" aria-label="Filter by assignee" value={assignee} onChange={(e) => setAssignee(e.target.value)}>
          <option value="">Anyone</option>
          <option value="none">Unassigned</option>
          {members.map((m) => <option key={m.user.id} value={m.user.id}>{m.user.displayName}</option>)}
        </Select>
        <div className="relative min-w-[180px] flex-1">
          <Search className="absolute top-2.5 left-2.5 size-4 text-ink-2" aria-hidden />
          <Input className="pl-8" placeholder="Search tasks…" aria-label="Search tasks" value={q} onChange={(e) => setQ(e.target.value)} />
        </div>
      </div>

      {projects.length === 0 && !tasks.isLoading ? (
        <EmptyState title="Create a project first" description="Tasks belong to projects. Head to Projects to create one." />
      ) : tasks.isLoading ? (
        <Spinner label="Loading board…" />
      ) : tasks.error ? (
        <ErrorState error={tasks.error} onRetry={() => tasks.refetch()} />
      ) : (
        <div className={cx('grid gap-3 overflow-x-auto pb-4 transition-opacity', tasks.isFetching && 'opacity-80')} style={{ gridTemplateColumns: 'repeat(5, minmax(180px, 1fr))' }}>
          {TASK_STATUSES.map(({ value: status, label }) => {
            const list = columns.get(status)!;
            return (
              <section
                key={status}
                aria-label={label}
                className={cx('flex min-h-[420px] flex-col rounded-xl border bg-surface-2/60 p-2', drop?.status === status ? 'border-accent' : 'border-line')}
                onDragOver={(e) => {
                  if (!dragId) return;
                  e.preventDefault();
                  if (drop?.status !== status && list.length === 0) setDrop({ status, index: 0 });
                }}
                onDrop={(e) => {
                  e.preventDefault();
                  onDrop(status);
                }}
              >
                <header className="flex items-center justify-between px-2 py-1.5">
                  <h2 className="text-sm font-semibold">{label}</h2>
                  <span className="text-xs text-ink-2 tabular-nums">{list.length}</span>
                </header>
                <div className="flex flex-1 flex-col gap-2" onDragOver={(e) => { if (dragId && e.target === e.currentTarget) { e.preventDefault(); setDrop({ status, index: list.length }); } }}>
                  {list.map((t, i) => (
                    <div key={t.id}>
                      {drop?.status === status && drop.index === i && dragId && <div className="mb-2 h-0.5 rounded bg-accent" />}
                      <TaskCard
                        task={t}
                        draggable={canEdit}
                        dragging={dragId === t.id}
                        onOpen={() => setOpenId(t.id)}
                        onDragStart={(e) => {
                          e.dataTransfer.effectAllowed = 'move';
                          e.dataTransfer.setData('text/plain', t.id);
                          setDragId(t.id);
                        }}
                        onDragEnd={() => { setDragId(null); setDrop(null); }}
                        onDragOver={(e) => dragId && onCardDragOver(e, status, i)}
                      />
                    </div>
                  ))}
                  {drop?.status === status && drop.index >= list.length && dragId && <div className="h-0.5 rounded bg-accent" />}
                  {canEdit && (
                    <button
                      onClick={() => setCreating(status)}
                      disabled={projects.length === 0}
                      className="mt-auto flex items-center gap-1.5 rounded-md px-2 py-1.5 text-xs text-ink-2 hover:bg-surface hover:text-ink"
                    >
                      <Plus className="size-3.5" aria-hidden /> Add task
                    </button>
                  )}
                </div>
              </section>
            );
          })}
        </div>
      )}

      {creating && (
        <CreateTaskModal
          status={creating}
          defaultProjectId={projectId || projects[0]?.id}
          projects={projects}
          members={members}
          onClose={() => setCreating(null)}
        />
      )}
      {openId && <TaskDetailModal taskId={openId} members={members} onClose={() => setOpenId(null)} />}
    </>
  );
}

function TaskCard({
  task,
  draggable,
  dragging,
  onOpen,
  onDragStart,
  onDragEnd,
  onDragOver,
}: {
  task: Task;
  draggable: boolean;
  dragging: boolean;
  onOpen: () => void;
  onDragStart: (e: DragEvent) => void;
  onDragEnd: () => void;
  onDragOver: (e: DragEvent) => void;
}) {
  const overdue = task.status !== 'DONE' && isOverdue(task.dueDate);
  return (
    <article
      draggable={draggable}
      onDragStart={onDragStart}
      onDragEnd={onDragEnd}
      onDragOver={onDragOver}
      className={cx(
        'rounded-lg border border-line bg-surface p-3 shadow-xs transition',
        draggable && 'cursor-grab active:cursor-grabbing',
        dragging && 'opacity-40',
      )}
    >
      <button onClick={onOpen} className="block w-full text-left">
        <p className="text-sm font-medium">{task.title}</p>
        <p className="mt-0.5 truncate text-xs text-ink-2">{task.projectName}</p>
        <div className="mt-2.5 flex flex-wrap items-center gap-1.5 text-xs text-ink-2">
          <PriorityBadge p={task.priority} />
          {task.dueDate && (
            <span className={cx('inline-flex items-center gap-1', overdue && 'font-medium text-critical')}>
              <CalendarClock className="size-3.5" aria-hidden />
              {overdue && <span className="sr-only">Overdue:</span>}
              {formatDate(task.dueDate)}
            </span>
          )}
          {task.commentCount > 0 && (
            <span className="inline-flex items-center gap-1" title={`${task.commentCount} comments`}>
              <MessageSquare className="size-3.5" aria-hidden />
              {task.commentCount}
            </span>
          )}
          {task.githubLinks.length > 0 && (
            <span className="inline-flex items-center gap-1" title="Linked on GitHub">
              <GitPullRequest className="size-3.5" aria-hidden />
              {task.githubLinks.length}
            </span>
          )}
          {task.assignee && (
            <span className="ml-auto flex size-6 items-center justify-center rounded-full bg-accent/15 text-[10px] font-semibold text-accent-ink" title={task.assignee.displayName}>
              {initials(task.assignee.displayName)}
            </span>
          )}
        </div>
      </button>
    </article>
  );
}

function initials(name: string) {
  return name.split(/\s+/).map((p) => p[0]).slice(0, 2).join('').toUpperCase();
}

function CreateTaskModal({
  status,
  defaultProjectId,
  projects,
  members,
  onClose,
}: {
  status: TaskStatus;
  defaultProjectId?: string;
  projects: Project[];
  members: Member[];
  onClose: () => void;
}) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const [form, setForm] = useState({
    projectId: defaultProjectId ?? '',
    title: '',
    description: '',
    status,
    priority: 'MEDIUM' as TaskPriority,
    assigneeId: '',
    dueDate: '',
  });
  const set = (patch: Partial<typeof form>) => setForm((f) => ({ ...f, ...patch }));
  const create = useMutation({
    mutationFn: () =>
      api.post(`/workspaces/${ws.id}/tasks`, {
        ...form,
        title: form.title.trim(),
        assigneeId: form.assigneeId || undefined,
        dueDate: form.dueDate || undefined,
      }),
    onSuccess: () => {
      toast.success('Task created');
      void qc.invalidateQueries({ queryKey: ['tasks', ws.id] });
      void qc.invalidateQueries({ queryKey: ['projects', ws.id] });
      onClose();
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  return (
    <Modal
      open
      onClose={onClose}
      title="New task"
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" loading={create.isPending} disabled={!form.title.trim() || !form.projectId} onClick={() => create.mutate()}>
            Create task
          </Button>
        </>
      }
    >
      <form className="grid grid-cols-2 gap-4" onSubmit={(e) => { e.preventDefault(); create.mutate(); }}>
        <div className="col-span-2">
          <Field label="Title" htmlFor="t-title">
            <Input id="t-title" autoFocus required maxLength={200} value={form.title} onChange={(e) => set({ title: e.target.value })} />
          </Field>
        </div>
        <div className="col-span-2">
          <Field label="Description" htmlFor="t-desc">
            <Textarea id="t-desc" rows={3} value={form.description} onChange={(e) => set({ description: e.target.value })} />
          </Field>
        </div>
        <Field label="Project" htmlFor="t-project">
          <Select id="t-project" value={form.projectId} onChange={(e) => set({ projectId: e.target.value })}>
            {projects.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
          </Select>
        </Field>
        <Field label="Status" htmlFor="t-status">
          <Select id="t-status" value={form.status} onChange={(e) => set({ status: e.target.value as TaskStatus })}>
            {TASK_STATUSES.map((s) => <option key={s.value} value={s.value}>{s.label}</option>)}
          </Select>
        </Field>
        <Field label="Priority" htmlFor="t-priority">
          <Select id="t-priority" value={form.priority} onChange={(e) => set({ priority: e.target.value as TaskPriority })}>
            {TASK_PRIORITIES.map((p) => <option key={p} value={p}>{titleCase(p)}</option>)}
          </Select>
        </Field>
        <Field label="Assignee" htmlFor="t-assignee">
          <Select id="t-assignee" value={form.assigneeId} onChange={(e) => set({ assigneeId: e.target.value })}>
            <option value="">Unassigned</option>
            {members.map((m) => <option key={m.user.id} value={m.user.id}>{m.user.displayName}</option>)}
          </Select>
        </Field>
        <Field label="Due date" htmlFor="t-due">
          <Input id="t-due" type="date" value={form.dueDate} onChange={(e) => set({ dueDate: e.target.value })} />
        </Field>
      </form>
    </Modal>
  );
}

function TaskDetailModal({ taskId, members, onClose }: { taskId: string; members: Member[]; onClose: () => void }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const canEdit = atLeast(ws.myRole, 'MEMBER');
  const base = `/workspaces/${ws.id}/tasks/${taskId}`;
  const task = useQuery({ queryKey: ['task', taskId], queryFn: async () => (await api.get<Task>(base)).data });
  const [confirmDelete, setConfirmDelete] = useState(false);

  const refresh = () => {
    void qc.invalidateQueries({ queryKey: ['task', taskId] });
    void qc.invalidateQueries({ queryKey: ['tasks', ws.id] });
    void qc.invalidateQueries({ queryKey: ['projects', ws.id] });
  };
  const update = useMutation({
    mutationFn: (patch: Record<string, unknown>) => api.patch(base, patch),
    onSuccess: () => {
      toast.success('Task updated');
      refresh();
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const remove = useMutation({
    mutationFn: () => api.delete(base),
    onSuccess: () => {
      toast.success('Task deleted');
      refresh();
      onClose();
    },
    onError: (e) => toast.error(errorMessage(e)),
  });

  return (
    <Modal open onClose={onClose} title={task.data?.title ?? 'Task'} wide>
      {task.isLoading ? (
        <Spinner />
      ) : task.error || !task.data ? (
        <ErrorState error={task.error} />
      ) : (
        <TaskDetailBody
          key={task.data.updatedAt}
          task={task.data}
          members={members}
          canEdit={canEdit}
          saving={update.isPending}
          onSave={(patch) => update.mutate(patch)}
          onDelete={() => setConfirmDelete(true)}
          base={base}
        />
      )}
      <ConfirmDialog
        open={confirmDelete}
        title="Delete task?"
        message="The task, its comments and GitHub links will be removed."
        loading={remove.isPending}
        onConfirm={() => remove.mutate()}
        onClose={() => setConfirmDelete(false)}
      />
    </Modal>
  );
}

function TaskDetailBody({
  task,
  members,
  canEdit,
  saving,
  onSave,
  onDelete,
  base,
}: {
  task: Task;
  members: Member[];
  canEdit: boolean;
  saving: boolean;
  onSave: (patch: Record<string, unknown>) => void;
  onDelete: () => void;
  base: string;
}) {
  const [form, setForm] = useState({
    title: task.title,
    description: task.description ?? '',
    status: task.status,
    priority: task.priority,
    assigneeId: task.assignee?.id ?? '',
    dueDate: task.dueDate ?? '',
  });
  const set = (patch: Partial<typeof form>) => setForm((f) => ({ ...f, ...patch }));
  const save = () =>
    onSave({
      title: form.title.trim(),
      description: form.description,
      status: form.status,
      priority: form.priority,
      ...(form.assigneeId ? { assigneeId: form.assigneeId } : { clearAssignee: true }),
      ...(form.dueDate ? { dueDate: form.dueDate } : { clearDueDate: true }),
    });

  return (
    <div className="grid grid-cols-1 gap-6 md:grid-cols-[1fr_260px]">
      <div className="space-y-5">
        <Field label="Title" htmlFor="d-title">
          <Input id="d-title" disabled={!canEdit} maxLength={200} value={form.title} onChange={(e) => set({ title: e.target.value })} />
        </Field>
        <Field label="Description" htmlFor="d-desc">
          <Textarea id="d-desc" disabled={!canEdit} rows={5} value={form.description} onChange={(e) => set({ description: e.target.value })} />
        </Field>
        <GithubLinks task={task} canEdit={canEdit} />
        <Comments base={base} taskId={task.id} canEdit={canEdit} />
      </div>
      <aside className="space-y-4">
        <Field label="Status" htmlFor="d-status">
          <Select id="d-status" disabled={!canEdit} value={form.status} onChange={(e) => set({ status: e.target.value as TaskStatus })}>
            {TASK_STATUSES.map((s) => <option key={s.value} value={s.value}>{s.label}</option>)}
          </Select>
        </Field>
        <Field label="Priority" htmlFor="d-priority">
          <Select id="d-priority" disabled={!canEdit} value={form.priority} onChange={(e) => set({ priority: e.target.value as TaskPriority })}>
            {TASK_PRIORITIES.map((p) => <option key={p} value={p}>{titleCase(p)}</option>)}
          </Select>
        </Field>
        <Field label="Assignee" htmlFor="d-assignee">
          <Select id="d-assignee" disabled={!canEdit} value={form.assigneeId} onChange={(e) => set({ assigneeId: e.target.value })}>
            <option value="">Unassigned</option>
            {members.map((m) => <option key={m.user.id} value={m.user.id}>{m.user.displayName}</option>)}
          </Select>
        </Field>
        <Field label="Due date" htmlFor="d-due">
          <Input id="d-due" type="date" disabled={!canEdit} value={form.dueDate} onChange={(e) => set({ dueDate: e.target.value })} />
        </Field>
        <dl className="space-y-1 text-xs text-ink-2">
          <div>Project: <span className="text-ink">{task.projectName}</span></div>
          <div>Reporter: <span className="text-ink">{task.reporter?.displayName ?? '—'}</span></div>
          <div>Created {timeAgo(task.createdAt)} · updated {timeAgo(task.updatedAt)}</div>
        </dl>
        {canEdit && (
          <div className="flex gap-2">
            <Button variant="primary" loading={saving} disabled={!form.title.trim()} onClick={save}>Save changes</Button>
            <Button variant="ghost" icon={<Trash2 className="size-4" />} onClick={onDelete} aria-label="Delete task" />
          </div>
        )}
      </aside>
    </div>
  );
}

function Comments({ base, taskId, canEdit }: { base: string; taskId: string; canEdit: boolean }) {
  const ws = useCurrentWorkspace();
  const { user } = useAuth();
  const qc = useQueryClient();
  const toast = useToast();
  const [body, setBody] = useState('');
  const comments = useQuery({ queryKey: ['comments', taskId], queryFn: async () => (await api.get<Comment[]>(`${base}/comments`)).data });
  const invalidate = () => {
    void qc.invalidateQueries({ queryKey: ['comments', taskId] });
    void qc.invalidateQueries({ queryKey: ['tasks', ws.id] });
  };
  const add = useMutation({
    mutationFn: () => api.post(`${base}/comments`, { body: body.trim() }),
    onSuccess: () => {
      setBody('');
      invalidate();
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const remove = useMutation({
    mutationFn: (id: string) => api.delete(`${base}/comments/${id}`),
    onSuccess: invalidate,
    onError: (e) => toast.error(errorMessage(e)),
  });
  const isAdmin = atLeast(ws.myRole, 'ADMIN');

  return (
    <section>
      <h3 className="mb-2 text-sm font-semibold">Comments</h3>
      {comments.isLoading ? (
        <Spinner />
      ) : (
        <ul className="space-y-3">
          {(comments.data ?? []).map((c) => (
            <li key={c.id} className="rounded-lg bg-surface-2 px-3 py-2 text-sm">
              <div className="mb-1 flex items-center gap-2 text-xs text-ink-2">
                <span className="font-medium text-ink">{c.author?.displayName ?? 'Deleted user'}</span>
                {timeAgo(c.createdAt)}
                {(c.author?.id === user?.id || isAdmin) && (
                  <button className="ml-auto hover:text-critical" onClick={() => remove.mutate(c.id)} aria-label="Delete comment">
                    <Trash2 className="size-3.5" />
                  </button>
                )}
              </div>
              <p className="whitespace-pre-wrap">{c.body}</p>
            </li>
          ))}
          {comments.data?.length === 0 && <li className="text-sm text-ink-2">No comments yet.</li>}
        </ul>
      )}
      {canEdit && (
        <form className="mt-3 flex gap-2" onSubmit={(e) => { e.preventDefault(); if (body.trim()) add.mutate(); }}>
          <Input placeholder="Write a comment…" aria-label="New comment" value={body} onChange={(e) => setBody(e.target.value)} maxLength={10000} />
          <Button type="submit" loading={add.isPending} disabled={!body.trim()}>Post</Button>
        </form>
      )}
    </section>
  );
}

function GithubLinks({ task, canEdit }: { task: Task; canEdit: boolean }) {
  const ws = useCurrentWorkspace();
  const qc = useQueryClient();
  const toast = useToast();
  const [repoId, setRepoId] = useState('');
  const [type, setType] = useState<'PULL_REQUEST' | 'ISSUE'>('PULL_REQUEST');
  const [number, setNumber] = useState('');
  const connection = useQuery({
    queryKey: ['github-connection', ws.id],
    queryFn: async () => (await api.get<GithubConnection>(`/workspaces/${ws.id}/github/connection`)).data,
  });
  const repos = useQuery({
    queryKey: ['github-repos', ws.id],
    enabled: !!connection.data?.connected,
    queryFn: async () => (await api.get<GithubRepo[]>(`/workspaces/${ws.id}/github/repositories`)).data,
  });
  const invalidate = () => {
    void qc.invalidateQueries({ queryKey: ['task', task.id] });
    void qc.invalidateQueries({ queryKey: ['tasks', ws.id] });
  };
  const link = useMutation({
    mutationFn: () => api.post(`/workspaces/${ws.id}/tasks/${task.id}/github-links`, { repositoryId: repoId, type, number: Number(number) }),
    onSuccess: () => {
      toast.success('Linked to GitHub');
      setNumber('');
      invalidate();
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const unlink = useMutation({
    mutationFn: (id: string) => api.delete(`/workspaces/${ws.id}/tasks/${task.id}/github-links/${id}`),
    onSuccess: invalidate,
    onError: (e) => toast.error(errorMessage(e)),
  });

  return (
    <section>
      <h3 className="mb-2 text-sm font-semibold">GitHub</h3>
      {task.githubLinks.length > 0 && (
        <ul className="mb-3 space-y-1.5">
          {task.githubLinks.map((l) => (
            <li key={l.id} className="flex items-center gap-2 text-sm">
              {l.linkType === 'PULL_REQUEST' ? <GitPullRequest className="size-4 text-ink-2" aria-hidden /> : <CircleDot className="size-4 text-ink-2" aria-hidden />}
              <a href={l.url} target="_blank" rel="noreferrer noopener" className="min-w-0 flex-1 truncate hover:underline">
                {l.repositoryFullName}#{l.number} {l.title && <span className="text-ink-2">— {l.title}</span>}
              </a>
              {l.state && <Badge tone={l.state === 'open' ? 'good' : 'neutral'}>{l.state}</Badge>}
              {canEdit && <Button size="sm" variant="ghost" onClick={() => unlink.mutate(l.id)}>Unlink</Button>}
            </li>
          ))}
        </ul>
      )}
      {!connection.data?.connected ? (
        <p className="text-sm text-ink-2">Connect GitHub on the GitHub page to link pull requests and issues.</p>
      ) : (repos.data ?? []).length === 0 ? (
        <p className="text-sm text-ink-2">Select a repository on the GitHub page to start linking.</p>
      ) : (
        canEdit && (
          <form className="flex flex-wrap gap-2" onSubmit={(e) => { e.preventDefault(); link.mutate(); }}>
            <Select className="min-w-[160px] flex-1" value={repoId} onChange={(e) => setRepoId(e.target.value)} aria-label="Repository">
              <option value="">Repository…</option>
              {repos.data!.map((r) => <option key={r.id} value={r.id}>{r.fullName}</option>)}
            </Select>
            <Select className="w-36" value={type} onChange={(e) => setType(e.target.value as 'PULL_REQUEST' | 'ISSUE')} aria-label="Link type">
              <option value="PULL_REQUEST">Pull request</option>
              <option value="ISSUE">Issue</option>
            </Select>
            <Input className="w-20" type="number" min={1} placeholder="#" aria-label="Number" value={number} onChange={(e) => setNumber(e.target.value)} />
            <Button type="submit" loading={link.isPending} disabled={!repoId || !number}>Link</Button>
          </form>
        )
      )}
    </section>
  );
}
