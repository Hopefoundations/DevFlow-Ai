import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Monitor, Moon, Sun } from 'lucide-react';
import { api, errorMessage } from '../lib/api';
import type { AiConfig, AiProvider, AiStatus, User } from '../lib/types';
import { atLeast } from '../lib/types';
import { useAuth } from '../auth/AuthProvider';
import { useWorkspace } from '../workspace/WorkspaceProvider';
import { useTheme, type ThemePreference } from '../lib/theme';
import { useToast } from '../components/toast';
import { Badge, Button, Card, CardHeader, ConfirmDialog, cx, Field, Input, Notice, PageHeader, Select, Spinner } from '../components/ui';
import { timeAgo } from '../lib/format';

export function SettingsPage() {
  const { current } = useWorkspace();
  return (
    <>
      <PageHeader title="Settings" />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
        <div className="space-y-6">
          <ProfileCard />
          <PasswordCard />
          <AppearanceCard />
        </div>
        <div>{current && <AiSettingsCard workspaceId={current.id} workspaceName={current.name} isAdmin={atLeast(current.myRole, 'ADMIN')} />}</div>
      </div>
    </>
  );
}

function ProfileCard() {
  const { user, setUser } = useAuth();
  const toast = useToast();
  const [name, setName] = useState(user?.displayName ?? '');
  const save = useMutation({
    mutationFn: async () => (await api.patch<User>('/users/me', { displayName: name.trim() })).data,
    onSuccess: (u) => { setUser(u); toast.success('Profile updated'); },
    onError: (e) => toast.error(errorMessage(e)),
  });
  return (
    <Card>
      <CardHeader title="Profile" subtitle={user?.email} />
      <form className="space-y-3 px-5 py-4" onSubmit={(e) => { e.preventDefault(); save.mutate(); }}>
        <Field label="Display name" htmlFor="s-name"><Input id="s-name" maxLength={100} value={name} onChange={(e) => setName(e.target.value)} /></Field>
        <Button type="submit" variant="primary" loading={save.isPending} disabled={!name.trim() || name.trim() === user?.displayName}>Save</Button>
      </form>
    </Card>
  );
}

function PasswordCard() {
  const { logout } = useAuth();
  const toast = useToast();
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const ok = next.length >= 8 && /[A-Za-z]/.test(next) && /\d/.test(next);
  const save = useMutation({
    mutationFn: () => api.put('/users/me/password', { currentPassword: current, newPassword: next }),
    onSuccess: () => {
      toast.success('Password changed. Please sign in again with your new password.');
      void logout();
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  return (
    <Card>
      <CardHeader title="Change password" subtitle="This signs you out on every device." />
      <form className="space-y-3 px-5 py-4" onSubmit={(e) => { e.preventDefault(); if (ok) save.mutate(); }}>
        <Field label="Current password" htmlFor="s-cur"><Input id="s-cur" type="password" autoComplete="current-password" value={current} onChange={(e) => setCurrent(e.target.value)} /></Field>
        <Field label="New password" htmlFor="s-new" hint="At least 8 characters, with a letter and a number.">
          <Input id="s-new" type="password" autoComplete="new-password" value={next} onChange={(e) => setNext(e.target.value)} />
        </Field>
        <Button type="submit" variant="primary" loading={save.isPending} disabled={!current || !ok}>Change password</Button>
      </form>
    </Card>
  );
}

function AppearanceCard() {
  const { preference, setPreference } = useTheme();
  const options: { value: ThemePreference; label: string; icon: typeof Sun }[] = [
    { value: 'light', label: 'Light', icon: Sun },
    { value: 'dark', label: 'Dark', icon: Moon },
    { value: 'system', label: 'System', icon: Monitor },
  ];
  return (
    <Card>
      <CardHeader title="Appearance" />
      <div className="flex gap-2 px-5 py-4" role="radiogroup" aria-label="Theme">
        {options.map(({ value, label, icon: Icon }) => (
          <button
            key={value}
            role="radio"
            aria-checked={preference === value}
            onClick={() => setPreference(value)}
            className={cx('flex flex-1 flex-col items-center gap-1.5 rounded-lg border px-3 py-3 text-sm', preference === value ? 'border-accent bg-accent/8 font-medium' : 'border-line hover:bg-surface-2')}
          >
            <Icon className="size-5" aria-hidden />
            {label}
          </button>
        ))}
      </div>
    </Card>
  );
}

function AiSettingsCard({ workspaceId, workspaceName, isAdmin }: { workspaceId: string; workspaceName: string; isAdmin: boolean }) {
  const qc = useQueryClient();
  const toast = useToast();
  const base = `/workspaces/${workspaceId}/ai`;
  const status = useQuery({ queryKey: ['ai-status', workspaceId], queryFn: async () => (await api.get<AiStatus>(`${base}/status`)).data });
  const config = useQuery({
    queryKey: ['ai-config', workspaceId],
    enabled: isAdmin,
    queryFn: async () => {
      const res = await api.get<AiConfig | ''>(`${base}/config`);
      return res.status === 204 || !res.data ? null : res.data;
    },
  });

  return (
    <Card>
      <CardHeader
        title="AI provider"
        subtitle={`For workspace “${workspaceName}”`}
        actions={status.data && (status.data.configured ? <Badge tone="good">Configured</Badge> : <Badge>Not configured</Badge>)}
      />
      <div className="space-y-4 px-5 py-4">
        {status.data?.source === 'ENVIRONMENT' && (
          <Notice>The server provides a default provider ({status.data.provider}, {status.data.model}). A workspace configuration below overrides it.</Notice>
        )}
        {!isAdmin ? (
          <p className="text-sm text-ink-2">Only workspace admins can change the AI provider.</p>
        ) : config.isLoading ? (
          <Spinner />
        ) : (
          <AiConfigForm
            key={config.data?.updatedAt ?? 'new'}
            base={base}
            existing={config.data ?? null}
            onChanged={() => {
              void qc.invalidateQueries({ queryKey: ['ai-config', workspaceId] });
              void qc.invalidateQueries({ queryKey: ['ai-status', workspaceId] });
              void qc.invalidateQueries({ queryKey: ['dashboard', workspaceId] });
            }}
            toast={toast}
          />
        )}
      </div>
    </Card>
  );
}

function AiConfigForm({ base, existing, onChanged, toast }: { base: string; existing: AiConfig | null; onChanged: () => void; toast: ReturnType<typeof useToast> }) {
  const [provider, setProvider] = useState<AiProvider>(existing?.provider ?? 'ANTHROPIC');
  const [model, setModel] = useState(existing?.model ?? '');
  const [baseUrl, setBaseUrl] = useState(existing?.baseUrl ?? '');
  const [apiKey, setApiKey] = useState('');
  const [enabled, setEnabled] = useState(existing?.enabled ?? true);
  const [confirmRemove, setConfirmRemove] = useState(false);

  const save = useMutation({
    mutationFn: () => api.put(`${base}/config`, { provider, model: model.trim() || undefined, baseUrl: provider === 'OPENAI_COMPATIBLE' ? baseUrl.trim() : undefined, apiKey: apiKey.trim() || undefined, enabled }),
    onSuccess: () => { setApiKey(''); toast.success('AI provider saved'); onChanged(); },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const test = useMutation({
    mutationFn: async () => (await api.post<{ ok: boolean; message: string; model?: string }>(`${base}/config/test`)).data,
    onSuccess: (r) => (r.ok ? toast.success(`Connected · ${r.model}`) : toast.error(`Connection failed: ${r.message}`)),
    onError: (e) => toast.error(errorMessage(e)),
  });
  const remove = useMutation({
    mutationFn: () => api.delete(`${base}/config`),
    onSuccess: () => { setConfirmRemove(false); toast.success('AI provider removed'); onChanged(); },
    onError: (e) => toast.error(errorMessage(e)),
  });

  return (
    <form className="space-y-4" onSubmit={(e) => { e.preventDefault(); save.mutate(); }}>
      <Field label="Provider" htmlFor="ai-provider">
        <Select id="ai-provider" value={provider} onChange={(e) => setProvider(e.target.value as AiProvider)}>
          <option value="ANTHROPIC">Anthropic (Claude)</option>
          <option value="OPENAI_COMPATIBLE">OpenAI-compatible API</option>
        </Select>
      </Field>
      <Field label="Model" htmlFor="ai-model" hint={provider === 'ANTHROPIC' ? 'Leave blank for the default, claude-opus-5-5.' : 'Required, e.g. gpt-4o-mini or your provider’s model id.'}>
        <Input id="ai-model" maxLength={120} placeholder={provider === 'ANTHROPIC' ? 'claude-opus-5-5' : ''} value={model} onChange={(e) => setModel(e.target.value)} />
      </Field>
      {provider === 'OPENAI_COMPATIBLE' && (
        <Field label="Base URL" htmlFor="ai-url" hint="Must be a public https:// URL, e.g. https://api.openai.com/v1">
          <Input id="ai-url" maxLength={500} placeholder="https://api.openai.com/v1" value={baseUrl} onChange={(e) => setBaseUrl(e.target.value)} />
        </Field>
      )}
      <Field
        label="API key"
        htmlFor="ai-key"
        hint={existing?.hasApiKey ? `A key is stored (encrypted) — updated ${timeAgo(existing.updatedAt)}. Leave blank to keep it.` : 'Encrypted before it is stored. It is never shown again or sent to the browser.'}
      >
        <Input id="ai-key" type="password" autoComplete="off" placeholder={existing?.hasApiKey ? '•••••••• stored' : provider === 'ANTHROPIC' ? 'sk-ant-…' : 'sk-…'} value={apiKey} onChange={(e) => setApiKey(e.target.value)} />
      </Field>
      <label className="flex items-center gap-2 text-sm">
        <input type="checkbox" className="size-4 accent-[var(--accent)]" checked={enabled} onChange={(e) => setEnabled(e.target.checked)} />
        Enabled
      </label>
      <div className="flex flex-wrap gap-2">
        <Button type="submit" variant="primary" loading={save.isPending} disabled={!existing && !apiKey.trim()}>Save</Button>
        {existing && <Button loading={test.isPending} onClick={() => test.mutate()}>Test connection</Button>}
        {existing && <Button variant="ghost" onClick={() => setConfirmRemove(true)}>Remove</Button>}
      </div>
      <p className="text-xs text-ink-2">
        Before any text is sent to the provider, DevFlow redacts passwords, tokens, API keys and similar secrets. Without a provider, the assistant uses clearly-labelled built-in explanations.
      </p>
      <ConfirmDialog
        open={confirmRemove}
        title="Remove AI provider?"
        message="The stored API key is deleted. The assistant falls back to built-in explanations (or the server default, if one is set)."
        confirmLabel="Remove"
        loading={remove.isPending}
        onConfirm={() => remove.mutate()}
        onClose={() => setConfirmRemove(false)}
      />
    </form>
  );
}
