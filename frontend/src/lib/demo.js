// The bundled demo data ("source": "synthetic"): "Planen" searches as long as the thoroughness "schnell" does, so
// that the demo month plans in a minute or two in front of an audience instead of four to seven. Only while the
// rules keep the default thoroughness and no number of moves is typed under "Erweitert"; real data never come with
// this source (docs/anleitung/einstellungen.md, "Gründlichkeit").
export const DEMO_SOURCE = 'synthetic';

/** The moves of the thoroughness "schnell" (SolveBudget FAST in the backend). */
export const DEMO_MOVE_LIMIT = 250000;

export const isDemo = (dataset) => dataset?.source === DEMO_SOURCE;

/**
 * The move limit "Planen" sends: the one typed under Erweitert, else for the demo data the moves of "schnell" while
 * the rules keep the default thoroughness (rules null: not loaded, the default), else '' (the server decides).
 */
export function planMoveLimit(typed, dataset, rules) {
  if (typed !== '' && Number(typed) > 0) return typed;
  return isDemo(dataset) && (rules?.thoroughness ?? 'NORMAL') === 'NORMAL' ? DEMO_MOVE_LIMIT : '';
}
