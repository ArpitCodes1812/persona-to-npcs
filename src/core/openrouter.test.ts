import { afterEach, describe, expect, it } from 'vitest';
import { getLlm } from './llm';
import { pickOpenRouterModel } from './openrouterModels';

// A snapshot of OpenRouter's catalogue (Dec 2026), trimmed.
const CATALOGUE = [
  'nvidia/nemotron-3.5-super-vl',
  'nvidia/nemotron-3.5-super-vl:free',
  'nvidia/nemotron-3.5-lightning',
  'nvidia/nemotron-3.5-lightning:free',
  'nvidia/nemotron-3-ultra-550b-a55b:free',
  'nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free',
  'nvidia/nemotron-3-super-120b-a12b',
  'openai/gpt-oss-20b:free',
  'meta-llama/llama-3.3-70b-instruct',
].map((id) => ({ id, params: ['reasoning'] }));

describe('OpenRouter model choice', () => {
  afterEach(() => {
    delete process.env.OPENROUTER_API_KEY;
    delete process.env.GROQ_API_KEY;
  });

  it('defaults to the fast free Nemotron', () => {
    expect(pickOpenRouterModel(CATALOGUE)?.id).toBe('nvidia/nemotron-3.5-lightning:free');
  });

  it('honours OPENROUTER_MODEL when OpenRouter still serves it', () => {
    expect(pickOpenRouterModel(CATALOGUE, 'nvidia/nemotron-3-ultra-550b-a55b:free')?.id).toBe('nvidia/nemotron-3-ultra-550b-a55b:free');
  });

  it('falls back to the best available model when the preferred one is gone', () => {
    expect(pickOpenRouterModel(CATALOGUE, 'nvidia/retired-model:free')?.id).toBe('nvidia/nemotron-3.5-lightning:free');
  });

  it('still picks a free Nemotron if lightning disappears', () => {
    const rest = CATALOGUE.filter((m) => !m.id.includes('lightning'));
    expect(pickOpenRouterModel(rest)?.id).toMatch(/^nvidia\/nemotron-.*:free$/);
  });

  it('OPENROUTER_API_KEY takes priority over GROQ_API_KEY', () => {
    process.env.GROQ_API_KEY = 'g';
    expect(getLlm().name).toBe('groq');
    process.env.OPENROUTER_API_KEY = 'o';
    expect(getLlm().name).toBe('openrouter');
  });
});
