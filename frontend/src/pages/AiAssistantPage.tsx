import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Link } from 'react-router';
import Markdown from 'react-markdown';
import { BookOpen, Bot, Send, ShieldCheck, Sparkles, Trash2 } from 'lucide-react';
import { api, errorMessage } from '../lib/api';
import type { AiMode, AiStatus, ChatMessage, ChatResponse } from '../lib/types';
import { atLeast } from '../lib/types';
import { useCurrentWorkspace } from '../workspace/WorkspaceProvider';
import { Badge, Button, cx, Notice, PageHeader, Select, Spinner, Textarea } from '../components/ui';

const MODES: { value: AiMode; label: string; placeholder: string }[] = [
  { value: 'GENERAL', label: 'Ask anything', placeholder: 'Ask a technical question…' },
  { value: 'HTTP_ERROR', label: 'Explain an HTTP error', placeholder: 'e.g. Why am I getting 401 Unauthorized from the Stripe API?' },
  { value: 'API_ANALYSIS', label: 'Analyze request / response', placeholder: 'Describe the problem; paste the request and response in Context.' },
  { value: 'STACK_TRACE', label: 'Explain a stack trace', placeholder: 'Paste the stack trace in Context and ask what went wrong.' },
  { value: 'LOG_SUMMARY', label: 'Summarize logs', placeholder: 'Paste logs in Context and ask for a summary.' },
  { value: 'DOCS_EXPLAIN', label: 'Explain API docs', placeholder: 'Paste documentation in Context and ask for an explanation.' },
  { value: 'GENERATE_REQUEST', label: 'Generate example request', placeholder: 'e.g. Create a POST request that creates a customer with name and email.' },
];

/** Renders an assistant answer with a clear label of where it came from. */
export function AiAnswer({ response }: { response: ChatResponse }) {
  return (
    <div>
      <div className="mb-2 flex flex-wrap items-center gap-2">
        {response.source === 'AI' ? (
          <Badge tone="accent"><Sparkles className="size-3" aria-hidden />AI · {response.model}</Badge>
        ) : (
          <Badge><BookOpen className="size-3" aria-hidden />Built-in explanation (no AI provider configured)</Badge>
        )}
        {response.redacted && <Badge tone="good"><ShieldCheck className="size-3" aria-hidden />Secrets redacted</Badge>}
      </div>
      <div className="prose-devflow text-sm">
        <Markdown
          skipHtml
          components={{ a: ({ href, children }) => <a href={href} target="_blank" rel="noreferrer noopener">{children}</a> }}
        >
          {response.content}
        </Markdown>
      </div>
      {response.notice && <p className="mt-2 text-xs text-ink-2">{response.notice}</p>}
    </div>
  );
}

interface Turn { role: 'user' | 'assistant'; content: string; response?: ChatResponse; context?: string }

export function AiAssistantPage() {
  const ws = useCurrentWorkspace();
  const [mode, setMode] = useState<AiMode>('GENERAL');
  const [message, setMessage] = useState('');
  const [context, setContext] = useState('');
  const [showContext, setShowContext] = useState(false);
  const [turns, setTurns] = useState<Turn[]>([]);
  const endRef = useRef<HTMLDivElement>(null);
  const status = useQuery({ queryKey: ['ai-status', ws.id], queryFn: async () => (await api.get<AiStatus>(`/workspaces/${ws.id}/ai/status`)).data });
  const canChat = atLeast(ws.myRole, 'MEMBER');

  const chat = useMutation({
    mutationFn: async (vars: { message: string; context?: string; history: ChatMessage[] }) =>
      (await api.post<ChatResponse>(`/workspaces/${ws.id}/ai/chat`, { mode, ...vars })).data,
    onSuccess: (res) => setTurns((t) => [...t, { role: 'assistant', content: res.content, response: res }]),
    onError: (e) => setTurns((t) => [...t, { role: 'assistant', content: `**Error:** ${errorMessage(e)}` }]),
  });

  // Block body on purpose: modern browsers return a Promise from scrollIntoView, and an effect must
  // return nothing or a cleanup function, or React crashes trying to call it.
  useEffect(() => {
    endRef.current?.scrollIntoView?.({ behavior: 'smooth' });
  }, [turns, chat.isPending]);

  const send = () => {
    const text = message.trim();
    if (!text || chat.isPending) return;
    // Only real answers go back as history; at most the last 10 turns.
    const history: ChatMessage[] = turns.filter((t) => t.response || t.role === 'user').slice(-10).map((t) => ({ role: t.role, content: t.content }));
    setTurns((t) => [...t, { role: 'user', content: text, context: context.trim() || undefined }]);
    chat.mutate({ message: text, context: context.trim() || undefined, history });
    setMessage('');
    setContext('');
    setShowContext(false);
  };

  const current = MODES.find((m) => m.value === mode)!;

  return (
    <div className="flex h-[calc(100vh-7.5rem)] flex-col">
      <PageHeader
        title="AI Assistant"
        description="Explain errors, analyze API calls, summarize logs and generate example requests."
        actions={turns.length > 0 && <Button variant="ghost" icon={<Trash2 className="size-4" />} onClick={() => setTurns([])}>Clear chat</Button>}
      />
      {status.isLoading ? (
        <Spinner />
      ) : status.data && !status.data.configured ? (
        <Notice tone="warning" icon={<Bot className="size-4" />}>
          <strong>No AI provider is configured.</strong> Answers below are built-in, rule-based explanations — not AI analysis.{' '}
          {status.data.canConfigure ? (
            <>Add an Anthropic or OpenAI-compatible API key in <Link to="/settings" className="font-medium underline">Settings</Link>.</>
          ) : (
            'Ask a workspace admin to add an API key in Settings.'
          )}
        </Notice>
      ) : status.data ? (
        <Notice tone="good" icon={<Sparkles className="size-4" />}>
          Using <strong>{status.data.provider === 'ANTHROPIC' ? 'Anthropic' : 'OpenAI-compatible'}</strong> · {status.data.model}
          {status.data.source === 'ENVIRONMENT' ? ' (server default)' : ''}. Passwords, tokens and API keys are redacted before anything is sent.
        </Notice>
      ) : null}

      <div className="mt-4 min-h-0 flex-1 overflow-y-auto rounded-xl border border-line bg-surface p-4">
        {turns.length === 0 ? (
          <div className="flex h-full flex-col items-center justify-center text-center">
            <Sparkles className="mb-3 size-8 text-accent" aria-hidden />
            <p className="font-medium">How can I help?</p>
            <div className="mt-4 flex max-w-xl flex-wrap justify-center gap-2">
              {['What does HTTP 429 mean and how should my client handle it?', 'Generate a curl request to create a GitHub issue', 'Explain java.lang.NullPointerException in a Spring controller'].map((s) => (
                <button key={s} onClick={() => setMessage(s)} className="rounded-full border border-line px-3 py-1.5 text-xs text-ink-2 hover:bg-surface-2 hover:text-ink">{s}</button>
              ))}
            </div>
          </div>
        ) : (
          <div className="space-y-5">
            {turns.map((t, i) => (
              <div key={i} className={cx('flex', t.role === 'user' ? 'justify-end' : 'justify-start')}>
                <div className={cx('max-w-[85%] rounded-xl px-4 py-3', t.role === 'user' ? 'bg-accent/12' : 'bg-surface-2')}>
                  {t.role === 'user' ? (
                    <>
                      <p className="text-sm whitespace-pre-wrap">{t.content}</p>
                      {t.context && <p className="mt-1 text-xs text-ink-2">+ {t.context.length.toLocaleString()} characters of context</p>}
                    </>
                  ) : t.response ? (
                    <AiAnswer response={t.response} />
                  ) : (
                    <div className="prose-devflow text-sm text-critical"><Markdown skipHtml>{t.content}</Markdown></div>
                  )}
                </div>
              </div>
            ))}
            {chat.isPending && <div className="flex"><div className="rounded-xl bg-surface-2 px-4 py-3"><Spinner label="Thinking…" /></div></div>}
            <div ref={endRef} />
          </div>
        )}
      </div>

      {canChat ? (
        <form className="mt-3 space-y-2" onSubmit={(e) => { e.preventDefault(); send(); }}>
          <div className="flex flex-wrap items-center gap-2">
            <Select className="h-8 w-56 text-xs" aria-label="Assistant mode" value={mode} onChange={(e) => setMode(e.target.value as AiMode)}>
              {MODES.map((m) => <option key={m.value} value={m.value}>{m.label}</option>)}
            </Select>
            <Button size="sm" variant="ghost" onClick={() => setShowContext((s) => !s)} aria-expanded={showContext}>
              {showContext ? 'Hide context' : 'Add context (logs, stack trace, docs…)'}
            </Button>
          </div>
          {showContext && (
            <Textarea rows={5} className="font-mono text-xs" placeholder="Paste a stack trace, logs, a request/response or API documentation. Secrets are redacted automatically." maxLength={60000} value={context} onChange={(e) => setContext(e.target.value)} aria-label="Context" />
          )}
          <div className="flex gap-2">
            <Textarea
              rows={2}
              className="flex-1 resize-none"
              placeholder={current.placeholder}
              aria-label="Message"
              maxLength={20000}
              value={message}
              onChange={(e) => setMessage(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter' && !e.shiftKey) {
                  e.preventDefault();
                  send();
                }
              }}
            />
            <Button type="submit" variant="primary" className="h-auto" icon={<Send className="size-4" />} loading={chat.isPending} disabled={!message.trim()}>Send</Button>
          </div>
        </form>
      ) : (
        <p className="mt-3 text-sm text-ink-2">Viewers can't use the assistant. Ask an admin for Member access.</p>
      )}
    </div>
  );
}
