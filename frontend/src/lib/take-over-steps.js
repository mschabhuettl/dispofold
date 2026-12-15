// The steps of the guided flow Daten übernehmen (views/take-over.js), without the page: which steps a source has, which
// source and step an address names (#/uebernehmen/<source>/<step>), the step a request may open (not past the first
// one that is not done) and when a list of blockers counts as passed over. A source is the core's dataset file or a
// plugin's importSource (docs/plugins.md): with steps, the core adds its step Übernehmen after them; without, the source
// is a single step that draws itself (and the core's Übernehmen below it, if it gives a request).

/** Step ids of the core; a source's step may not use them. */
export const CORE_STEPS = ['quelle', 'uebernehmen'];
/** Source ids of the core: the dataset file, and the address of the source choice. */
export const CORE_SOURCES = ['datei', 'quelle'];
export const STEP_ID = /^[a-z][a-z0-9-]{0,30}$/;

/**
 * The steps of a source for the step bar: [{ id, step?, core? }]. choice: there is more than one source, so the
 * source choice comes first. A source without steps is one step with id null (its address has no step).
 */
export function flowSteps(source, { choice = false } = {}) {
  const first = choice ? [{ id: 'quelle', core: true }] : [];
  if (!source) return first;
  if (!source.steps?.length) return [...first, { id: null }];
  return [...first, ...source.steps.map((step) => ({ id: step.id, step })), { id: 'uebernehmen', core: true }];
}

/**
 * The source and step an address names (params after #/uebernehmen). No source: the one chosen last (stored), else
 * the only one; none of them: the source choice. step null: none named (the first open step, or the short form).
 */
export function pickSource(sources, params = [], stored = null) {
  const [id, step = null] = params;
  if (id === 'quelle') return { source: sources.find((s) => s.id === stored) ?? null, step: 'quelle' };
  const named = id ? sources.find((s) => s.id === id) : null;
  if (named) return { source: named, step };
  const source = sources.find((s) => s.id === stored) ?? (sources.length === 1 ? sources[0] : null);
  return { source, step: source ? null : 'quelle' };
}

/**
 * The index of the step to open in steps (flowSteps). wanted: a step id, or null for the first one not done; done[i]:
 * step i is done. A step after one not done is not opened: that one is (redirected: true when another was named).
 */
export function reachable(steps, done, wanted) {
  const open = steps.findIndex((s, i) => !s.core && !done[i]);
  const firstOpen = open < 0 ? steps.length - 1 : open;
  if (wanted == null) return { index: firstOpen, redirected: false };
  const index = steps.findIndex((s) => s.id === wanted);
  if (index < 0) return { index: firstOpen, redirected: true };
  return index > firstOpen ? { index: firstOpen, redirected: true } : { index, redirected: false };
}

/** A list of blockers as one key: "Trotzdem weiter" counts for this list only, not for one that changed since. */
export const blockerKey = (blockers) => JSON.stringify((blockers ?? []).map((b) => b.text));

/** Whether a step is done: ready, and without blockers or with them passed over (key: blockerKey of the passed ones). */
export const isDone = (ready, blockers = [], passed = null) => Boolean(ready) && (!blockers.length || passed === blockerKey(blockers));

/** The address of a step of a source (no step: the source's own address). */
export const stepHref = (source, step = null) => `#/uebernehmen/${source}${step ? `/${step}` : ''}`;
