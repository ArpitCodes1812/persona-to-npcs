import { getLlm, type LlmProvider } from './llm';
import { decide } from './rules';
import type { ReactInput, ReactResponse, TraceStep } from './types';
import { writeLine } from './writer';

/** Stay well inside serverless limits: the whole LLM loop gets this long. */
export const LINE_BUDGET_MS = 9000;

/**
 * Rules decide the reaction, action and memory; the LLM only writes the words.
 * Input must already be validated (schema.ts), so it carries gameplay data only.
 */
export async function react(input: ReactInput, llm: LlmProvider = getLlm(), budgetMs = LINE_BUDGET_MS): Promise<ReactResponse> {
  const trace: TraceStep[] = [
    { step: 'guardrail', detail: 'input reduced to gameplay data (traits, stats, memory, event); identity fields stripped' },
  ];
  const d = decide(input);
  trace.push({ step: 'select', detail: `${d.reaction} + ${d.action}: ${d.reasons.join('; ')}` });
  const m = d.memory;
  trace.push({ step: 'memory', detail: `trust ${m.trust}, fear ${m.fear}, respect ${m.respect}, grudge ${m.grudge}, ${m.interactions} interactions` });
  const written = await writeLine(llm, input, d, trace, Date.now() + budgetMs);
  return {
    reaction: d.reaction,
    action: d.action,
    line: written.line,
    source: written.source,
    model: written.source === 'llm' ? await llm.model() : null,
    memory: d.memory,
    trace,
  };
}
