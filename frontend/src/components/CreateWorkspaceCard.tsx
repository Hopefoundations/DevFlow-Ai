import { useState, type FormEvent } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { api, errorMessage } from '../lib/api';
import type { Workspace } from '../lib/types';
import { useWorkspace } from '../workspace/WorkspaceProvider';
import { useToast } from './toast';
import { Button, Card, CardHeader, Field, Input, Textarea } from './ui';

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
