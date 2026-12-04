import { reasoningParams, resolveGroqModel } from './groqModels';
import { OPENROUTER_BASE, resolveOpenRouterModel } from './openrouterModels';

export interface ChatMessage {
  role: 'system' | 'user' | 'assistant';
  content: string;
}

export interface LlmProvider {
  name: 'openrouter' | 'groq' | 'templates';
  /** Resolve (if needed) and return the model id, or null for templates. */
  model(): Promise<string | null>;
  complete(messages: ChatMessage[], opts: { temperature: number; timeoutMs: number }): Promise<string>;
}

async function chat(url: string, key: string, body: Record<string, unknown>, timeoutMs: number, extraHeaders: Record<string, string> = {}) {
  const res = await fetch(`${url}/chat/completions`, {
    method: 'POST',
    signal: AbortSignal.timeout(Math.max(500, timeoutMs)),
    cache: 'no-store',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${key}`, ...extraHeaders },
    body: JSON.stringify(body),
  });
  if (!res.ok) throw new Error(`${res.status}: ${(await res.text()).slice(0, 160)}`);
  const data = (await res.json()) as { choices?: { message?: { content?: string | null } }[] };
  return data.choices?.[0]?.message?.content ?? '';
}

/**
 * OpenRouter (OpenAI-compatible). Default model: the best free NVIDIA Nemotron it currently
 * serves. Nemotrons are reasoning models; reasoning is switched off for these short lines.
 */
class OpenRouter implements LlmProvider {
  name = 'openrouter' as const;
  private resolved: ReturnType<typeof resolveOpenRouterModel> | null = null;
  constructor(private key: string, private preferred: string | undefined) {}

  private info() {
    this.resolved ??= resolveOpenRouterModel(this.preferred);
    return this.resolved;
  }

  async model() {
    return (await this.info()).id;
  }

  async complete(messages: ChatMessage[], opts: { temperature: number; timeoutMs: number }) {
    const m = await this.info();
    return chat(
      OPENROUTER_BASE,
      this.key,
      {
        model: m.id,
        messages,
        temperature: opts.temperature,
        max_tokens: 400,
        // One line of dialogue needs no thinking. Nemotron's free endpoints don't take
        // reasoning_effort, so switch reasoning off outright (it was eating the whole budget).
        reasoning: { enabled: false, exclude: true },
        ...(m.params.includes('response_format') ? { response_format: { type: 'json_object' } } : {}),
      },
      opts.timeoutMs,
      { 'X-Title': 'Living Villagers' },
    );
  }
}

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
    return chat(
      'https://api.groq.com/openai/v1',
      this.key,
      { model, messages, temperature: opts.temperature, max_tokens: 300, ...reasoningParams(model), response_format: { type: 'json_object' } },
      opts.timeoutMs,
    );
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

/** OPENROUTER_API_KEY wins, then GROQ_API_KEY; with neither, template lines. */
export function getLlm(): LlmProvider {
  const or = process.env.OPENROUTER_API_KEY?.trim() ?? '';
  const orModel = process.env.OPENROUTER_MODEL?.trim() || undefined;
  const groq = process.env.GROQ_API_KEY?.trim() ?? '';
  const groqModel = process.env.GROQ_MODEL?.trim() || undefined;
  const cacheKey = [or, orModel, groq, groqModel].join('|');
  if (cached?.key === cacheKey) return cached.provider;
  const provider = or ? new OpenRouter(or, orModel) : groq ? new Groq(groq, groqModel) : new Templates();
  cached = { key: cacheKey, provider };
  return provider;
}
