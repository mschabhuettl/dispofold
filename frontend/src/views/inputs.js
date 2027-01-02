// Eingaben of the month: absences (entered and shown as date ranges, stored per day), days off, wishes and fixed duties,
// for the person chosen at the top (the lists show that person or everybody), with links to the sections. Every
// "Hinzufügen" and "Entfernen" is saved at once via PUT /api/periods/{month}; the toast offers to undo the last one.
import { dayLabel, monthDates, monthLabel } from '../lib/dates.js';
import { append, guarded, h, toast } from '../lib/dom.js';
import { absenceName, cellHref, personName } from '../lib/grid-model.js';
import { absenceRanges, applyChange, change, daysOf, inverse, stillApplies } from '../lib/period-merge.js';
import { findPerson, parseDays, wishChanges } from '../lib/wish-entry.js';
import { wishResults } from '../lib/wish-result.js';
import { restrictionKindTest } from '../lib/restrictions.js';
import { messageText } from '../lib/codes.js';
import { info } from '../lib/info.js';
import { t } from '../lib/texts.js';
import { createUndo } from '../lib/undo.js';

/** The typed fields of the forms (not the choices, which always have a value) by id. */
const inputValues = (el) => Object.fromEntries([...el.querySelectorAll('.inputs-form input, .quick-form input')].map((i) => [i.id, i.value]));

// while the page is visible: the month as the server has it now and then, so that changes of other planners show
const REFRESH_INTERVAL_MS = 30000;
// not after this long without input on the page: the requests would keep the login alive (it ends after inactivity)
const REFRESH_IDLE_MS = 15 * 60 * 1000;

/**
 * Whether a refresh waits, as on the Dienstplan: while a change is being saved, a dialog is open or the focus is in a
 * field (the lists are drawn anew, the forms keep what is typed).
 */
export const refreshWaits = ({ saving = false, dialogOpen = false, activeTag = '' }) => saving || dialogOpen
  || ['INPUT', 'TEXTAREA', 'SELECT'].includes(activeTag);

const WISH_KINDS = { DUTY: t('inputs.wish.duty'), SHIFT: t('inputs.wish.shift'), NOT_SHIFT: t('inputs.wish.notShift') };

/**
 * The shifts of the person's areas that do not rest, for the forms; without one (and a person chosen) the wish form
 * offers only "arbeiten" and says why instead of an empty shift choice.
 */
export function shiftChoices(dataset, person) {
  const shifts = dataset.shifts.filter((s) => person?.areaIds.includes(s.areaId) && !s.resting);
  const none = Boolean(person) && !shifts.length;
  return { shifts, none, wishKinds: none ? ['DUTY'] : Object.keys(WISH_KINDS), wishNote: none ? t('inputs.wishNoShifts') : null };
}

/**
 * Typed input not saved yet: a field with a value other than the one it had when its form was last saved (the add
 * forms keep their dates after "Hinzufügen", the quick form is emptied). values and saved map field ids to values.
 */
export function hasUnsavedInput(values, saved) {
  return Object.entries(values).some(([id, value]) => value.trim() !== '' && value !== (saved[id] ?? ''));
}

/**
 * The wish being changed ("Ändern") is no longer as it was when the change began: someone else changed or removed it
 * meanwhile (the page may have fetched the newer version on its own). Saving would then overwrite their change.
 */
export function editedWishChanged(wishes, wish) {
  const now = wishes.find((w) => w.personId === wish.personId && w.date === wish.date);
  return !now || now.kind !== wish.kind || (now.shiftId ?? null) !== (wish.shiftId ?? null);
}

export async function render(root, ctx) {
  const { api, month } = ctx;
  const [dataset, loaded, rules, firstState] = await Promise.all([ctx.dataset(), api.period(month), api.rules(),
    api.planState(month).catch(() => null)]);
  let state = firstState;
  const refreshState = async () => { state = (await api.planState(month).catch(() => null)) ?? state; };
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
  const savedInput = {}; // field id -> its value when its form was last saved
  let version = 0; // counts every change of the shown period; a refresh that started before one is dropped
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

  let editing = null; // the wish being changed: it is removed when the new entry is on other days
  const quickNote = h('p.muted', { 'aria-live': 'polite' });
  const quick = {
    person: h('input', { id: 'quick-person', list: 'quick-people', autocomplete: 'off', oninput: () => quickShifts() }),
    free: h('input', { id: 'quick-free', autocomplete: 'off', placeholder: t('inputs.quick.daysExample') }),
    duty: h('select', { id: 'quick-duty' }),
    dutyDays: h('input', { id: 'quick-duty-days', autocomplete: 'off', placeholder: t('inputs.quick.daysExample') }),
  };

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
    showWishes && canEdit && quickSection(),
    h('div.toolbar', {}, h('div.field', {}, h('div.with-info', {}, h('label', { for: 'inputs-filter' }, t('inputs.filter')),
      info(t('help.field.inputs.filter'), t('inputs.filter'))), filter)),
    section(t('inputs.section.absences'), 'absences', t('help.field.inputs.absences'), canEdit && addForm('abs', [
      [t('inputs.from'), dateInput('abs-from'), t('help.field.inputs.absenceFrom')], [t('inputs.to'), dateInput('abs-to'), t('help.field.inputs.absenceTo')],
      [t('inputs.type'), h('select', { id: 'abs-type' }, dataset.absenceTypes.map((type) => h('option', { value: type.code }, `${type.code} ${type.name}`))), t('help.field.inputs.absenceType')],
    ], () => {
      const days = daysEntered('abs-from', 'abs-to');
      const typeCode = val('abs-type');
      if (!days) return;
      // a duty fixed in the plan or as a Vorgabe stays when planning again: say so, and where it is removed
      const on = (list) => list.filter((a) => a.shiftId && a.personId === shownPerson && days.includes(a.date)).map((a) => a.date);
      const vorgabe = on(period.fixed);
      const pinned = on((state?.plan?.assignments ?? []).filter((a) => a.pinned)).filter((d) => !vorgabe.includes(d));
      const label = (list) => [...new Set(list)].sort().map(dayLabel).join(', ');
      return add('absences', days, (date) => ({ personId: shownPerson, date, typeCode }), [t('inputs.addedSaved'),
        vorgabe.length && t('inputs.absenceOnFixed', { days: label(vorgabe) }),
        pinned.length && t('inputs.absenceOnPinned', { days: label(pinned) })].filter(Boolean).join(' '));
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
      if (val('free-kind') === 'wish') return add('wishes', days, (date) => ({ personId, date, kind: 'OFF', shiftId: null }));
      return add('fixed', days, (date) => ({ personId, date, shiftId: null }));
    })),
    !showWishes ? '' : section(t('inputs.section.wishes'), 'wishes', t('help.field.inputs.wishes'), canEdit && addForm('wish', [
      [t('inputs.date'), dateInput('wish-date'), t('help.field.inputs.wishDate')], [t('inputs.until'), dateInput('wish-to'), t('help.field.inputs.wishTo')],
      [t('inputs.type'), h('select', { id: 'wish-kind', onchange: wishShiftNeeded }, Object.entries(WISH_KINDS).map(([k, v]) => h('option', { value: k }, v))), t('help.field.inputs.wishKind')],
      [t('inputs.wishShift'), shiftSelect('wish-shift'), t('help.field.inputs.wishShift')],
    ], () => {
      const days = daysEntered('wish-date', 'wish-to');
      const kind = val('wish-kind');
      const shiftId = kind === 'DUTY' ? null : val('wish-shift') || null;
      if (days) return add('wishes', days, (date) => ({ personId: shownPerson, date, kind, shiftId }));
    }), [h('p.muted', {}, t('inputs.wishLimit', { limit })), canEdit && wishNoShifts]),
    section(t('inputs.section.fixed'), 'fixed', t('help.field.inputs.fixed'), canEdit && addForm('fix', [
      [t('inputs.date'), dateInput('fix-date'), t('help.field.inputs.fixedDate')], [t('inputs.until'), dateInput('fix-to'), t('help.field.inputs.fixedTo')],
      [t('inputs.duty'), shiftSelect('fix-shift'), t('help.field.inputs.fixedShift')],
    ], () => {
      const days = daysEntered('fix-date', 'fix-to');
      const shiftId = val('fix-shift') || null;
      if (days) return add('fixed', days, (date) => ({ personId: shownPerson, date, shiftId }));
    }), canEdit && noShifts),
  );
  if (canEdit) {
    wishShiftNeeded();
    personChanged();
    // typed but not saved: asked before leaving the page or changing the month
    ctx.isDirty = () => hasUnsavedInput(inputValues(root), savedInput);
  }

  // ---- quick entry of wishes: a person found by typing, days as "3, 5, 12-14", everything saved with one Enter ----
  function quickSection() {
    // the help buttons stay out of the tab order: Tab goes from field to field
    const field = (label, control, help) => {
      const button = info(help, label);
      (button.matches?.('button') ? button : button.querySelector?.('button'))?.setAttribute('tabindex', '-1');
      return h('div.field', {}, h('div.with-info', {}, h('label', { for: control.id }, label), button), control);
    };
    quickShifts();
    return h('section.section', { 'aria-labelledby': 'h-quick' }, h('h2', { id: 'h-quick', tabindex: '-1' }, t('inputs.quick.title'),
      info(t('help.field.inputs.quick'), t('inputs.quick.title'))),
    h('form.toolbar.quick-form', { onsubmit: (e) => { e.preventDefault(); quickSave(); } },
      h('datalist', { id: 'quick-people' }, people.map((p) => h('option', { value: personName(p) }))),
      field(t('inputs.person'), quick.person, t('help.field.inputs.quickPerson')),
      field(t('inputs.quick.free'), quick.free, t('help.field.inputs.quickFree')),
      field(t('inputs.quick.duty'), quick.duty, t('help.field.inputs.quickDuty')),
      field(t('inputs.quick.dutyDays'), quick.dutyDays, t('help.field.inputs.quickDays')),
      h('button.btn', { type: 'submit' }, t('inputs.quick.save'))),
    quickNote);
  }

  /** The duty choice of the typed person: any duty, or one of the shifts of the person's areas. */
  function quickShifts() {
    const found = findPerson(people, quick.person.value, personName);
    const own = found.person ? shiftChoices(dataset, found.person).shifts : [];
    const kept = quick.duty.value;
    quick.duty.replaceChildren(h('option', { value: 'DUTY' }, t('inputs.quick.anyDuty')),
      ...own.map((s) => h('option', { value: `SHIFT:${s.id}` }, t('inputs.wishText.shift', { shift: `${s.code} ${s.name}` }))));
    if ([...quick.duty.options].some((o) => o.value === kept)) quick.duty.value = kept;
  }

  function quickFail(message) {
    quickNote.className = 'alert alert-error';
    quickNote.setAttribute('role', 'alert');
    quickNote.textContent = message;
    return false;
  }

  async function quickSave() {
    const found = findPerson(people, quick.person.value, personName);
    if (found.error) return quickFail((found.error === 'many' ? t('inputs.quick.person.many', { text: quick.person.value.trim() }) : t('inputs.quick.person.none', { text: quick.person.value.trim() })));
    const free = parseDays(quick.free.value, dates);
    const days = parseDays(quick.dutyDays.value, dates);
    for (const r of [free, days]) if (r.error) return quickFail((r.error === 'range' ? t('inputs.quick.days.range', { token: r.token, month: monthLabel(month) }) : t('inputs.quick.days.syntax', { token: r.token })));
    if (editing?.personId === found.person.id && editedWishChanged(period.wishes, editing)) {
      editing = null;
      return quickFail(t('inputs.conflict.changed'));
    }
    const [kind, shiftId = null] = quick.duty.value.split(':');
    const result = wishChanges(period, found.person.id, free.days, days.days, { kind, shiftId });
    if (result.error) return quickFail((result.error === 'overlap' ? t('inputs.quick.overlap') : t('inputs.quick.empty')));
    const changes = result.changes;
    // a wish that is changed leaves its old day when the new entry is on other days
    if (editing && editing.personId === found.person.id && ![...free.days, ...days.days].includes(editing.date)) {
      changes.push(change(period, 'wishes', editing.personId, [editing.date], []));
    }
    // the note names what was entered, as the fields are emptied right after
    const dayList = (list) => list.map((d) => `${Number(d.slice(8))}.`).join(', ');
    const what = [free.days.length && t('inputs.quick.savedFree', { days: dayList(free.days) }),
      days.days.length && t('inputs.quick.savedDuty', { duty: quick.duty.selectedOptions[0]?.textContent ?? '', days: dayList(days.days) })].filter(Boolean).join('; ');
    const saved = t('inputs.quick.saved', { name: personName(found.person), what });
    if (!(await save(changes, saved))) return false;
    editing = null;
    quickNote.className = 'muted';
    quickNote.removeAttribute('role');
    quickNote.textContent = saved;
    for (const el of [quick.person, quick.free, quick.dutyDays]) el.value = '';
    quickShifts();
    quick.person.focus();
    return true;
  }

  /** "Ändern": the wish goes back into the quick form; saving replaces it. */
  function editWish(wish) {
    editing = wish;
    const day = String(Number(wish.date.slice(8)));
    quick.person.value = name(wish.personId);
    quickShifts();
    quick.free.value = wish.kind === 'OFF' ? day : '';
    quick.dutyDays.value = wish.kind === 'OFF' ? '' : day;
    if (wish.kind !== 'OFF') quick.duty.value = wish.kind === 'SHIFT' ? `SHIFT:${wish.shiftId}` : 'DUTY';
    quickNote.className = 'muted';
    // the shift rests by now: it is no choice any more
    const resting = shifts.get(wish.shiftId)?.resting;
    if (resting) quick.duty.value = 'DUTY';
    quickNote.textContent = [t('inputs.quick.editing', { name: name(wish.personId), day: dayLabel(wish.date) }),
      resting && t('inputs.quick.resting', { shift: shiftLabel(wish.shiftId) })].filter(Boolean).join(' ');
    quick.person.closest('form').scrollIntoView({ block: 'center' });
    (wish.kind === 'OFF' ? quick.free : quick.dutyDays).focus();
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

  /** Fields: [label, control, help (optional)]; onAdd returns whether it saved (or a promise of it). */
  function addForm(prefix, fields, onAdd) {
    const form = h('div.toolbar.inputs-form', {}, fields.map(([label, control, help]) => h('div.field', {},
      help ? h('div.with-info', {}, h('label', { for: control.id }, label), info(help, label)) : h('label', { for: control.id }, label), control)),
      h('button.btn.btn-secondary', { type: 'button', onclick: async () => {
        // the values as sent: the form keeps them after saving, they are no unsaved input then
        const sent = inputValues(form);
        if (await onAdd()) Object.assign(savedInput, sent);
      } }, t('inputs.add')));
    return form;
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
  function add(list, days, entry, message = t('inputs.addedSaved')) {
    return save(change(period, list, shownPerson, days, days.map(entry)), message);
  }

  function remove(list, personId, days) {
    save(change(period, list, personId, days, []), t('inputs.removedSaved'));
  }

  const applyAll = (base, cs) => cs.reduce(applyChange, base);
  const undoAll = (base, cs) => [...cs].reverse().map(inverse).reduce(applyChange, base);

  /** Saves one change (or several, in one request) at once; the toast offers to undo it. Returns whether it was saved. */
  async function save(changes, message) {
    const cs = [changes].flat();
    const c = cs[0];
    if (busy) return false;
    busy = true;
    let result;
    try {
      result = await saveChange(cs);
    } finally {
      busy = false;
    }
    if (!result || left) return false;
    // the plan cells the change replaced: its undo brings them back while the plan is as the change left it
    const { cells: replaced, planHash } = replacedCells;
    marked = { list: c.list, keys: new Set(cs.flatMap((x) => x.after).map((e) => `${e.personId}|${e.date}`)) };
    scrollToMarked = true;
    draw();
    const revision = period.revision; // the revision this change left: a newer one makes the undo a 409
    const done = result === 'reapplied' ? t('inputs.conflict.reapplied') : message;
    // an entry on a resting shift cannot come back: no undo that the server would refuse
    if (cs.some((x) => x.before.some((e) => shifts.get(e.shiftId)?.resting))) {
      undo.clear();
      toast(done);
      return true;
    }
    undo.keep(done, () => {
      marked = { list: null, keys: new Set() };
      return put({ ...undoAll(period, cs), revision, undo: true, ...(replaced.length ? { restoreCells: replaced, restoreHash: planHash } : {}) });
    });
    return true;
  }

  /**
   * Someone else saved meanwhile (409): their version is loaded, and the change is made again on it if its days are
   * as they were; otherwise it is dropped with a message. Returns true, 'reapplied' or false (not saved).
   */
  async function saveChange(cs) {
    try {
      await put(applyAll(period, cs));
      return true;
    } catch (e) {
      if (e.code !== 'period.conflict') return failed(e);
    }
    if (!(await reload())) return false;
    if (!cs.every((c) => stillApplies(period, c))) {
      toast(t('inputs.conflict.changed'), true);
      return false;
    }
    try {
      await put(applyAll(period, cs));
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
    version++;
    await refreshState(); // an entry can change the plan (a fixed day)
    draw();
  }

  async function reload() {
    const loadedNow = await guarded(() => api.period(month));
    if (!loadedNow) return false;
    period = { ...emptyPeriod(), ...loadedNow };
    version++;
    undo.clear(); // a newer version: the last change can no longer be undone
    marked = { list: null, keys: new Set() };
    await refreshState();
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
      h('tbody', {}, ranges.map((r) => h('tr', markedRow('absences', r.entries), h('td', {}, h('a', { href: cellHref(r.personId, r.from), title: t('wishOverview.show') }, label(r))), h('td', {}, name(r.personId)), h('td', {}, `${r.typeCode} ${absenceName(r.typeCode, types)}`),
        h('td.num', {}, String(r.entries.length)),
        canEdit && h('td', {}, h('button.btn-link', { type: 'button', 'aria-label': t('inputs.removeRangeLabel', { range: label(r), name: name(r.personId) }),
          onclick: () => remove('absences', r.personId, r.entries.map((x) => x.date)) }, t('inputs.remove')))))));
  }

  /** Attributes of a row: marked when one of its days came with the last change. */
  function markedRow(list, entries) {
    return marked.list === list && entries.some((x) => marked.keys.has(`${x.personId}|${x.date}`)) ? { class: 'row-added' } : {};
  }

  function table(key, columns, rows, edit = null) {
    const sorted = shown(rows).sort((a, b) => a.date.localeCompare(b.date) || name(a.personId).localeCompare(name(b.personId), 'de'));
    if (!sorted.length) return h('p.muted', {}, t('inputs.none'));
    return h('table.data', {},
      h('thead', {}, h('tr', {}, h('th', {}, t('inputs.date')), h('th', {}, t('inputs.person')), columns.map(([label]) => h('th', {}, label)), canEdit && h('th', {}, ''))),
      h('tbody', {}, sorted.map((r) => h('tr', markedRow(key, [r]), h('td', {}, h('a', { href: cellHref(r.personId, r.date), title: t('wishOverview.show') }, dayLabel(r.date))), h('td', {}, name(r.personId)),
        columns.map(([, get]) => h('td', {}, get(r))),
        canEdit && h('td.row-actions', {}, edit && r.kind !== 'NOT_SHIFT' && h('button.btn-link', { type: 'button', onclick: () => edit(r), 'aria-label': t('inputs.editLabel', { day: dayLabel(r.date), name: name(r.personId) }) }, t('inputs.edit')),
          h('button.btn-link', { type: 'button', onclick: () => remove(key, r.personId, [r.date]), 'aria-label': t('inputs.removeLabel', { day: dayLabel(r.date), name: name(r.personId) }) }, t('inputs.remove')))))));
  }

  const wishText = (r) => (r.kind === 'OFF' ? t('inputs.wish.off') : r.kind === 'DUTY' ? t('inputs.wish.duty')
    : r.kind === 'SHIFT' ? t('inputs.wishText.shift', { shift: shiftLabel(r.shiftId) })
      : r.kind === 'NOT_SHIFT' ? t('inputs.wishText.notShift', { shift: shiftLabel(r.shiftId) }) : r.kind);

  function draw() {
    const list = Object.keys(sections).find((key) => sections[key].contains(document.activeElement));
    const place = list && document.activeElement.closest('tbody tr')?.sectionRowIndex;
    sections.absences.replaceChildren(rangeTable());
    const counts = new Map();
    for (const w of period.wishes) counts.set(w.personId, (counts.get(w.personId) ?? 0) + 1);
    // what the plan did with each wish (only for planners, as the wishes themselves, and when there is a plan)
    const results = showWishes && state?.plan?.assignments?.length ? new Map(wishResults({ wishes: period.wishes, assignments: state.plan.assignments,
      absences: period.absences, fixed: period.fixed, limit, restricted: restrictionKindTest(dataset.restrictions, dataset.shifts, rules) })
      .map((r) => [`${r.wish.personId}|${r.wish.date}`, r])) : null;
    const resultCell = (w) => {
      const r = results.get(`${w.personId}|${w.date}`);
      if (!r) return '';
      if (r.status === 'met') return h('span.wish-met', {}, t('inputs.result.met'));
      const planned = r.planned ? shiftLabel(r.planned) : t('inputs.result.free');
      const reason = r.reason === 'limit' ? t('inputs.result.limit', { limit }) : r.reason === 'fixed' ? t('inputs.result.fixed')
        : r.reason === 'absent' ? t('inputs.result.absent') : r.reason === 'never' ? t('inputs.result.never')
      : r.reason === 'onRequest' ? t('inputs.result.onRequest') : t('inputs.result.other', { planned });
      return [h('strong.wish-unmet', {}, r.status === 'uncounted' ? t('inputs.result.uncounted') : t('inputs.result.unmet')), h('div.muted', {}, reason)];
    };
    const summary = () => {
      const counted = [...results.values()].filter((r) => r.status !== 'uncounted');
      const met = counted.filter((r) => r.status === 'met').length;
      return h('p', { 'data-wish-summary': '' }, t('inputs.result.summary', { met, total: counted.length }), ' ',
        state.stale ? h('span.muted', {}, t('inputs.result.stale')) : '');
    };
    sections.wishes.replaceChildren(results && period.wishes.length ? summary() : '', table('wishes', [
      [t('inputs.col.wish'), wishText],
      ...(results ? [[t('inputs.result.title'), resultCell]] : []),
      [t('inputs.col.wishCount', { limit }), (r) => {
        const n = counts.get(r.personId);
        return n > limit ? h('strong.text-danger', {}, t('inputs.tooMany', { value: n, total: limit })) : t('common.outOf', { value: n, total: limit });
      }],
    ], period.wishes, editWish));
    sections.fixed.replaceChildren(table('fixed', [[t('inputs.duty'), (r) => shiftLabel(r.shiftId)]], period.fixed));
    // the rows of the last change: into view once (they may be far down the list)
    if (scrollToMarked) root.querySelector('tr.row-added')?.scrollIntoView({ block: 'center' });
    scrollToMarked = false;
    // the button of a removed entry had the keyboard: it goes on at the row now in its place, else at the heading of
    // the list (not on a button: a key held down would remove the next entry too)
    if (list) {
      const rows = sections[list].querySelectorAll('tbody tr');
      const next = rows[Math.min(place ?? 0, rows.length - 1)] ?? root.querySelector(`#h-${list}`);
      next.tabIndex = -1;
      next.focus({ preventScroll: true });
    }
  }
  draw();

  /** The month as the server has it now, on its own: shown when someone else changed the inputs or the plan. */
  async function refresh() {
    const started = version;
    const [next, nextState] = await Promise.all([api.period(month).catch(() => null), api.planState(month).catch(() => null)]);
    // a change made here meanwhile is newer than this answer
    if (!next || left || version !== started || waits()) return;
    const changed = next.revision !== period.revision;
    const planChanged = nextState != null && nextState.plan?.updated !== state?.plan?.updated;
    if (!changed && !planChanged) return;
    if (changed) {
      period = { ...emptyPeriod(), ...next };
      version++;
      undo.clear(); // a newer version: the last change can no longer be undone
    }
    if (nextState) state = nextState;
    draw();
  }

  const waits = () => refreshWaits({ saving: busy, dialogOpen: document.querySelector('dialog[open]') != null,
    activeTag: document.activeElement?.tagName });
  let refreshTimer = null;
  let lastInput = Date.now();
  const onInput = () => { lastInput = Date.now(); };
  /** Every REFRESH_INTERVAL_MS while visible and used in the last REFRESH_IDLE_MS. */
  function scheduleRefresh() {
    clearTimeout(refreshTimer);
    refreshTimer = left || document.visibilityState !== 'visible' ? null : setTimeout(async () => {
      if (Date.now() - lastInput < REFRESH_IDLE_MS && !waits()) await refresh();
      scheduleRefresh();
    }, REFRESH_INTERVAL_MS);
  }
  // back in this tab after working elsewhere: someone else may have changed the inputs meanwhile; hidden: no refresh
  const onVisible = () => {
    if (document.visibilityState === 'visible' && !waits()) refresh();
    scheduleRefresh();
  };
  for (const type of ['keydown', 'pointerdown', 'wheel']) document.addEventListener(type, onInput, { capture: true, passive: true });
  document.addEventListener('visibilitychange', onVisible);
  scheduleRefresh();
  return () => {
    left = true;
    undo.clear();
    clearTimeout(refreshTimer);
    document.removeEventListener('visibilitychange', onVisible);
    for (const type of ['keydown', 'pointerdown', 'wheel']) document.removeEventListener(type, onInput, { capture: true });
  };
}
