// Front end of the example plugin (only in test builds): a page readers see too, a setting, an import source, a
// section under Für Fachleute and a help page. It uses only lib/plugin-api.js and the core's classes. The import source is one step; with
// localStorage "beispiel-schritte" set (frontend/scripts/check-plugins.mjs) it has steps instead: Datei wählen,
// Prüfen (with a blocker until the corrections are ticked), then the core's Übernehmen.
import { folderPicker, guarded, h, info, t } from '../../../frontend/src/lib/plugin-api.js';

const ID = 'beispiel';

/** Whether the import source has steps: only for their check (frontend/scripts/check-plugins.mjs). */
const inSteps = () => { try { return Boolean(globalThis.localStorage?.getItem('beispiel-schritte')); } catch { return false; } };

/** What the steps chose, kept between them (each step draws the page anew). */
const chosen = { file: null, corrections: false };
const STEPS = [
  { id: 'wahl', label: 'plugin.beispiel.step.wahl', missing: 'plugin.beispiel.step.wahl.missing', ready: () => Boolean(chosen.file),
    render(root, ctx, next) {
      const picker = folderPicker(ctx, { id: 'beispiel-file', files: true });
      const take = h('button.btn.btn-secondary', { id: 'beispiel-take-file', type: 'button' }, t('plugin.beispiel.takeFile'));
      take.addEventListener('click', () => {
        chosen.file = picker.value();
        next();
      });
      root.append(picker.element, h('div.row', {}, take));
    } },
  { id: 'pruefen', label: 'plugin.beispiel.step.pruefen', missing: 'plugin.beispiel.step.wahl.missing', ready: () => Boolean(chosen.file),
    render(root, _ctx, next) {
      const corrections = h('input', { id: 'beispiel-corrections', type: 'checkbox', checked: chosen.corrections });
      corrections.addEventListener('change', () => {
        chosen.corrections = corrections.checked;
        next();
      });
      root.append(h('p', { id: 'beispiel-chosen' }, `${chosen.file.root}/${chosen.file.path}`),
        h('label.check-inline', {}, corrections, t('plugin.beispiel.corrections')));
    } },
];

export default {
  id: ID,
  texts: {
    'plugin.beispiel.group': 'Beispiel',
    'plugin.beispiel.tab.start': 'Gruß',
    'plugin.beispiel.page.start': 'Die Seite der Beispiel-Erweiterung zeigt den Gruß aus ihren Einstellungen.',
    'plugin.beispiel.title': 'Beispiel',
    'plugin.beispiel.greeting': 'Gruß',
    'plugin.beispiel.greeting.help': 'Der Text auf der Seite der Erweiterung, 1 bis 40 Zeichen.',
    'plugin.beispiel.save': 'Gruß speichern',
    'plugin.beispiel.saved': 'Gruß gespeichert',
    'plugin.beispiel.import': 'Aus der Beispiel-Erweiterung',
    'plugin.beispiel.corrections': 'Die Korrekturdatei als angewendet mitgeben',
    'plugin.beispiel.step.wahl': 'Datei wählen',
    'plugin.beispiel.step.wahl.missing': 'Zuerst eine Datei wählen.',
    'plugin.beispiel.step.pruefen': 'Prüfen',
    'plugin.beispiel.takeFile': 'Diese Datei nehmen',
    'plugin.beispiel.expert': 'Beispiel für Fachleute',
    'plugin.beispiel.blocker': 'Die Korrekturdatei ist nicht als angewendet mitgegeben',
    'error.plugin.beispiel.greeting': 'Der Gruß braucht 1 bis {max} Zeichen.',
    'error.plugin.beispiel.unreadable': 'Die Datei ist kein Datensatz.',
  },
  group: { label: 'plugin.beispiel.group' },
  pages: [{
    path: 'start', tab: 'plugin.beispiel.tab.start', intro: 'plugin.beispiel.page.start', help: 'beispiel', viewer: true,
    async render(root, ctx) {
      const { gruss } = await ctx.api.plugin(ID).get('gruss');
      root.append(h('h1', {}, t('plugin.beispiel.title')), h('p', { id: 'beispiel-gruss' }, gruss));
    },
  }],
  // a section under Einstellungen → Für Fachleute; it shows the parts of its address after its id and needs no month
  expert: [{
    id: 'beispiel-gruss', label: 'plugin.beispiel.expert', help: 'beispiel', month: false,
    async render(root, ctx, params) {
      const { gruss } = await ctx.api.plugin(ID).get('gruss');
      root.append(h('p', { id: 'beispiel-expert' }, gruss), h('p', { id: 'beispiel-expert-params' }, params.join('/')));
    },
  }],
  settings: {
    render(root, ctx) {
      const input = h('input', { id: 'beispiel-greeting', type: 'text', maxlength: 40 });
      ctx.api.plugin(ID).get('einstellungen').then((s) => { input.value = s.gruss ?? ''; }, () => {});
      const save = h('button.btn.btn-primary', { id: 'beispiel-save', type: 'button' }, t('plugin.beispiel.save'));
      save.addEventListener('click', () => guarded(() => ctx.api.plugin(ID).put('einstellungen', { gruss: input.value }),
        t('plugin.beispiel.saved')));
      root.append(h('div.field', {}, h('label', { for: 'beispiel-greeting' }, t('plugin.beispiel.greeting'),
        info(t('plugin.beispiel.greeting.help'), t('plugin.beispiel.greeting'))), input), h('div.row', {}, save));
    },
  },
  importSource: {
    label: 'plugin.beispiel.import',
    render(root, ctx) {
      const picker = folderPicker(ctx, { id: 'beispiel-file', files: true });
      const corrections = h('input', { id: 'beispiel-corrections', type: 'checkbox' });
      root.append(picker.element, h('label.check-inline', {}, corrections, t('plugin.beispiel.corrections')));
      return () => {
        const v = picker.value();
        return v && { root: v.root, file: v.path, corrections: corrections.checked };
      };
    },
    // the steps only for the check of a source in steps (set before the page loads); else one step
    ...(inSteps() ? { steps: STEPS } : {}),
    request: () => chosen.file && { root: chosen.file.root, file: chosen.file.path, corrections: chosen.corrections },
    blockers: () => (chosen.file && !chosen.corrections ? [{ text: t('plugin.beispiel.blocker'), href: '#/uebernehmen/beispiel/pruefen' }] : []),
  },
  help: [{ page: 'beispiel', title: 'Beispiel-Erweiterung' }],
};
