import { reasoningParams, resolveGroqModel } from './groqModels';

export interface ChatMessage {
  role: 'system' | 'user' | 'assistant';
  content: string;
}

export interface LlmProvider {
  name: 'groq' | 'templates';
  /** Resolve (if needed) and return the model id, or null for templates. */
  model(): Promise<string | null>;
  complete(messages: ChatMessage[], opts: { temperature: number; timeoutMs: number }): Promise<string>;
}

const GROQ_BASE = 'https://api.groq.com/openai/v1';

class Groq implements LlmProvider {
  name = 'groq' as const;
  private resolved: Promise<string> | null = null;
  constructor(private key: string, private preferred: string | undefined) {}

  model() {
    this.resolved ??= resolveGroqModel(this.key, this.preferred, 'small');
    return this.resolved;
  }

  async complete(messages: ChatMessage[], opts: { temperature: number; timeoutMs: number }) {
    const model = await this.model();
    const res = await fetch(`${GROQ_BASE}/chat/completions`, {
      method: 'POST',
      signal: AbortSignal.timeout(Math.max(500, opts.timeoutMs)),
      cache: 'no-store',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${this.key}` },
      body: JSON.stringify({
        model,
        messages,
        temperature: opts.temperature,
        max_tokens: 300,
        ...reasoningParams(model),
        response_format: { type: 'json_object' },
      }),
    });
    if (!res.ok) throw new Error(`groq ${res.status}: ${(await res.text()).slice(0, 160)}`);
    const data = (await res.json()) as { choices?: { message?: { content?: string } }[] };
    return data.choices?.[0]?.message?.content ?? '';
  }
}

/** No key: the API still works and answers with the safe template lines. */
export class Templates implements LlmProvider {
  name = 'templates' as const;
  async model() {
    return null;
  }
  async complete(): Promise<string> {
    throw new Error('no LLM configured');
  }
}

let cached: { key: string; provider: LlmProvider } | null = null;

export function getLlm(): LlmProvider {
  const key = process.env.GROQ_API_KEY?.trim() ?? '';
  const preferred = process.env.GROQ_MODEL?.trim() || undefined;
  const cacheKey = `${key}:${preferred ?? ''}`;
  if (cached?.key === cacheKey) return cached.provider;
  const provider = key ? new Groq(key, preferred) : new Templates();
  cached = { key: cacheKey, provider };
  return provider;
}
