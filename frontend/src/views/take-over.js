// Daten übernehmen: a guided flow with a step bar, Zurück and Weiter, each step an address (#/uebernehmen/<source>/
// <step>, lib/take-over-steps.js). Step 1 chooses the source (only with more than one): a plugin's import source, e.g.
// a folder of another program, or a dataset file. A source with steps (the dataset file: Datei laden, Ergebnis) gets
// the core's step Übernehmen after them; a plugin's source without steps is one step that draws itself, with the
// core's Übernehmen below it when it gives a request. Weiter is off until the step is done.
import { monthLabel } from '../lib/dates.js';
import { append, guarded, h } from '../lib/dom.js';
import { importFlow, importSteps, showBlockers, takeOverStep } from '../lib/import-flow.js';
import { info } from '../lib/info.js';
import { blockerKey, flowSteps, isDone, pickSource, reachable, stepHref } from '../lib/take-over-steps.js';
import { t } from '../lib/texts.js';

const SOURCE = 'importSource';
/** The dataset format this version reads (docs/datenformat.md); other versions the import refuses. */
const DATASET_FORMAT = 'dispofold/dataset';
const DATASET_VERSION = 2;

/** The JSON of the file chosen in a file input. */
export const readJson = (input) => new Promise((resolve, reject) => {
  const file = input.files[0];
  if (!file) return reject(new Error(t('import.pickFile')));
  file.text().then((text) => {
    try { resolve(JSON.parse(text)); } catch { reject(new Error(t('import.invalidJson'))); }
  }, reject);
});

/** What step 2 replaces: the data in Dispofold now, by their source. */
export const replacesText = (current) => (current?.people?.length
  ? t('takeOver.replaces', { source: current.source || t('takeOver.replaces.unknown') }) : t('takeOver.replaces.none'));

/** What the import refuses anyway, told when the file is read already (the server still decides); null: none. */
const refusalOf = (d) => (d?.format !== DATASET_FORMAT || !Array.isArray(d.people) || !Array.isArray(d.periods ?? [])
  ? t('takeOver.notDataset')
  : Number(d.version) !== DATASET_VERSION ? t('error.import.version', { version: d.version ?? '–' }) : null);

/** The counts of a dataset for the texts. */
const countsOf = (d) => ({ people: d.people.length, areas: d.areas?.length ?? 0, shifts: d.shifts?.length ?? 0,
  months: (d.periods ?? []).map((p) => p.month).filter(Boolean).map(monthLabel).join(', ') || '–' });

/**
 * A dataset file in two steps on Sichern: Einlesen (read, counts, nothing changes), then Übernehmen (the import,
 * keeping the changes made in Dispofold if chosen).
 */
export function fileSource(ctx, current, { level = 'h2' } = {}) {
  const { api } = ctx;
  const result = h('div', { 'aria-live': 'polite' });
  const { button, runImport, previewKeep, showSummary } = importSteps(ctx, result, () => current);
  const input = h('input', { id: 'dataset-file', type: 'file', accept: '.json,application/json' });
  const keep = h('input', { id: 'dataset-keep', type: 'checkbox', checked: Boolean(current?.changedSinceImport) });
  const read = h('div', { id: 'dataset-read', 'aria-live': 'polite' });
  let data = null;
  const take = button(t('takeOver.run'), async () => {
    if (!data) return;
    if (keep.checked) return previewKeep(data);
    showSummary(await runImport((replace) => api.importDataset(data, replace), false, () => previewKeep(data)));
  }, true, true);
  take.id = 'dataset-take';
  const what = h('p.muted', { id: 'dataset-take-what' }, t('takeOver.firstRead'));
  // another file: read again first
  input.addEventListener('change', () => {
    data = null;
    take.disabled = true;
    read.replaceChildren();
    what.textContent = t('takeOver.firstRead');
  });
  const readButton = button(t('takeOver.read'), async () => {
    const d = await guarded(() => readJson(input));
    if (!d) return;
    // what the import refuses anyway, told here already (the server still decides)
    const refusal = refusalOf(d);
    if (refusal) {
      data = null;
      take.disabled = true;
      read.replaceChildren(h('p.alert.alert-error', { role: 'alert' }, refusal));
      return;
    }
    data = d;
    const counts = countsOf(d);
    read.replaceChildren(h('div.alert', { id: 'dataset-read-result' }, h('p', {}, h('strong', {}, t('takeOver.file.read', counts))),
      d.source ? h('p', {}, t('takeOver.file.source', { source: d.source })) : null));
    what.textContent = `${t('takeOver.file.what', counts)}; ${replacesText(current)}`;
    take.disabled = false;
  });
  readButton.id = 'dataset-read-run';
  return h('div', {},
    h('div.steps', {},
      h('section.step', {}, h(level, {}, t('takeOver.step1')),
        h('div.toolbar', {}, h('div.field', {}, h('label', { for: 'dataset-file' }, t('import.dataset.label')), input), readButton),
        h('p.muted', {}, t('takeOver.read.note')), read),
      h('section.step', {}, h(level, {}, t('takeOver.step2')), what,
        h('div.toolbar', {}, h('label.check-inline', {}, keep, t('data.import.keep')), info(t('help.import.keep'), t('data.import.keep')), take))),
    result);
}

/** The dataset file of the flow, kept between its steps (each step draws the page anew) until it is imported. */
const file = { data: null, name: '' };
/** "Trotzdem weiter" by source: the key of the blockers passed over (lib/take-over-steps.js, blockerKey). */
const passed = new Map();

/** A plugin's source with steps: its texts (it gives text keys) and the core's step Übernehmen with its request. */
function pluginSource(ctx, current, p) {
  const source = p.importSource;
  const base = { id: p.id, label: t(source.label), plugin: p };
  if (!source.steps) return base;
  return {
    ...base,
    steps: source.steps.map((s) => ({ ...s, label: t(s.label), missing: s.missing && t(s.missing) })),
    blockers: source.blockers && (() => source.blockers(ctx)),
    setUp: source.setUp && (() => source.setUp(ctx)),
    what: () => replacesText(current),
    via: async () => {
      const req = await source.request(ctx);
      return req && { run: (replace, keep) => ctx.api.pluginImport(p.id, req, replace, keep), preview: () => ctx.api.pluginImportPreview(p.id, req) };
    },
    done: () => passed.delete(p.id),
  };
}

/** A source, a step or a request of a plugin that failed: what it says, and the way back to the step Quelle. */
const failure = (e) => h('div.alert.alert-error', { id: 'take-over-failed', role: 'alert' },
  h('p', {}, t('takeOver.failed', { message: e?.message || String(e) })),
  h('p', {}, h('a', { href: '#/uebernehmen/quelle' }, t('takeOver.otherSource'))));

/** What blocks the planning by the source (none without blockers); one that fails is a blocker itself. */
async function blockersOf(source) {
  if (!source?.blockers) return [];
  try { return (await source.blockers()) ?? []; } catch (e) { return [{ text: t('takeOver.blockers.failed', { message: e?.message || String(e) }) }]; }
}

/** The core's source: a dataset file in the steps Datei laden and Ergebnis, then the core's step Übernehmen. */
function datasetSource(ctx, current) {
  return {
    id: 'datei',
    label: t('takeOver.source.file'),
    steps: [
      { id: 'laden', label: t('takeOver.step.load'), missing: t('takeOver.missing.file'), ready: () => Boolean(file.data),
        render(root, _ctx, next) {
          const input = h('input', { id: 'dataset-file', type: 'file', accept: '.json,application/json' });
          const read = h('div', { id: 'dataset-read', 'aria-live': 'polite' });
          const show = () => read.replaceChildren(file.data ? h('p.alert', { id: 'dataset-read-result' },
            t('takeOver.file.loaded', { name: file.name, ...countsOf(file.data) })) : '');
          // choosing the file loads it: checked here already, nothing changes in Dispofold; of two files chosen one
          // after the other only the last one counts, with its own name
          let chosen = 0;
          input.addEventListener('change', async () => {
            const mine = ++chosen;
            const name = input.files[0]?.name ?? '';
            file.data = null;
            show();
            next();
            const d = await guarded(() => readJson(input));
            if (mine !== chosen || !d) return;
            const refusal = refusalOf(d);
            if (refusal) {
              read.replaceChildren(h('p.alert.alert-error', { role: 'alert' }, refusal));
              return;
            }
            Object.assign(file, { data: d, name });
            show();
            next();
          });
          show();
          root.append(h('div.field', {}, h('label', { for: 'dataset-file' }, t('import.dataset.label')), input),
            h('p.muted', {}, t('takeOver.load.note')), read);
        } },
      { id: 'ergebnis', label: t('takeOver.step.result'), missing: t('takeOver.missing.file'), ready: () => Boolean(file.data),
        render(root) {
          const d = file.data;
          root.append(h('div.alert', { id: 'dataset-result' }, h('p', {}, t('takeOver.file.name', { name: file.name })),
            h('p', {}, h('strong', {}, t('takeOver.file.read', countsOf(d)))),
            d.source ? h('p', {}, t('takeOver.file.source', { source: d.source })) : null),
          h('p.muted', {}, t('takeOver.result.note')));
        } },
    ],
    what: () => `${t('takeOver.file.name', { name: file.name })}: ${t('takeOver.file.what', countsOf(file.data))}; ${replacesText(current)}`,
    via: () => {
      const data = file.data;
      return { data, run: (replace, keep) => ctx.api.importDataset(data, replace, keep), preview: () => ctx.api.importPreview(data) };
    },
    done: () => Object.assign(file, { data: null, name: '' }),
  };
}

/** A step's ready, or false when it fails. */
const readyOf = async (step, ctx) => { try { return Boolean(await step.ready(ctx)); } catch { return false; } };

/**
 * The short form once a source is set up (setUp): the steps of the setup as one line with "ändern", the other steps
 * one below the other, then the core's step Übernehmen; with blockers its button waits for "Trotzdem übernehmen".
 * next() of a step draws the steps after it and Übernehmen again.
 */
function shortForm(root, ctx, source, current) {
  const setup = source.steps.filter((s) => s.setup);
  const steps = source.steps.filter((s) => !s.setup);
  root.append(h('h1', {}, t('nav.takeOver')), h('p', { id: 'take-over-setup' }, t('takeOver.setUp'), ' ',
    setup.map((s) => `${s.label} ✓`).join(' '), ' ', h('a', { href: stepHref(source.id, source.steps[0].id) }, t('takeOver.change'))));
  const boxes = steps.map((s) => h('section.step', { 'data-step': s.id }));
  const take = h('section.step', { id: 'take-over-short-take' });
  root.append(...boxes, take);
  let drawing = false;
  const failed = new Set(); // steps that could not draw themselves: no Übernehmen past them
  let drawn = 0; // of two draws one after the other only the later one counts
  const drawTake = async () => {
    const mine = ++drawn;
    if (failed.size) return take.replaceChildren();
    const ready = await Promise.all(steps.map((s) => readyOf(s, ctx)));
    if (mine !== drawn) return undefined;
    const open = steps.find((_s, i) => !ready[i]);
    if (open) return take.replaceChildren(h('p.muted', { id: 'take-over-missing' }, open.missing ?? t('takeOver.missing.step', { step: open.label })));
    const [blockers, via] = await Promise.all([blockersOf(source), source.via().catch((e) => ({ failed: e }))]);
    if (mine !== drawn) return undefined;
    if (via?.failed) return take.replaceChildren(failure(via.failed));
    return take.replaceChildren(h('h2', {}, t('takeOver.step.take')), h('p', { id: 'take-over-what' }, source.what()),
      via ? takeOverStep(ctx, { via, current, blockers, onDone: () => source.done(), corrections: Boolean(source.plugin) }) : h('p.alert.alert-error', { role: 'alert' }, t('data.plugin.incomplete')));
  };
  const drawFrom = (first) => {
    drawing = true;
    steps.slice(first).forEach((s, k) => {
      const i = first + k;
      boxes[i].replaceChildren(h('h2', {}, s.label));
      try {
        s.render(boxes[i], ctx, () => (drawing ? undefined : drawFrom(i + 1)));
        failed.delete(s.id);
      } catch (e) {
        boxes[i].append(failure(e));
        failed.add(s.id);
      }
    });
    drawing = false;
    return drawTake();
  };
  return drawFrom(0);
}

/** The label of a step of the bar. */
function stepLabel(step, source) {
  if (step.id === 'quelle') return t('takeOver.step.source');
  if (step.id === 'uebernehmen') return t('takeOver.step.take');
  return step.step ? step.step.label : source.label;
}

/**
 * Whether each step is done (a step's ready may be a promise; one that fails counts as not done). The last step of the
 * source is done with blockers only when they were passed over.
 */
async function doneOf(steps, source, ctx, blockers) {
  const last = steps.findLastIndex((s) => s.step);
  return Promise.all(steps.map(async (s, i) => {
    if (s.id === 'quelle') return Boolean(source);
    if (!s.step) return false;
    try { return isDone(await s.step.ready(ctx), i === last ? blockers : [], passed.get(source.id)); } catch { return false; }
  }));
}

/** Leaving the page drops the file loaded; a step of the flow keeps it (the page is drawn anew for each step). */
let within = false; // the page is drawn for a step of the flow after another one (not when opened)
let heading = null; // the heading of the step drawn, focused once the page is placed
const leave = () => {
  within = location.hash.startsWith('#/uebernehmen');
  if (!within) Object.assign(file, { data: null, name: '' });
};

/** The heading of a step; after a step change it takes the focus once the page is placed (render), for keyboard and reader. */
function stepHeading(text, tag = 'h2') {
  const el = h(tag, { tabindex: '-1' }, text);
  heading = el;
  return el;
}

export async function render(root, ctx, params = []) {
  heading = null;
  await draw(root, ctx, params);
  // main.js places the page right after this: then the focus can move to it
  const target = within ? heading : null;
  if (target) setTimeout(() => target.focus?.(), 0);
  return leave;
}

async function draw(root, ctx, params) {
  // the address when the page was asked for: no longer the same, another page was opened meanwhile
  const asked = location.hash;
  const current = await ctx.dataset().catch(() => null);
  // a plugin's source that fails (a text key that is not there): shown in step 1, not to be chosen
  const sourceOf = (p) => {
    try { return pluginSource(ctx, current, p); } catch (e) { return { id: p.id, label: p.id, plugin: p, failed: e }; }
  };
  const sources = [...ctx.plugins.filter((p) => p.importSource).map(sourceOf), datasetSource(ctx, current)];
  // a plugin with an import source that is off: offered in step 1, switched on at Weiter
  const off = (ctx.importSourcesOff ?? []).map((p) => ({ ...sourceOf(p), off: true }));
  const choice = sources.length + off.length > 1;
  let stored = null;
  try { stored = localStorage.getItem(SOURCE); } catch { /* the first one then */ }
  const picked = pickSource(sources, params, stored);
  let { source } = picked;
  if (source?.failed) {
    if (picked.step !== 'quelle') {
      root.append(h('h1', {}, t('nav.takeOver')), failure(source.failed));
      return;
    }
    source = null;
  }
  if (source && params[0] === source.id) {
    try { localStorage.setItem(SOURCE, source.id); } catch { /* not remembered */ }
  }
  // set up and no step named: the short form
  if (source?.setUp && picked.step == null && await Promise.resolve().then(source.setUp).catch(() => false)) return shortForm(root, ctx, source, current);
  const steps = flowSteps(source, { choice: choice || picked.step === 'quelle' });
  const blockers = await blockersOf(source);
  const done = await doneOf(steps, source, ctx, blockers);
  const { index, redirected } = reachable(steps, done, picked.step);
  const step = steps[index];
  // the address names the step shown (also when none was named, and the step Quelle shown for a bare address, which
  // would lead to the source remembered later), so the browser's Zurück leads back to it; a source without steps keeps
  // its own address
  if ((redirected || (picked.step == null && step.id) || (step.id === 'quelle' && params[0] !== 'quelle')) && location.hash === asked) history.replaceState(null, '', step.id === 'quelle' ? '#/uebernehmen/quelle' : stepHref(source.id, step.id));

  const bar = h('ol.take-over-steps', { id: 'take-over-steps', 'aria-label': t('takeOver.steps') });
  // done steps have a check mark; a step up to the first open one is a link (none of a plugin still off)
  const drawBar = (shown, at, doneList = done) => {
    const open = reachable(shown, doneList, null).index;
    bar.replaceChildren(...shown.map((s, i) => {
      const text = `${i + 1} ${stepLabel(s, source)}${doneList[i] && i !== at ? ' ✓' : ''}`;
      const href = s.id === 'quelle' ? '#/uebernehmen/quelle' : stepHref(source.id, s.id);
      return h('li', { 'data-step': s.id ?? source.id, class: doneList[i] && i !== at ? 'done' : null },
        i === at ? h('span', { 'aria-current': 'step' }, text) : i <= open && !source?.off ? h('a', { href }, text) : h('span.muted', {}, text));
    }));
  };
  drawBar(steps, index);

  const body = h('div', { id: 'take-over-source' });
  const nav = h('div.toolbar.take-over-nav', { id: 'take-over-nav' });
  root.append(h('h1', {}, t('nav.takeOver')), bar);
  if (redirected && step.id !== 'quelle') root.append(h('p.alert', { id: 'take-over-first', role: 'note' }, t('takeOver.firstOpen', { step: stepLabel(step, source) })));
  root.append(body, nav);
  const back = index > 0 && h('a.btn.btn-secondary', { href: steps[index - 1].id === 'quelle' ? '#/uebernehmen/quelle'
    : stepHref(source.id, steps[index - 1].id) }, t('takeOver.back'));

  // step 1: the source; before the choice the bar shows only this step, then the steps of the chosen source
  if (step.id === 'quelle') {
    const weiter = h('button.btn.btn-primary', { type: 'button', id: 'take-over-next', disabled: !source }, t('takeOver.next'));
    weiter.setAttribute('aria-describedby', 'take-over-missing');
    const missing = h('span.muted', { id: 'take-over-missing', 'aria-live': 'polite' }, source ? '' : t('takeOver.missing.source'));
    body.append(h('fieldset.source-choice', { id: 'take-over-sources' }, stepHeading(t('takeOver.source.question'), 'legend'),
      [...sources, ...off].map((s) => {
        const radio = h('input', { type: 'radio', name: 'take-over-source', id: `source-${s.id}`, value: s.id, checked: s === source,
          disabled: Boolean(s.failed) });
        radio.addEventListener('change', () => {
          if (!radio.checked) return;
          source = s;
          weiter.disabled = false;
          missing.textContent = '';
          drawBar(flowSteps(s, { choice: true }), 0, [true]);
        });
        return h('label.check-inline', { for: `source-${s.id}` }, radio, ' ', s.label, s.off && h('span.muted', {}, ' ', t('takeOver.source.off')),
          s.failed && h('span.muted', {}, ' ', t('takeOver.source.failed')));
      })));
    weiter.addEventListener('click', async () => {
      if (source.off) {
        // the question of Erweiterungen: a plugin sees all planning data
        if (!confirm(t('extensions.confirmOn', { name: source.label }))) return;
        if (!await guarded(() => ctx.api.setExtension(source.id, true))) return;
      }
      try { localStorage.setItem(SOURCE, source.id); } catch { /* not remembered */ }
      if (!source.off) {
        location.hash = stepHref(source.id);
        return;
      }
      // the program anew, with the plugin's pages, at its step after Quelle (no hash change: the route is not there before)
      history.replaceState(null, '', stepHref(source.id));
      location.reload();
    });
    nav.append(weiter, missing);
    return;
  }

  // a plugin's source without steps: one step, as before the flow
  if (!step.step && step.id !== 'uebernehmen') {
    const box = h('div', {});
    body.append(box);
    let request = null;
    try {
      request = await source.plugin.importSource.render(box, ctx);
    } catch (e) {
      box.append(failure(e));
    }
    // a source that only gives its request: the core's step Übernehmen below its form, its button the confirmation
    if (typeof request === 'function') {
      body.append(stepHeading(t('takeOver.step.take')), h('p.muted', {}, replacesText(current)),
        importFlow(ctx, source.id, request, { current, confirmFirst: false }));
    }
    if (back) nav.append(back);
    return;
  }

  // the core's step Übernehmen; the blockers passed over named once more
  if (step.id === 'uebernehmen') {
    let via;
    try {
      via = await source.via();
    } catch (e) {
      body.append(stepHeading(t('takeOver.step.take')), failure(e));
      nav.append(back);
      return;
    }
    append(body, [stepHeading(t('takeOver.step.take')),
      blockers.length ? h('p.alert', { id: 'take-over-skipped', role: 'note' }, t('takeOver.skipped', { list: blockers.map((b) => b.text).join('; ') })) : null,
      h('p', { id: 'take-over-what' }, source.what()),
      via ? takeOverStep(ctx, { via, current, onDone: () => source.done(), corrections: Boolean(source.plugin) }) : h('p.alert.alert-error', { role: 'alert' }, t('data.plugin.incomplete'))]);
    nav.append(back);
    return;
  }

  // a step of the source: Weiter once it is ready; after the last one with blockers only with "Trotzdem weiter"
  const next = steps[index + 1];
  const last = next.id === 'uebernehmen';
  let own = last ? blockers : [];
  const weiter = h('button.btn.btn-primary', { type: 'button', id: 'take-over-next', disabled: !done[index],
    'aria-describedby': 'take-over-missing' }, t('takeOver.next'));
  const missing = h('span.muted', { id: 'take-over-missing', 'aria-live': 'polite' });
  const anyway = last && source.blockers ? h('input', { type: 'checkbox', id: 'take-over-anyway' }) : null;
  const anywayLabel = anyway && h('label.check-inline', {}, anyway, t('takeOver.anyway'));
  const shown = anyway && h('div.take-over-blockers', { id: 'take-over-blockers' });
  // the tick only with blockers, ticked when exactly these were passed over
  const showAnyway = () => {
    if (!anyway) return;
    showBlockers(shown, own);
    anywayLabel.hidden = !own.length;
    anyway.checked = own.length > 0 && passed.get(source.id) === blockerKey(own);
  };
  showAnyway();
  // next() of the step: asks ready again and, after the last step, the blockers (a new result may have others)
  // next() asks again (again: true); of two one after the other only the later answer counts, and Weiter waits for
  // it. A tick only draws anew with what is known: it neither drops a question on its way nor a Weiter asked for.
  let asks = 0;
  let asking = false;
  let wantGo = false;
  const refresh = async ({ go = false, again = true } = {}) => {
    if (go) wantGo = true;
    const mine = again ? ++asks : asks;
    if (again) asking = true;
    let ready = false;
    try { ready = await step.step.ready(ctx); } catch { /* not ready */ }
    if (mine !== asks) return;
    if (last && again) {
      const now = await blockersOf(source);
      if (mine !== asks) return;
      own = now;
      showAnyway();
    }
    if (again) asking = false;
    done[index] = isDone(ready, own, passed.get(source.id));
    weiter.disabled = !done[index] || asking;
    missing.textContent = done[index] ? '' : ready ? t('takeOver.missing.blockers') : step.step.missing ?? '';
    drawBar(steps, index);
    // a step answering after its page was left (an Einlesen still running) leads nowhere
    if (done[index] && wantGo && !asking && body.isConnected) {
      wantGo = false;
      location.hash = stepHref(source.id, next.id);
    }
  };
  anyway?.addEventListener('change', () => {
    if (anyway.checked) passed.set(source.id, blockerKey(own));
    else passed.delete(source.id);
    refresh({ again: false });
  });
  weiter.addEventListener('click', () => { location.hash = stepHref(source.id, next.id); });
  body.append(stepHeading(step.step.label));
  try {
    await step.step.render(body, ctx, (o) => refresh(o));
  } catch (e) {
    body.append(failure(e));
    if (back) nav.append(back);
    return;
  }
  if (back) nav.append(back);
  append(nav, [shown, anywayLabel, weiter, missing]);
  refresh({ again: false });
}
