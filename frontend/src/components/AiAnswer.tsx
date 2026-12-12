import Markdown from 'react-markdown';
import { BookOpen, ShieldCheck, Sparkles } from 'lucide-react';
import type { ChatResponse } from '../lib/types';
import { Badge } from './ui';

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
