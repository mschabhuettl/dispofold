// The parts of Für Fachleute from the switched on extensions (views/experts.js), once at the start: two extensions
// with the same part make expertSections throw; then none of their parts is shown, the core's parts stay and the page
// says why, and the program starts as usual.
import { expertSections } from './plugins.js';

/** { sections: expertSections(plugins, enabled), problem: null }, or no sections and the reason. */
export function extensionParts(plugins, enabled) {
  try {
    return { sections: expertSections(plugins, enabled), problem: null };
  } catch (e) {
    return { sections: [], problem: e.message };
  }
}
