// Eingaben of the month: absences (entered and shown as date ranges, stored per day), days off, wishes and fixed duties,
// for the person chosen at the top (the lists show that person or everybody), with links to the sections. Every
// "Hinzufügen" and "Entfernen" is saved at once via PUT /api/periods/{month}; the toast offers to undo the last one.
import { dayLabel, monthDates, monthLabel } from '../lib/dates.js';
import { append, guarded, h, toast } from '../lib/dom.js';
import { absenceName, personName } from '../lib/grid-model.js';
import { absenceRanges, applyChange, change, daysOf, inverse, stillApplies } from '../lib/period-merge.js';
import { messageText } from '../lib/codes.js';
import { info } from '../lib/info.js';
import { t } from '../lib/texts.js';
import { createUndo } from '../lib/undo.js';

const WISH_KINDS = { DUTY: t('inputs.wish.duty'), SHIFT: t('inputs.wish.shift'), NOT_SHIFT: t('inputs.wish.notShift') };

/**
 * The shifts of the person's areas for the forms; without one (and a person chosen) the wish form offers only
 * "arbeiten" and says why instead of an empty shift choice.
 */
export function shiftChoices(dataset, person) {
  const shifts = dataset.shifts.filter((s) => person?.areaIds.includes(s.areaId));
  const none = Boolean(person) && !shifts.length;
  return { shifts, none, wishKinds: none ? ['DUTY'] : Object.keys(WISH_KINDS), wishNote: none ? t('inputs.wishNoShifts') : null };
}

export async function render(root, ctx) {
  const { api, month } = ctx;
  const [dataset, loaded, rules, state] = await Promise.all([ctx.dataset(), api.period(month), api.rules(),
    api.planState(month).catch(() => null)]);
  const closed = state?.plan?.status === 'CLOSED';
  // closed months are read-only; viewers never see wishes (the server does not send them)
  const canEdit = ctx.canEdit && !closed;
  const showWishes = ctx.canEdit;
  const emptyPeriod = () => ({ month, absences: [], wishes: [], fixed: [], previousDuties: [] });
  let period = { ...emptyPeriod(), ...loaded };
  const people = [...dataset.people].sort((a, b) => personName(a).localeCompare(personName(b), 'de'));
  const byId = new Map(people.map((p) => [p.id, p]));
  const shifts = new Map(dataset.shifts.map((s) => [s.id, s]));
  const types = new Map(dataset.absenceTypes.map((type) => [type.code, type]));
  const dates = monthDates(month);
  const limit = rules.maxWishesPerPerson;
  // the days of the last change, marked and scrolled to once
  let marked = { list: null, keys: new Set() };
  let scrollToMarked = false;
  // one change at a time: a click while one is being saved is ignored, so each change starts from the version shown
  let busy = false;
  let replacedCells = { cells: [], planHash: null }; // what the last PUT replaced in the plan, and the plan after it
  let left = false; // the page was left: no undo any more
  // one level of undo; after a refused one (409) the newer version is loaded
  const undo = createUndo({ reload });

  const name = (id) => (byId.has(id) ? personName(byId.get(id)) : id);
  const shiftLabel = (id) => (id ? `${shifts.get(id)?.code ?? id} ${shifts.get(id)?.name ?? ''}` : t('inputs.free'));
  const dateInput = (id) => h('input', { id, type: 'date', min: dates[0], max: dates.at(-1) });
  /** Shift choices limited to the areas of the chosen person. */
  const shiftSelects = [];
  const shiftSelect = (id) => {
    const select = h('select', { id });
    shiftSelects.push(select);
    return select;
  };
  const fillShifts = () => {
    const { shifts: own, none, wishKinds, wishNote } = shiftChoices(dataset, byId.get(shownPerson));
    for (const select of shiftSelects) {
      select.replaceChildren();
      append(select, own.map((s) => h('option', { value: s.id }, `${s.code} ${s.name}`)));
    }
    // without a shift in the person's areas there is no Vorgabe with a duty ("Hinzufügen" would save a free day)
    noShifts.hidden = !none;
    for (const el of root.querySelector('#fix-shift')?.closest('.inputs-form').querySelectorAll('input, select, button') ?? []) el.disabled = none;
    // and no wish for a shift: the text says why instead of an empty shift choice
    const kind = root.querySelector('#wish-kind');
    if (kind) {
      for (const option of kind.options) option.disabled = !wishKinds.includes(option.value);
      if (!wishKinds.includes(kind.value)) kind.value = 'DUTY';
      root.querySelector('#wish-shift').closest('.field').hidden = none;
      wishNoShifts.textContent = wishNote ?? '';
      wishNoShifts.hidden = !none;
      wishShiftNeeded();
    }
  };
  const problems = h('div', { 'aria-live': 'polite' });
  const noShifts = h('p.muted', { hidden: true }, t('inputs.noShifts'));
  const wishNoShifts = h('p.muted', { hidden: true });

  const sections = {
    absences: h('div', {}),
    wishes: h('div', {}),
    fixed: h('div', {}),
  };

  // the person the forms enter for; the lists show only that person, or everybody
  let shownPerson = '';
  const filter = h('select', { id: 'inputs-filter', onchange: () => {
    shownPerson = filter.value;
    personChanged();
    draw();
  } }, h('option', { value: '' }, t('inputs.filter.all')), people.map((p) => h('option', { value: p.id }, personName(p))));

  // links to the sections with a list (buttons: a link to an anchor would be taken for a page of the program)
  const jumpTo = (key, label) => h('button.btn-link', { type: 'button', onclick: () => {
    const heading = root.querySelector(`#h-${key}`);
    heading.scrollIntoView({ block: 'start' });
    heading.focus({ preventScroll: true });
  } }, label);
  root.append(h('h1', {}, t('inputs.title', { month: monthLabel(month) })),
    canEdit ? problems
      : h('p.alert', {}, closed ? (ctx.canEdit ? t('inputs.closed') : t('common.closedReadonly')) : t('inputs.readonly')),
    h('nav.jump-links', { 'aria-label': t('inputs.jumpLabel') }, jumpTo('absences', t('inputs.section.absences')),
      showWishes && jumpTo('wishes', t('inputs.section.wishes')), jumpTo('fixed', t('inputs.section.fixed'))),
    h('div.toolbar', {}, h('div.field', {}, h('div.with-info', {}, h('label', { for: 'inputs-filter' }, t('inputs.filter')),
      info(t('help.field.inputs.filter'), t('inputs.filter'))), filter)),
    section(t('inputs.section.absences'), 'absences', t('help.field.inputs.absences'), canEdit && addForm('abs', [
      [t('inputs.from'), dateInput('abs-from'), t('help.field.inputs.absenceFrom')], [t('inputs.to'), dateInput('abs-to'), t('help.field.inputs.absenceTo')],
      [t('inputs.type'), h('select', { id: 'abs-type' }, dataset.absenceTypes.map((type) => h('option', { value: type.code }, `${type.code} ${type.name}`))), t('help.field.inputs.absenceType')],
    ], () => {
      const days = daysEntered('abs-from', 'abs-to');
      const typeCode = val('abs-type');
      if (days) add('absences', days, (date) => ({ personId: shownPerson, date, typeCode }));
    })),
    // '' instead of false: root.append would print "false"
    !canEdit ? '' : section(t('inputs.section.free'), 'free', t('help.field.inputs.free'), addForm('free', [
      [t('inputs.date'), dateInput('free-from'), t('help.field.inputs.freeFrom')], [t('inputs.until'), dateInput('free-to'), t('help.field.inputs.freeTo')],
      [t('inputs.type'), h('select', { id: 'free-kind' }, h('option', { value: 'wish' }, t('inputs.freeKind.wish')),
        h('option', { value: 'fixed' }, t('inputs.freeKind.fixed'))), t('help.field.inputs.freeKind')],
    ], () => {
      const days = daysEntered('free-from', 'free-to');
      const personId = shownPerson;
      if (!days) return;
      if (val('free-kind') === 'wish') add('wishes', days, (date) => ({ personId, date, kind: 'OFF', shiftId: null }));
      else add('fixed', days, (date) => ({ personId, date, shiftId: null }));
    })),
    !showWishes ? '' : section(t('inputs.section.wishes'), 'wishes', t('help.field.inputs.wishes'), canEdit && addForm('wish', [
      [t('inputs.date'), dateInput('wish-date'), t('help.field.inputs.wishDate')], [t('inputs.until'), dateInput('wish-to'), t('help.field.inputs.wishTo')],
      [t('inputs.type'), h('select', { id: 'wish-kind', onchange: wishShiftNeeded }, Object.entries(WISH_KINDS).map(([k, v]) => h('option', { value: k }, v))), t('help.field.inputs.wishKind')],
      [t('inputs.wishShift'), shiftSelect('wish-shift'), t('help.field.inputs.wishShift')],
    ], () => {
      const days = daysEntered('wish-date', 'wish-to');
      const kind = val('wish-kind');
      const shiftId = kind === 'DUTY' ? null : val('wish-shift') || null;
      if (days) add('wishes', days, (date) => ({ personId: shownPerson, date, kind, shiftId }));
    }), [h('p.muted', {}, t('inputs.wishLimit', { limit })), canEdit && wishNoShifts]),
    section(t('inputs.section.fixed'), 'fixed', t('help.field.inputs.fixed'), canEdit && addForm('fix', [
      [t('inputs.date'), dateInput('fix-date'), t('help.field.inputs.fixedDate')], [t('inputs.until'), dateInput('fix-to'), t('help.field.inputs.fixedTo')],
      [t('inputs.duty'), shiftSelect('fix-shift'), t('help.field.inputs.fixedShift')],
    ], () => {
      const days = daysEntered('fix-date', 'fix-to');
      const shiftId = val('fix-shift') || null;
      if (days) add('fixed', days, (date) => ({ personId: shownPerson, date, shiftId }));
    }), canEdit && noShifts),
  );
  if (canEdit) {
    wishShiftNeeded();
    personChanged();
  }

  /** The shift of a wish only for "Schicht …" and "nicht Schicht …". */
  function wishShiftNeeded() {
    const kind = root.querySelector('#wish-kind')?.value;
    const shift = root.querySelector('#wish-shift');
    if (shift) shift.disabled = kind === 'DUTY';
  }

  /** The forms enter for the chosen person; without one they ask to choose one first. */
  function personChanged() {
    for (const form of root.querySelectorAll('.inputs-form')) form.hidden = !shownPerson;
    for (const note of root.querySelectorAll('.inputs-choose')) note.hidden = Boolean(shownPerson);
    fillShifts();
  }

  function section(title, key, help, form, note) {
    const id = `h-${key}`;
    return h('section.section', { 'aria-labelledby': id }, h('h2', { id, tabindex: '-1' }, title, info(help, title)), note,
      form && h('p.muted.inputs-choose', {}, t('inputs.choosePerson')), form, sections[key]);
  }

  /** Fields: [label, control, help (optional)]. */
  function addForm(prefix, fields, onAdd) {
    return h('div.toolbar.inputs-form', {}, fields.map(([label, control, help]) => h('div.field', {},
      help ? h('div.with-info', {}, h('label', { for: control.id }, label), info(help, label)) : h('label', { for: control.id }, label), control)),
      h('button.btn.btn-secondary', { type: 'button', onclick: onAdd }, t('inputs.add')));
  }

  function val(id) {
    return root.querySelector(`#${id}`).value;
  }

  /** The days of a date and an optional end, all in the month; null (with a message) when they are not. */
  function daysEntered(fromId, toId) {
    const from = val(fromId);
    const to = val(toId) || from;
    const message = !from ? t('inputs.dateMissing')
      : [from, to].some((d) => d < dates[0] || d > dates.at(-1)) ? t('inputs.dateOutside', { month: monthLabel(month) })
        : to < from ? t('inputs.rangeOrder') : null;
    if (message) toast(message, true);
    return message ? null : daysOf(from, to);
  }

  /** One entry per day for the chosen person, replacing what the person has on these days in that list. */
  function add(list, days, entry) {
    save(change(period, list, shownPerson, days, days.map(entry)), t('inputs.addedSaved'));
  }

  function remove(list, personId, days) {
    save(change(period, list, personId, days, []), t('inputs.removedSaved'));
  }

  /** Saves one change at once; the toast offers to undo it. */
  async function save(c, message) {
    if (busy) return;
    busy = true;
    let result;
    try {
      result = await saveChange(c);
    } finally {
      busy = false;
    }
    if (!result || left) return;
    // the plan cells the change replaced: its undo brings them back while the plan is as the change left it
    const { cells: replaced, planHash } = replacedCells;
    marked = { list: c.list, keys: new Set(c.after.map((e) => `${e.personId}|${e.date}`)) };
    scrollToMarked = true;
    draw();
    const revision = period.revision; // the revision this change left: a newer one makes the undo a 409
    undo.keep(result === 'reapplied' ? t('inputs.conflict.reapplied') : message, () => {
      marked = { list: null, keys: new Set() };
      return put({ ...applyChange(period, inverse(c)), revision, undo: true, ...(replaced.length ? { restoreCells: replaced, restoreHash: planHash } : {}) });
    });
  }

  /**
   * Someone else saved meanwhile (409): their version is loaded, and the change is made again on it if its days are
   * as they were; otherwise it is dropped with a message. Returns true, 'reapplied' or false (not saved).
   */
  async function saveChange(c) {
    try {
      await put(applyChange(period, c));
      return true;
    } catch (e) {
      if (e.code !== 'period.conflict') return failed(e);
    }
    if (!(await reload())) return false;
    if (!stillApplies(period, c)) {
      toast(t('inputs.conflict.changed'), true);
      return false;
    }
    try {
      await put(applyChange(period, c));
    } catch (e) {
      return failed(e);
    }
    return 'reapplied';
  }

  /**
   * PUT of the whole month with the revision it was read with; the answer is the stored month with the next revision
   * and the plan cells that added or changed Vorgaben replaced (kept in replacedCells with the plan's planHash).
   */
  async function put(next) {
    const { replacedCells: cells = [], planHash = null, restoreCells: _, restoreHash: __, undo: ___, ...stored } = (await api.savePeriod(month, next)) ?? next;
    replacedCells = { cells, planHash };
    problems.replaceChildren();
    period = { ...emptyPeriod(), ...stored }; // the server drops entries with unknown ids
    draw();
  }

  async function reload() {
    const loadedNow = await guarded(() => api.period(month));
    if (!loadedNow) return false;
    period = { ...emptyPeriod(), ...loadedNow };
    undo.clear(); // a newer version: the last change can no longer be undone
    marked = { list: null, keys: new Set() };
    draw();
    return true;
  }

  function failed(e) {
    const errors = e.body?.errors ?? [];
    if (errors.length) {
      // every finding, not only the first (e.g. a date outside the month)
      problems.replaceChildren(h('div.alert.alert-error', { role: 'alert' }, h('strong', {}, e.message),
        h('ul', {}, errors.map((x) => h('li', {}, messageText(x))))));
      problems.scrollIntoView({ block: 'nearest' });
    }
    toast(e.message, true);
    return false;
  }

  const shown = (rows) => rows.filter((r) => !shownPerson || r.personId === shownPerson);

  /** Absences: one row per range of consecutive days of one person and type; removing a row removes all its days. */
  function rangeTable() {
    const ranges = shown(absenceRanges(period.absences)).sort((a, b) => a.from.localeCompare(b.from) || name(a.personId).localeCompare(name(b.personId), 'de'));
    if (!ranges.length) return h('p.muted', {}, t('inputs.none'));
    const label = (r) => (r.from === r.to ? dayLabel(r.from) : t('inputs.range', { from: dayLabel(r.from), to: dayLabel(r.to) }));
    return h('table.data', { 'data-table': 'absences' },
      h('thead', {}, h('tr', {}, h('th', {}, t('inputs.col.range')), h('th', {}, t('inputs.person')), h('th', {}, t('inputs.type')), h('th.num', {}, t('inputs.col.days')),
        canEdit && h('th', {}, ''))),
      h('tbody', {}, ranges.map((r) => h('tr', markedRow('absences', r.entries), h('td', {}, label(r)), h('td', {}, name(r.personId)), h('td', {}, `${r.typeCode} ${absenceName(r.typeCode, types)}`),
        h('td.num', {}, String(r.entries.length)),
        canEdit && h('td', {}, h('button.btn-link', { type: 'button', 'aria-label': t('inputs.removeRangeLabel', { range: label(r), name: name(r.personId) }),
          onclick: () => remove('absences', r.personId, r.entries.map((x) => x.date)) }, t('inputs.remove')))))));
  }

  /** Attributes of a row: marked when one of its days came with the last change. */
  function markedRow(list, entries) {
    return marked.list === list && entries.some((x) => marked.keys.has(`${x.personId}|${x.date}`)) ? { class: 'row-added' } : {};
  }

  function table(key, columns, rows) {
    const sorted = shown(rows).sort((a, b) => a.date.localeCompare(b.date) || name(a.personId).localeCompare(name(b.personId), 'de'));
    if (!sorted.length) return h('p.muted', {}, t('inputs.none'));
    return h('table.data', {},
      h('thead', {}, h('tr', {}, h('th', {}, t('inputs.date')), h('th', {}, t('inputs.person')), columns.map(([label]) => h('th', {}, label)), canEdit && h('th', {}, ''))),
      h('tbody', {}, sorted.map((r) => h('tr', markedRow(key, [r]), h('td', {}, dayLabel(r.date)), h('td', {}, name(r.personId)),
        columns.map(([, get]) => h('td', {}, get(r))),
        canEdit && h('td', {}, h('button.btn-link', { type: 'button', onclick: () => remove(key, r.personId, [r.date]), 'aria-label': t('inputs.removeLabel', { day: dayLabel(r.date), name: name(r.personId) }) }, t('inputs.remove')))))));
  }

  const wishText = (r) => (r.kind === 'OFF' ? t('inputs.wish.off') : r.kind === 'DUTY' ? t('inputs.wish.duty')
    : r.kind === 'SHIFT' ? t('inputs.wishText.shift', { shift: shiftLabel(r.shiftId) })
      : r.kind === 'NOT_SHIFT' ? t('inputs.wishText.notShift', { shift: shiftLabel(r.shiftId) }) : r.kind);

  function draw() {
    sections.absences.replaceChildren(rangeTable());
    const counts = new Map();
    for (const w of period.wishes) counts.set(w.personId, (counts.get(w.personId) ?? 0) + 1);
    sections.wishes.replaceChildren(table('wishes', [
      [t('inputs.col.wish'), wishText],
      [t('inputs.col.wishCount', { limit }), (r) => {
        const n = counts.get(r.personId);
        return n > limit ? h('strong.text-danger', {}, t('inputs.tooMany', { value: n, total: limit })) : t('common.outOf', { value: n, total: limit });
      }],
    ], period.wishes));
    sections.fixed.replaceChildren(table('fixed', [[t('inputs.duty'), (r) => shiftLabel(r.shiftId)]], period.fixed));
    // the rows of the last change: into view once (they may be far down the list)
    if (scrollToMarked) root.querySelector('tr.row-added')?.scrollIntoView({ block: 'center' });
    scrollToMarked = false;
  }
  draw();
  return () => {
    left = true;
    undo.clear();
  };
}
