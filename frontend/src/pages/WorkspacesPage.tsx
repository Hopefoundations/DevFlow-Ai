import { useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Check, Pencil, Plus, Trash2, UserPlus } from 'lucide-react';
import { api, errorMessage } from '../lib/api';
import type { Member, Workspace, WorkspaceRole } from '../lib/types';
import { atLeast } from '../lib/types';
import { useAuth } from '../auth/AuthProvider';
import { useWorkspace } from '../workspace/WorkspaceProvider';
import { useToast } from '../components/toast';
import {
  Badge,
  Button,
  Card,
  CardHeader,
  ConfirmDialog,
  EmptyState,
  Field,
  Input,
  Modal,
  PageHeader,
  QueryState,
  Select,
  Textarea,
} from '../components/ui';
import { formatDate, titleCase } from '../lib/format';

export function CreateWorkspaceCard({ title = 'New workspace', onCreated }: { title?: string; onCreated?: () => void }) {
  const qc = useQueryClient();
  const toast = useToast();
  const { select } = useWorkspace();
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const create = useMutation({
    mutationFn: async () => (await api.post<Workspace>('/workspaces', { name: name.trim(), description: description.trim() || undefined })).data,
    onSuccess: (ws) => {
      toast.success(`Workspace "${ws.name}" created`);
      setName('');
      setDescription('');
      void qc.invalidateQueries({ queryKey: ['workspaces'] });
      select(ws.id);
      onCreated?.();
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  return (
    <Card>
      <CardHeader title={title} subtitle="Workspaces keep projects, APIs and integrations separate for each team." />
      <form
        className="space-y-4 px-5 py-4"
        onSubmit={(e: FormEvent) => {
          e.preventDefault();
          create.mutate();
        }}
      >
        <Field label="Name" htmlFor="ws-name">
          <Input id="ws-name" required maxLength={100} value={name} onChange={(e) => setName(e.target.value)} />
        </Field>
        <Field label="Description (optional)" htmlFor="ws-desc">
          <Textarea id="ws-desc" rows={2} maxLength={1000} value={description} onChange={(e) => setDescription(e.target.value)} />
        </Field>
        <Button type="submit" variant="primary" loading={create.isPending} icon={<Plus className="size-4" />}>
          Create workspace
        </Button>
      </form>
    </Card>
  );
}

export function WorkspacesPage() {
  const { workspaces, current, select } = useWorkspace();
  const [creating, setCreating] = useState(false);

  return (
    <>
      <PageHeader
        title="Workspaces"
        description="Each workspace has its own members, projects, API collections and integrations."
        actions={
          <Button variant="primary" icon={<Plus className="size-4" />} onClick={() => setCreating(true)}>
            New workspace
          </Button>
        }
      />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-3">
        <div className="space-y-3">
          {workspaces.map((w) => (
            <button
              key={w.id}
              onClick={() => select(w.id)}
              className={`w-full rounded-xl border bg-surface px-4 py-3 text-left transition ${
                w.id === current?.id ? 'border-accent ring-2 ring-accent/20' : 'border-line hover:border-axis'
              }`}
            >
              <div className="flex items-center justify-between gap-2">
                <span className="truncate font-medium">{w.name}</span>
                {w.id === current?.id && <Check className="size-4 text-accent" aria-label="Current workspace" />}
              </div>
              <div className="mt-1 flex items-center gap-2 text-xs text-ink-2">
                <Badge>{titleCase(w.myRole)}</Badge>
                {w.memberCount} member{w.memberCount === 1 ? '' : 's'}
              </div>
            </button>
          ))}
        </div>
        <div className="space-y-6 lg:col-span-2">{current && <WorkspaceDetails ws={current} />}</div>
      </div>
      <Modal open={creating} onClose={() => setCreating(false)} title="New workspace">
        <div className="-mx-5 -my-4">
          <CreateWorkspaceCard title="Workspace details" onCreated={() => setCreating(false)} />
        </div>
      </Modal>
    </>
  );
}

function WorkspaceDetails({ ws }: { ws: Workspace }) {
  const qc = useQueryClient();
  const toast = useToast();
  const { user } = useAuth();
  const [editing, setEditing] = useState(false);
  const [name, setName] = useState(ws.name);
  const [description, setDescription] = useState(ws.description ?? '');
  const [confirmDelete, setConfirmDelete] = useState(false);
  const isAdmin = atLeast(ws.myRole, 'ADMIN');

  const update = useMutation({
    mutationFn: () => api.patch(`/workspaces/${ws.id}`, { name: name.trim(), description }),
    onSuccess: () => {
      toast.success('Workspace updated');
      setEditing(false);
      void qc.invalidateQueries({ queryKey: ['workspaces'] });
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const remove = useMutation({
    mutationFn: () => api.delete(`/workspaces/${ws.id}`),
    onSuccess: () => {
      toast.success('Workspace deleted');
      setConfirmDelete(false);
      void qc.invalidateQueries({ queryKey: ['workspaces'] });
    },
    onError: (e) => toast.error(errorMessage(e)),
  });

  return (
    <>
      <Card>
        <CardHeader
          title={ws.name}
          subtitle={`Owned by ${ws.owner.displayName} · created ${formatDate(ws.createdAt.slice(0, 10))}`}
          actions={
            <>
              {isAdmin && !editing && (
                <Button size="sm" icon={<Pencil className="size-3.5" />} onClick={() => { setName(ws.name); setDescription(ws.description ?? ''); setEditing(true); }}>
                  Edit
                </Button>
              )}
              {ws.myRole === 'OWNER' && (
                <Button size="sm" variant="ghost" icon={<Trash2 className="size-3.5" />} onClick={() => setConfirmDelete(true)}>
                  Delete
                </Button>
              )}
            </>
          }
        />
        <div className="px-5 py-4">
          {editing ? (
            <form className="space-y-3" onSubmit={(e) => { e.preventDefault(); update.mutate(); }}>
              <Field label="Name" htmlFor="ed-name">
                <Input id="ed-name" required maxLength={100} value={name} onChange={(e) => setName(e.target.value)} />
              </Field>
              <Field label="Description" htmlFor="ed-desc">
                <Textarea id="ed-desc" rows={2} maxLength={1000} value={description} onChange={(e) => setDescription(e.target.value)} />
              </Field>
              <div className="flex gap-2">
                <Button type="submit" variant="primary" size="sm" loading={update.isPending}>Save</Button>
                <Button size="sm" onClick={() => setEditing(false)}>Cancel</Button>
              </div>
            </form>
          ) : (
            <p className="text-sm text-ink-2">{ws.description || 'No description.'}</p>
          )}
        </div>
      </Card>
      <MembersCard ws={ws} currentUserId={user?.id} />
      <ConfirmDialog
        open={confirmDelete}
        title="Delete workspace?"
        message={<>This permanently deletes <strong>{ws.name}</strong> with all its projects, tasks, API collections, logs, webhooks and integrations.</>}
        confirmLabel="Delete workspace"
        loading={remove.isPending}
        onConfirm={() => remove.mutate()}
        onClose={() => setConfirmDelete(false)}
      />
    </>
  );
}

const ASSIGNABLE: WorkspaceRole[] = ['VIEWER', 'MEMBER', 'ADMIN'];

function MembersCard({ ws, currentUserId }: { ws: Workspace; currentUserId?: string }) {
  const qc = useQueryClient();
  const toast = useToast();
  const isAdmin = atLeast(ws.myRole, 'ADMIN');
  const [email, setEmail] = useState('');
  const [role, setRole] = useState<WorkspaceRole>('MEMBER');
  const [removing, setRemoving] = useState<Member | null>(null);
  const key = ['workspace-members', ws.id];
  const members = useQuery({ queryKey: key, queryFn: async () => (await api.get<Member[]>(`/workspaces/${ws.id}/members`)).data });

  const invalidate = () => {
    void qc.invalidateQueries({ queryKey: key });
    void qc.invalidateQueries({ queryKey: ['workspaces'] });
  };
  const add = useMutation({
    mutationFn: () => api.post(`/workspaces/${ws.id}/members`, { email: email.trim(), role }),
    onSuccess: () => {
      toast.success(`${email} added as ${titleCase(role)}`);
      setEmail('');
      invalidate();
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const changeRole = useMutation({
    mutationFn: ({ id, r }: { id: string; r: WorkspaceRole }) => api.patch(`/workspaces/${ws.id}/members/${id}`, { role: r }),
    onSuccess: () => {
      toast.success('Role updated');
      invalidate();
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const remove = useMutation({
    mutationFn: (m: Member) => api.delete(`/workspaces/${ws.id}/members/${m.id}`),
    onSuccess: (_, m) => {
      toast.success(m.user.id === currentUserId ? 'You left the workspace' : 'Member removed');
      setRemoving(null);
      if (m.user.id === currentUserId) void qc.invalidateQueries({ queryKey: ['workspaces'] });
      else invalidate();
    },
    onError: (e) => toast.error(errorMessage(e)),
  });

  return (
    <Card>
      <CardHeader title="Members" subtitle="Viewer: read-only · Member: create and edit · Admin: manage members, settings and integrations" />
      {isAdmin && (
        <form
          className="flex flex-wrap items-end gap-2 border-b border-line px-5 py-4"
          onSubmit={(e) => {
            e.preventDefault();
            add.mutate();
          }}
        >
          <div className="min-w-[200px] flex-1">
            <Field label="Add an existing DevFlow user by email" htmlFor="m-email">
              <Input id="m-email" type="email" required placeholder="teammate@example.com" value={email} onChange={(e) => setEmail(e.target.value)} />
            </Field>
          </div>
          <Select value={role} onChange={(e) => setRole(e.target.value as WorkspaceRole)} className="w-32" aria-label="Role">
            {ASSIGNABLE.map((r) => <option key={r} value={r}>{titleCase(r)}</option>)}
          </Select>
          <Button type="submit" variant="primary" loading={add.isPending} icon={<UserPlus className="size-4" />}>
            Add
          </Button>
        </form>
      )}
      <QueryState query={members}>
        {(list) =>
          list.length === 0 ? (
            <EmptyState title="No members" />
          ) : (
            <ul className="divide-y divide-line">
              {list.map((m) => {
                const isSelf = m.user.id === currentUserId;
                return (
                  <li key={m.id} className="flex flex-wrap items-center gap-3 px-5 py-3 text-sm">
                    <div className="min-w-0 flex-1">
                      <p className="truncate font-medium">{m.user.displayName}{isSelf && <span className="text-ink-2"> (you)</span>}</p>
                      <p className="truncate text-xs text-ink-2">{m.user.email}</p>
                    </div>
                    {isAdmin && m.role !== 'OWNER' && !isSelf ? (
                      <Select
                        className="w-28"
                        aria-label={`Role for ${m.user.displayName}`}
                        value={m.role}
                        onChange={(e) => changeRole.mutate({ id: m.id, r: e.target.value as WorkspaceRole })}
                      >
                        {ASSIGNABLE.map((r) => <option key={r} value={r}>{titleCase(r)}</option>)}
                      </Select>
                    ) : (
                      <Badge tone={m.role === 'OWNER' ? 'accent' : 'neutral'}>{titleCase(m.role)}</Badge>
                    )}
                    {m.role !== 'OWNER' && (isAdmin || isSelf) && (
                      <Button size="sm" variant="ghost" onClick={() => setRemoving(m)}>
                        {isSelf ? 'Leave' : 'Remove'}
                      </Button>
                    )}
                  </li>
                );
              })}
            </ul>
          )
        }
      </QueryState>
      <ConfirmDialog
        open={removing !== null}
        title={removing?.user.id === currentUserId ? 'Leave workspace?' : 'Remove member?'}
        message={
          removing?.user.id === currentUserId
            ? 'You will lose access to this workspace until someone adds you again.'
            : `${removing?.user.displayName} will lose access to this workspace.`
        }
        confirmLabel={removing?.user.id === currentUserId ? 'Leave' : 'Remove'}
        loading={remove.isPending}
        onConfirm={() => removing && remove.mutate(removing)}
        onClose={() => setRemoving(null)}
      />
    </Card>
  );
}
