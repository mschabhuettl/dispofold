// Prüfen: what is wrong with the plan of the month and with the master data, in the order to work on it. On top only
// what is to be done: a verdict, the rule violations (with their chips) and the open demand, each only when there is
// some. Then one collapsed fold for quality: the largest notes, the flat list, the figures of the plan
// (score, overstaffing, the quality rules as chips) and the hours accounts. The master data
// last. Groups are flat lists with small headings. Planners only.
import { demandFigures, scoreFigures } from '../lib/api.js';
import { wishResults } from '../lib/wish-result.js';
import { gapTime } from '../lib/candidates.js';
import { disclosure } from '../lib/disclosure.js';
import { constraintLabel, hitText, shiftCodes } from '../lib/codes.js';
import { dataChecks } from '../lib/data-checks.js';
import { plannedShifts } from '../lib/resting.js';
import { accountRestText } from '../lib/fairness.js';
import { dayLabel, monthLabel, parseLocalDateTime } from '../lib/dates.js';
import { append, fmt, h } from '../lib/dom.js';
import { windowOverlapsShift } from '../lib/functions-model.js';
import { cellHref, cellsEditable, personName } from '../lib/grid-model.js';
import { info } from '../lib/info.js';
import { chipCount, hours, openDuties, planHeadline, problemConstraints, qualityDeductions, qualityShares, scoreWords } from '../lib/plan-status.js';
import { filterProblems, groupKey, groupProblems, problemEntries } from '../lib/problems.js';
import { t } from '../lib/texts.js';
import { candidateButton } from './candidate-list.js';
import { createPopover } from './grid-shared.js';

const LEVEL = { HARD: t('person.level.hard'), MEDIUM: t('person.level.medium'), SOFT: t('person.level.soft') };
const BY = { rule: t('check.by.rule'), person: t('check.by.person'), day: t('check.by.day') };
/** Flat groups keep every entry visible. */
const group = (heading, list) => h('div.check-group', {}, h('h3.check-subheading', {}, heading), list);

export async function render(root, ctx) {
  const { api, month } = ctx;
  const [dataset, state, rules, period] = await Promise.all([ctx.dataset(), api.planState(month), api.rules(), api.period(month).catch(() => null)]);
  const planned = state.plan.assignments.length > 0;
  const [analysis, problems] = planned
    ? await Promise.all([api.analysis(month).catch(() => null), api.problems(month).catch(() => null)])
    : [null, null];
  // the gaps and the master data count the shifts the month can be planned with
  const plannable = { ...dataset, shifts: plannedShifts(dataset, state.plan.status === 'CLOSED') };
  const popover = createPopover('.chip, .candidate-button');
  root.append(h('h1', {}, t('check.title', { month: monthLabel(month) })));
  if (!planned) root.append(h('p.alert', { id: 'check-no-plan' }, t('common.noPlan'), ' ', h('a.btn.btn-primary', { href: '#/plan' }, t('check.toPlan'))));
  else {
    const entries = problems && analysis ? problemEntries(problems, analysis.constraints, dataset.people) : null;
    // a duty despite an absence that planning again does not take away: fixed in the plan or a Vorgabe
    const key = (x) => `${x.personId}|${x.date}`;
    const pinned = new Set(state.plan.assignments.filter((a) => a.pinned && a.shiftId).map(key));
    const fixed = new Set((period?.fixed ?? []).filter((f) => f.shiftId).map(key));
    for (const e of entries ?? []) {
      if (e.hit.constraintId === 'absence') e.kept = fixed.has(key(e.hit)) ? 'fixed' : pinned.has(key(e.hit)) ? 'pinned' : null;
    }
    // who could be asked: only where a duty can be set
    const ask = cellsEditable({ canEdit: ctx.canEdit, solving: state.solving, closed: state.plan.status === 'CLOSED' });
    // the chips of rule violations with the violations, those of quality rules among the notes
    const ruleChips = analysis ? problemConstraints(analysis.constraints) : [];
    const hardChips = chips(ctx, dataset, ruleChips.filter((c) => c.level === 'HARD'), popover);
    const notes = entries?.filter((e) => e.hit.level !== 'HARD');
    const [largest, list] = qualitySection(dataset, notes, ctx.month);
    append(root, [verdict(state, analysis, plannable.shifts), problemSection(dataset, entries, ctx.month, hardChips), gapSection(ctx, plannable, analysis, ask, popover),
      notesFold(notes, [largest, list, figuresSection(ctx, dataset, state, analysis, popover, wishFigure(ctx, state, period, rules), ruleChips.filter((c) => c.level !== 'HARD')),
        accountSection(dataset, analysis), freeDaysSection(dataset, analysis)])]);
  }
  root.append(dataSection(plannable, month, rules, period?.absences ?? []));
  return () => popover.close();
}

/** "Wünsche: x von y erfüllt" with the link to the list; planners only, and only with wishes in the month. */
function wishFigure(ctx, state, period, rules) {
  if (!ctx.canEdit || !period?.wishes?.length) return null;
  const counted = wishResults({ wishes: period.wishes, assignments: state.plan.assignments, absences: period.absences, fixed: period.fixed,
    limit: rules.maxWishesPerPerson }).filter((r) => r.status !== 'uncounted');
  return h('span', {}, t('check.wishes', { met: counted.filter((r) => r.status === 'met').length, total: counted.length }), ' ',
    h('a', { href: '#/eingaben' }, t('check.wishes.link')));
}

/**
 * What is no error, in one collapsed fold that says so once: its sections (the notes of the plan, the hours
 * accounts), with the count of notes on it. Nothing without a section.
 */
function notesFold(notes, sections) {
  const parts = sections.filter(Boolean);
  if (!parts.length) return null;
  const frequent = groupProblems(notes ?? [], 'rule').sort((a, b) => b.entries.length - a.entries.length).slice(0, 3)
    .map((g) => constraintLabel({ id: g.key })).join(', ');
  return disclosure({ id: 'check-notes', title: t('check.notes.title'), count: notes?.length,
    info: frequent ? t('check.notes.frequent', { rules: frequent }) : '' },
  h('p.muted', {}, t('check.notes.help')), parts);
}

/**
 * The figures of the plan (none of them an error): the score in words (the raw score as its tooltip), overstaffing,
 * single days off and days outside the block length, and the quality rules to look at as chips; a chip lists who
 * and when. "Einzelne freie Tage" and the block days once: their chips replace the figures. Nothing without an
 * analysis.
 */
function figuresSection(ctx, dataset, state, analysis, popover, wishes, list) {
  if (!analysis) return null;
  const figures = demandFigures(analysis) ?? scoreFigures(state.plan.score);
  const hard = analysis.hardViolations ?? 0;
  const chipFor = (id) => list.some((c) => c.id === id);
  const score = h('span', { title: state.plan.score ?? '' }, scoreWords({ score: state.plan.score, hard, uncovered: figures?.uncovered,
    overstaffed: figures?.overstaffed, shares: qualityShares(analysis.constraints), label: constraintLabel }));
  // the deductions as a number behind the "i": they only compare two plans of the same month
  const soft = qualityDeductions(state.plan.score);
  const scoreHelp = soft == null ? t('help.solve.score') : `${t('help.solve.score')} ${t('roster.scoreRaw', { soft: soft.toLocaleString('de-AT') })}`;
  return h('section.check-section', { id: 'check-figures' }, h('h3', {}, t('check.figures.title'), info(t('help.check.figures'), t('check.figures.title'))),
    h('div.check-figures', {},
      h('span.score', {}, t('roster.score'), ' ', score, info(scoreHelp, t('roster.score'))),
      wishes,
      figures?.overstaffed > 0 && h('span', {}, t('roster.overstaffed'), ' ', t('roster.personHours', { hours: fmt.num(figures.overstaffed, 1) }),
        info(t('help.plan.overstaffed'), t('roster.overstaffed'))),
      analysis.singleDaysOff != null && !chipFor('isolatedDayOff') && h('span', {}, t('roster.singleDaysOff', { count: analysis.singleDaysOff }),
        info(t('help.plan.singleDaysOff'), t('roster.singleDaysOff', { count: analysis.singleDaysOff }))),
      analysis.blockDays != null && !chipFor('blockLength') && h('span', {}, t('roster.blockDays', { count: analysis.blockDays }),
        info(t('help.plan.blockDays'), t('roster.blockDays', { count: analysis.blockDays })))),
    chips(ctx, dataset, list, popover));
}

/**
 * Chips of the rules to look at (hard rules with matches with the rule violations, soft rules with a high share
 * among the notes); a click lists who and when.
 */
function chips(ctx, dataset, list, popover) {
  if (!list.length) return null;
  const areaName = new Map(dataset.areas.map((a) => [a.id, a.name]));
  const lists = new Map(); // rule id -> promise of its list, loaded on the first click
  return h('div.chips', { role: 'group', 'aria-label': t('roster.problems') }, list.map((c) => {
    const label = constraintLabel(c);
    const count = chipCount(c);
    const name = count == null ? t('roster.chipCompare', { label, count }) : c.level === 'HARD' ? t('roster.chipHard', { label, count }) : t('roster.chipSoft', { label, count });
    return h('button.chip', { type: 'button', class: c.level === 'HARD' ? 'chip-hard' : null, 'aria-haspopup': 'dialog',
      'aria-label': name, onclick: (e) => openHits(e.currentTarget, c, label) },
    label, count != null && [' ', h('span.chip-count', {}, String(count))]);
  }), info(t('help.plan.chips'), t('roster.problems')));

  /**
   * Who and when for one rule: the penalties of that rule among the hits of the plan (the analysis has only totals
   * per rule). Loaded once per rule; a failed request is tried again at the next click.
   */
  function openHits(anchor, c, label) {
    const box = h('div.hit-list', {}, h('p.muted', {}, t('common.loading')));
    const el = popover.open(anchor, label, box);
    // the list loads later: focus the dialog so that Escape works meanwhile
    el.tabIndex = -1;
    el.focus();
    if (!lists.has(c.id)) lists.set(c.id, loadHits(c.id));
    const loading = lists.get(c.id);
    loading.then((rows) => {
      if (!rows && lists.get(c.id) === loading) lists.delete(c.id);
      if (!box.isConnected) return;
      box.replaceChildren();
      append(box, [
        !rows ? h('p.alert.alert-error', {}, t('roster.chipFailed'))
        : rows.length
          ? h('ul', {}, rows.map(({ person, hit }) => h('li', {},
            h('button', { type: 'button', onclick: () => ctx.navigate(`person/${encodeURIComponent(person.id)}`) },
              h('span.candidate-name', {}, personName(person)), ' ', h('span', {}, hit.date ? dayLabel(hit.date) : t('roster.chipMonth')), ' ',
              h('span.hit-text.muted', {}, hitText(hit, areaName, shiftCodes(dataset), ctx.month))),
            hit.date && h('a.cell-link', { href: cellHref(person.id, hit.date),
              'aria-label': t('wishOverview.showLabel', { name: personName(person), day: dayLabel(hit.date) }) }, t('wishOverview.show')))))
          : h('p.muted', {}, t('roster.chipNone'))]);
    });
  }

  /** The penalties of one rule with their person, sorted by name; null when the request failed. */
  async function loadHits(id) {
    const groups = await ctx.api.hits(ctx.month, id).catch(() => null);
    if (!groups) return null;
    const people = new Map(dataset.people.map((p) => [p.id, p]));
    return (groups[id] ?? []).filter((hit) => hit.score < 0 && people.has(hit.personId))
      .map((hit) => ({ person: people.get(hit.personId), hit }))
      .sort((a, b) => personName(a.person).localeCompare(personName(b.person), 'de'));
  }
}

/**
 * Hours accounts whose correction does not fit into this month (balancing by the end of the half-year): who, the
 * rest and the most the goal may be. A note, no rule violation; planners only (viewers get no rest).
 */
function accountSection(dataset, analysis) {
  const byId = new Map(dataset.people.map((p) => [p.id, p]));
  const rests = (analysis?.people ?? []).filter((s) => s.accountRest != null && byId.has(s.personId));
  if (!rests.length) return null;
  return h('section.check-section', { id: 'check-account' }, h('h3', {}, t('check.account.title'), info(t('help.check.account'), t('check.account.title'))),
    h('p.muted', {}, t('check.account.help')),
    h('ul.check-list', {}, rests.map((s) => h('li', {}, h('a', { href: `#/person/${encodeURIComponent(s.personId)}` }, personName(byId.get(s.personId))), ': ',
      accountRestText(s)))));
}

/**
 * Days of an absence that credits the oldest open day off for 24 or 31 December and credits 0 h, with the reason:
 * none was open, or the day off was earned in the same December and can be taken from the next month on. A note, no
 * rule violation; planners only (viewers get no count).
 */
function freeDaysSection(dataset, analysis) {
  const byId = new Map(dataset.people.map((p) => [p.id, p]));
  const people = (analysis?.people ?? []).filter((s) => (s.freeDaysWithoutHours > 0 || s.freeDaysEarnedInMonth > 0) && byId.has(s.personId));
  if (!people.length) return null;
  return h('section.check-section', { id: 'check-free-days' }, h('h3', {}, t('check.freeDays.title'), info(t('help.check.freeDays'), t('check.freeDays.title'))),
    h('p.muted', {}, t('check.freeDays.help')),
    h('ul.check-list', {}, people.map((s) => h('li', {}, h('a', { href: `#/person/${encodeURIComponent(s.personId)}` }, personName(byId.get(s.personId))), ': ',
      [s.freeDaysWithoutHours > 0 && t('check.freeDays.days', { count: s.freeDaysWithoutHours }),
        s.freeDaysEarnedInMonth > 0 && t('check.freeDays.sameMonth', { count: s.freeDaysEarnedInMonth })].filter(Boolean).join('; ')))));
}

/**
 * What to do first, from the same figures as the headline of the Dienstplan: plan again when the plan is out of date,
 * the rule violations, then the gaps; or nothing to do. Nothing without an analysis.
 */
function verdict(state, analysis, shifts) {
  if (!analysis) return null;
  const hard = analysis.hardViolations ?? 0;
  const gaps = openDuties(analysis.gaps ?? [], shifts);
  const stale = Boolean(state.stale || state.previousMonthChanged || analysis.previousMonthChanged);
  const todo = [stale && t('check.verdict.stale'), hard > 0 && t('check.verdict.hard', { count: hard }),
    gaps > 0 && t('check.verdict.gaps', { count: gaps })].filter(Boolean);
  const level = hard > 0 ? 'bad' : todo.length ? 'warn' : 'good';
  const target = hard > 0 ? '#check-problems' : gaps > 0 ? '#check-gaps' : null;
  return h('div.status-card.check-verdict', { id: 'check-verdict', class: `status-${level}` },
    h('span.status-icon', { 'aria-hidden': 'true' }, level === 'good' ? '✓' : '⚠'),
    h('p.plan-headline', {}, todo.length ? t('check.verdict.first', { todo: todo.join(t('check.verdict.then')) }) : t('check.verdict.none')),
    h('div.status-facts', {}, h('span', {}, t('check.verdict.hours', { hours: hours(analysis.uncoveredHours ?? 0) })),
      h('span', {}, t('check.verdict.status', { status: t(state.plan.status === 'CLOSED' ? 'print.status.closed' : 'print.status.draft') }))),
    target && h('button.btn.btn-primary.status-action', { type: 'button', onclick: () => {
      const first = document.querySelector(`${target} ${hard > 0 ? '.check-list > li' : 'tbody tr'}`) ?? document.querySelector(target);
      if (first) { first.tabIndex = -1; first.focus(); first.scrollIntoView({ block: 'center' }); }
    } }, hard > 0 ? t('check.verdict.toViolation') : t('check.verdict.toGap')));

}

/** The rule violations by rule, with the chips of their rules; nothing without any. */
function problemSection(dataset, entries, month, hardChips) {
  const areaName = new Map(dataset.areas.map((a) => [a.id, a.name]));
  const section = h('section.check-section', { id: 'check-problems' }, h('h2', {}, t('check.problems.title'), info(t('help.check.problems'), t('check.problems.title'))),
    h('p.muted', {}, t('check.problems.help')), hardChips);
  if (!entries) return append(section, [h('p.alert.alert-error', {}, t('check.problems.failed'))]);
  const hard = entries.filter((e) => e.hit.level === 'HARD');
  if (!hard.length) return hardChips ? section : null;
  return append(section, [h('p.muted', {}, t('check.problems.count', { count: hard.length })), groupProblems(hard, 'rule').map((g) => group(
    [groupLabel('rule', g), ' · ', h('span.muted', {}, String(g.entries.length))], h('ul.check-list', {}, g.entries.map((e) => entryItem(e, 'rule', areaName, shiftCodes(dataset), month)))))]);
}

/**
 * Overstaffing and the quality rules the Dienstplan points at (no errors), as [the three with the most entries, each
 * filtering the list (first in the fold); the list with a grouping and three filters]; [] when the list failed.
 */
function qualitySection(dataset, entries, month) {
  const areaName = new Map(dataset.areas.map((a) => [a.id, a.name]));
  if (!entries) return []; // the rule violations say that the list failed
  const section = h('section.check-section', { id: 'check-quality' }, h('h3', {}, t('check.quality.title'), info(t('help.check.quality'), t('check.quality.title'))),
    h('p.muted', {}, t('check.quality.help')));
  if (!entries.length) return [null, append(section, [h('p', {}, t('check.quality.none'))])];
  const body = h('div', {});
  const largest = groupProblems(entries, 'rule').sort((a, b) => b.entries.length - a.entries.length).slice(0, 3);
  const top = h('div', {}, h('p', {}, t('check.quality.largest')), h('ol', { id: 'check-top' }, largest.map((g) => h('li', { 'data-rule': g.key, 'data-count': g.entries.length },
    h('button.btn-link', { type: 'button', onclick: () => { filter.rule = g.key; body.querySelector('#check-filter-rule').value = g.key; draw(); section.scrollIntoView(); } },
      constraintLabel({ id: g.key })), ' ', h('span.muted', {}, `(${g.entries.length})`)))));
  section.append(body);

  let by = 'rule';
  const filter = { rule: null, person: null, day: null };
  const list = h('div', {});
  const select = (id, label, options, onchange) => h('div.field', {}, h('label', { for: id }, label),
    h('select', { id, onchange: (e) => onchange(e.target.value) }, options.map(([value, text]) => h('option', { value }, text))));
  const keys = (kind) => groupProblems(entries, kind).map((g) => [g.key, groupLabel(kind, g)]);
  const any = ['*', t('check.all')];
  body.append(h('div.toolbar', {},
    select('check-group', t('check.groupBy'), Object.entries(BY), (v) => { by = v; draw(); }),
    ['rule', 'person', 'day'].map((kind) => select(`check-filter-${kind}`, BY[kind], [any, ...keys(kind)],
      (v) => { filter[kind] = v === '*' ? null : v; draw(); }))), list);

  function draw() {
    const shown = filterProblems(entries, filter);
    list.replaceChildren(h('p.muted', {}, t('check.problems.count', { count: shown.length })),
      ...groupProblems(shown, by).map((g) => group([groupLabel(by, g), ' · ', h('span.muted', {}, String(g.entries.length))],
        h('ul.check-list', {}, g.entries.map((e) => entryItem(e, by, areaName, shiftCodes(dataset), month))))));
  }
  draw();
  return [top, section];
}

/** Heading of a group: the rule, the person or "ohne Person", the day or "ganzer Monat". */
function groupLabel(by, g) {
  if (by === 'rule') return constraintLabel({ id: g.key });
  if (by === 'person') return g.person ? personName(g.person) : t('check.noPerson');
  return g.key ? dayLabel(g.key) : t('roster.chipMonth');
}

/** One entry: level, what the group heading does not say (rule, day), the person (link), the text. */
function entryItem(e, by, areaName, shiftCode, month) {
  const { hit, person } = e;
  const level = hit.level === 'HARD' ? 'badge-hard' : hit.level === 'MEDIUM' ? 'badge-warn' : null;
  return h('li', { 'data-rule': hit.constraintId, 'data-level': hit.level },
    h('span.badge', { class: level }, LEVEL[hit.level] ?? hit.level),
    by !== 'rule' && h('strong', {}, constraintLabel({ id: hit.constraintId })),
    // the link stays when grouped by person: the heading is no link
    person ? h('a', { href: `#/person/${encodeURIComponent(person.id)}` }, personName(person))
      : h('a', { href: timelineLink(hit.params?.areaId, hit.date) }, t('check.toTimeline')),
    // the day as a link to the person's cell in the plan; grouped by day "Im Plan zeigen"
    person && groupKey(e, 'day') ? h('a', { href: cellHref(person.id, hit.date) }, by === 'day' ? t('wishOverview.show') : dayLabel(hit.date))
      : by !== 'day' && h('span', {}, groupKey(e, 'day') ? dayLabel(hit.date) : t('roster.chipMonth')),
    h('span.hit-text', {}, hitText(hit, areaName, shiftCode, month)),
    e.kept && h('span.hit-text.muted', {}, e.kept === 'fixed' ? t('roster.conflictFixed') : t('roster.conflictPinned')));
}

/** The Zeitachse on the area and day of an entry, where it names them. */
const timelineLink = (areaId, date) => (areaId && date ? `#/zeitachse/${encodeURIComponent(areaId)}/${date}` : '#/zeitachse');

/** Open demand of the month by day: area, time, missing count, the functions of the area and who could be asked; nothing without any. */
function gapSection(ctx, dataset, analysis, ask, popover) {
  const section = h('section.check-section', { id: 'check-gaps' }, h('h2', {}, t('check.gaps.title'), info(t('help.check.gaps'), t('check.gaps.title'))));
  if (!analysis) return append(section, [h('p.alert.alert-error', {}, t('check.problems.failed'))]);
  const gaps = analysis.gaps ?? [];
  if (!gaps.length) return null;
  // the same words as the headline of the Dienstplan
  section.append(h('p.check-headline', {}, planHeadline({ open: openDuties(gaps, dataset.shifts), uncoveredHours: analysis.uncoveredHours }).text));
  const areaName = new Map(dataset.areas.map((a) => [a.id, a.name]));
  const rows = [...gaps].sort((a, b) => a.from.localeCompare(b.from) || a.areaId.localeCompare(b.areaId))
    .map((g, index) => {
      const row = gapItem(ctx, dataset, areaName, g, ask, popover);
      row.hidden = index >= 20;
      return row;
    });
  section.append(h('div.check-gap-wrap', {}, h('table.data.check-gap-table', {},
    h('thead', {}, h('tr', {}, [t('check.by.day'), t('timeline.area'), t('check.gaps.time'), t('check.gaps.missing'), ask && t('timeline.gaps.ask')].filter(Boolean)
      .map((label) => h('th', { scope: 'col' }, label)))),
    h('tbody', {}, rows))));
  if (rows.length > 20) section.append(h('button.btn.btn-secondary', { id: 'check-gaps-all', type: 'button', onclick: (event) => {
    rows.slice(20).forEach((row) => { row.hidden = false; });
    event.currentTarget.remove();
    rows[20].tabIndex = -1;
    rows[20].focus();
  } }, t('check.gaps.showAll', { count: rows.length })));
  return section;
}

/** One row per gap, including the shifts of its area and a candidate popover on demand. */
function gapItem(ctx, dataset, areaName, g, ask, popover) {
  const window = { from: g.from.slice(11, 16), to: g.to.slice(11, 16) };
  const whole = parseLocalDateTime(g.to) - parseLocalDateTime(g.from) >= 1440;
  const codes = dataset.shifts.filter((s) => s.areaId === g.areaId && (whole || windowOverlapsShift(window, s))).map((s) => s.code);
  return h('tr.gap-item', {},
    h('td', {}, dayLabel(g.from.slice(0, 10))),
    h('td', {},
      h('a', { href: timelineLink(g.areaId, g.from.slice(0, 10)), 'aria-label': `${areaName.get(g.areaId) ?? g.areaId}: ${t('check.toTimeline')}` }, areaName.get(g.areaId) ?? g.areaId),
      codes.length > 0 && info(t('check.gaps.functions', { codes: codes.join(', ') }), areaName.get(g.areaId) ?? g.areaId)),
    h('td', {}, gapTime(g)), h('td', {}, String(g.required - g.planned)),
    ask && h('td', {}, candidateButton(popover, { api: ctx.api, month: ctx.month, gap: g, dataset,
      onSet: () => { popover.close(); ctx.setMonth(ctx.month); } })));
}

/** Findings on the master data with what to do and where. */
function dataSection(dataset, month, rules, absences) {
  const section = h('section.check-section', { id: 'check-data' }, h('h2', {}, t('check.data.title'), info(t('help.check.data'), t('check.data.title'))), h('p.muted', {}, t('check.data.help')));
  const findings = dataChecks(dataset, { month, rules, absences });
  if (!findings.length) return append(section, [h('p', {}, t('check.data.none'))]);
  const people = new Map(dataset.people.map((p) => [p.id, p]));
  return append(section, [h('ul.check-list', {}, findings.map((f) => h('li', { 'data-kind': f.kind, 'data-severity': f.severity },
    f.severity === 'info' && h('span.badge', {}, t('check.data.info')),
    h('span', {}, f.text),
    h('span.muted', {}, f.todo),
    f.personId && people.has(f.personId) && h('a', { href: `#/person/${encodeURIComponent(f.personId)}` }, personName(people.get(f.personId))),
    f.link === 'rules' ? h('a', { href: '#/regeln' }, t('check.data.toRules'))
      : f.demandIndex != null ? h('a', { href: `#/stammdaten/bedarf/${f.demandIndex}` }, t('check.data.toDemand'))
        : h('a', { href: '#/stammdaten' }, t('check.data.toMasterdata')))))]);
}

