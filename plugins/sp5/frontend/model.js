// The logic of the plugin's pages without DOM: the report's row types and columns, its filters, the texts of the
// comparison (fields, restrictions, demand, differences) and the editing of the mapping. Tested in
// frontend/test/import-plugin-pages.test.js.
import { WEEKDAY_SHORT, addMonths, compareValues, familyText, fieldLabel, matchesTerms, mixText, monthLabel, restrictionText, searchTerms, t } from '../../../frontend/src/lib/plugin-api.js';
import { TEXTS } from './texts.js';

// ---- report ----

/** From how many messages in Zu prüfen on a search shows (a handful of lines needs none). */
export const SEARCH_FROM = 20;

/** The messages that match every word of the search (all of them for an empty one). */
export const searchLines = (lines, query) => {
  const terms = searchTerms(query);
  return lines.filter((w) => matchesTerms(w, terms));
};

/** The label of an area in the counts: its name and its id where the run knows the name, else the id. */
export const areaLabel = (areas, id) => {
  const name = (areas ?? []).find((a) => a.id === id)?.name;
  return name && name !== id ? `${name} (${id})` : id;
};

/** The row types of the report in the order of the page, each with the columns it fills. */
export const ROW_TYPES = {
  bedarf: ['bereich', 'tagestyp', 'dienste_historie', 'spitze_historie', 'spitze_historie_max', 'spitze_sp5', 'dienste_nicht_uebernommen',
    'dienste_nicht_uebernommen_gezaehlt'],
  bereich: ['person', 'bereich', 'dienste_historie', 'bereich_aus_gruppen'],
  schicht: ['person', 'bereich', 'schicht', 'dienste_historie', 'einschraenkung'],
  person: ['person', 'dienste_historie', 'wochenstunden', 'bereiche', 'mix_kategorien', 'mix_bereiche', 'auf_anfrage'],
  nicht_zugeordnet: ['schicht', 'dienste_historie', 'stunden_historie'],
  ignoriert: ['schicht', 'dienste_historie', 'stunden_historie'],
  verworfen: ['schicht', 'dienste_historie', 'stunden_historie', 'grund', 'sp5_schicht'],
  wochenstunden: ['person', 'calcbase', 'hrsweek', 'wochenstunden_calcbase', 'wochenstunden'],
  korrektur: ['person', 'feld', 'status', 'grund', 'wert_export', 'wert_korrektur'],
  ausgeblendet: ['schicht', 'dienste_historie', 'stunden_historie', 'sp5_schicht', 'status', 'grund', 'letzter_dienst'],
  nicht_mehr: ['person', 'bereich', 'dienste_historie', 'einschraenkung', 'letzter_dienst'],
};
const TYPE_COLUMN = 'pruefung';
const NUMBER_COLUMNS = new Set(['dienste_historie', 'spitze_historie', 'spitze_historie_max', 'spitze_sp5', 'dienste_nicht_uebernommen',
  'dienste_nicht_uebernommen_gezaehlt', 'stunden_historie', 'wochenstunden', 'auf_anfrage', 'calcbase', 'hrsweek', 'wochenstunden_calcbase']);
/** Statuses of a correction that need a look. */
export const NOTICE_STATUSES = new Set(['ungueltig', 'person_fehlt']);

/** The plugin's text of a key made from a value, or null when it has none. */
const known = (prefix, key) => (Object.hasOwn(TEXTS, `${prefix}.${key}`) ? t(`${prefix}.${key}`) : null);

/** The German header of a report column (the raw name for an unknown one). */
export const columnLabel = (column) => known('plugin.sp5.col', column) ?? column;
export const isNumberColumn = (column) => NUMBER_COLUMNS.has(column);
/** The name and the explanation of a row type; an unknown one under its raw name. */
export const typeLabel = (type) => known('plugin.sp5.type', type) ?? type;
export const typeHelp = (type) => known('plugin.sp5.type', `${type}.help`) ?? t('plugin.sp5.type.unknown.help');

/** Codes of the folder without a rule ({ shifts, groups } as unmatched gives them) in words: "1 Schicht, 1 Gruppe". */
export const unmatchedText = (u) => [u.shifts.length && t('plugin.sp5.unmatched.shifts', { count: u.shifts.length }),
  u.groups.length && t('plugin.sp5.unmatched.groups', { count: u.groups.length })].filter(Boolean).join(', ');

/** The new areas of a run in words: "Disposition (Mo, Di, Mi, Do, Fr)". */
export const newAreasText = (areas) => areas.map((a) => `${a.name} (${a.days.map((d) => cellText('tagestyp', d)).join(', ')})`).join('; ');

/**
 * Why an area has no minimum demand, by the options of the run: the demand of the history is the median of the counted
 * duties over the same days (each time of the day on its own), so nobody counted there on more than half of them gives
 * none; the folder's own demand names none. (A demand from the history needs a history: a run without one is refused.)
 */
export function noDemandWhy(options) {
  return options.demand === 'sp5' ? t('plugin.sp5.noDemand.why.sp5') : t('plugin.sp5.noDemand.why.history', { months: options.historyMonths });
}

/** The previousMonth of a run unless that month is planned or closed in Dispofold itself: there it is not missing. */
const previousMonthOpen = (run, known) => {
  const p = run?.previousMonth;
  return p && !dispofoldPlanned(known).includes(p.month) ? p : null;
};

/**
 * The month before the first planning month when the folder has (almost) no duties in it (previousMonth of the run):
 * not planned there yet, with the month to choose where it can be chosen (choosable); null otherwise.
 */
export function previousMonthText(run, known = [], today = null) {
  const p = previousMonthOpen(run, known);
  if (!p) return null;
  const text = t('plugin.sp5.previousMonth', { month: monthLabel(p.month), duties: p.duties, median: p.median });
  return choosable(p.suggested, today, known) ? `${text} ${t('plugin.sp5.previousMonth.suggested', { suggested: monthLabel(p.suggested) })}` : text;
}

/**
 * Whether a month lies from the month before today's to 12 months after it: a folder not planned for long, a site once
 * larger or a stray date would else name or propose a month out of the list.
 */
export const nearToday = (month, today) => Boolean(month && today) && month >= addMonths(today, -1) && month <= addMonths(today, 12);

/** Whether the folder's month after its last planned one is one to name: near today, not planned or closed in Dispofold. */
const choosable = (month, today, known) => nearToday(month, today) && !dispofoldPlanned(known).includes(month);

/**
 * The months with a finished plan in Dispofold, from GET /api/months: a solve that ended (SOLVED) or a closed month.
 * A stopped plan counts unless it is only a few cells set by hand (BY_HAND) or a run cut off by a restart (RESTART);
 * an empty, still solving or failed month is no month the history can end with.
 */
const PLANNED = new Set(['SOLVED', 'CLOSED']);
const NOT_PLANNED_STOPS = new Set(['BY_HAND', 'RESTART']);
export const dispofoldPlanned = (known) => (known ?? []).filter((m) => PLANNED.has(m.status)
  || (m.status === 'STOPPED' && !NOT_PLANNED_STOPS.has(m.stopReason))).map((m) => m.month);

/** The months of the history without duties in the folder (emptyHistory of the run) for the note, or null without any. */
export const emptyHistoryOf = (run) => (run?.emptyHistory?.length
  ? { count: run.emptyHistory.length, months: run.emptyHistory.map(monthLabel).join(', ') } : null);

/**
 * The folder's duties per month (GET monate) for Monat einlesen: { title, items }, the title with the threshold of a
 * planned month (said when the median comes from later months only), an item for each of the 6 months up to today,
 * each later month up to the last with duties (12 months on at most) and any later month with duties: planned,
 * without duties, or the count against the median (never called partly planned). Without a median (fewer than 3
 * months with duties) only the counts; null without duties in the folder.
 */
export function folderList(folder, today) {
  const months = folder?.months ?? {};
  const withDuties = Object.keys(months).filter((m) => months[m] > 0).sort();
  if (!withDuties.length) return null;
  const median = folder.median ?? 0;
  const shown = new Set(Array.from({ length: 6 }, (_, i) => addMonths(today, i - 5)));
  const lastNear = withDuties.filter((m) => m <= addMonths(today, 12)).at(-1);
  for (let m = addMonths(today, 1); lastNear && m <= lastNear; m = addMonths(m, 1)) shown.add(m);
  withDuties.filter((m) => m > today).forEach((m) => shown.add(m));
  const planned = folder.planned ?? [];
  const items = [...shown].sort().map((m) => {
    const duties = months[m] ?? 0;
    const key = !duties ? 'listEmpty' : !median ? 'listOnly' : planned.includes(m) ? 'listPlanned' : 'listCount';
    return t(`plugin.sp5.month.${key}`, { month: monthLabel(m), duties, median });
  });
  const title = !median ? 'listFew' : folder.ahead ? 'listAhead' : 'list';
  return { title: t(`plugin.sp5.month.${title}`, { half: Math.ceil(median / 2), median }), items };
}

/**
 * What reading a month means (folder: GET monate, its planned months counted by the server): past (before today's
 * month) or planned in the folder, so planned again; or its month before not planned while an earlier one is, so the
 * history ends with a month that is not planned yet; planned or closed in Dispofold (known: GET /api/months), what a
 * second import does. With the month after the last planned one; null for any other month. Not forbidden: an old
 * month may be planned again on purpose.
 */
export function monthNote(month, folder, today, known = []) {
  const months = folder?.months ?? {};
  const planned = folder?.planned ?? [];
  const duties = months[month] ?? 0;
  // without a median (too few months with duties) a month with duties is said with its count all the same
  const isPlanned = planned.includes(month) || (!folder?.median && duties > 0);
  const past = month < today;
  const before = addMonths(month, -1);
  const label = monthLabel(month);
  const parts = [];
  if (isPlanned || past) {
    parts.push(past && isPlanned ? t('plugin.sp5.month.pastPlanned', { month: label, duties })
      : past ? t('plugin.sp5.month.past', { month: label }) : t('plugin.sp5.month.planned', { month: label, duties }),
    t(past ? 'plugin.sp5.month.again' : 'plugin.sp5.month.againPlanned'));
  } else if (!planned.includes(before) && planned.some((m) => m < before)) {
    parts.push(t('plugin.sp5.month.beforeOpen', { month: monthLabel(before), duties: months[before] ?? 0 }));
  }
  // planned or taken over in Dispofold already: what a second import does to it
  const inDispofold = (known ?? []).find((m) => m.month === month);
  const status = inDispofold?.status;
  if (status === 'CLOSED') parts.push(t('plugin.sp5.month.closed', { month: label }));
  else if (status && status !== 'EMPTY') parts.push(t('plugin.sp5.month.inDispofold', { month: label }));
  else if (inDispofold?.hasPeriod) parts.push(t('plugin.sp5.month.taken', { month: label }));
  if (!parts.length) return null;
  if (folder?.nextOpen && folder.nextOpen !== month && choosable(folder.nextOpen, today, known)) {
    parts.push(t('plugin.sp5.month.next', { month: monthLabel(folder.nextOpen) }));
  }
  return parts.join(' ');
}

/** The name of an area without minimum demand; with the dates of its minimum when it has one on single dates only. */
const noDemandLabel = (a) => {
  if (!a.onlyOn?.length) return a.name;
  const day = (iso) => iso.split('-').reverse().map(Number).join('.');
  const shown = a.onlyOn.slice(0, 3).map(day).join(', ');
  return t('plugin.sp5.noDemand.onlyOn', { area: a.name, dates: a.onlyOn.length > 3 ? `${shown} …` : shown });
};

/** The report's list of the areas without minimum demand (new ones too) as [name, duties in the history, – without one]. */
export const noDemandRows = (report) => (report.areasWithoutDemand ?? []).map((a) => [noDemandLabel(a), a.duties ?? '–']);

/**
 * The report's minimum of the demand from the history per area over its day types (one day each) as [name, person hours
 * per segment, per post, where a minimum of the segments falls to 0 per post]; hours rounded as the import's line.
 */
export const demandMinimumRows = (report) => (report.demandMinimum ?? []).map((a) => [a.name, Math.floor((a.minutesSegment + 30) / 60),
  Math.floor((a.minutesPost + 30) / 60), a.fellToZero.map((f) => `${cellText('tagestyp', f.dayType)} ${f.from}–${f.to}`).join(', ')]);

/** From which share of the history's duties an ignored shift is named (as a fraction). */
export const IGNORED_SHARE = 0.05;

/**
 * The shifts the mapping ignores although many duties of the history lie on them: [{ shift, duties, percent }] by
 * duties, from the rows of the report. The share is of all duties of the history: those of the people taken over
 * (rows person) and those on ignored shifts and shifts without a rule.
 */
export function ignoredShifts(report) {
  const rows = report.rows ?? [];
  const sum = (type) => rows.filter((r) => r.pruefung === type).reduce((n, r) => n + (Number(r.dienste_historie) || 0), 0);
  const total = sum('person') + sum('ignoriert') + sum('nicht_zugeordnet');
  if (!total) return [];
  return rows.filter((r) => r.pruefung === 'ignoriert')
    .map((r) => ({ shift: r.schicht, duties: Number(r.dienste_historie) || 0 }))
    .filter((s) => s.duties / total >= IGNORED_SHARE)
    .map((s) => ({ ...s, percent: Math.round((s.duties / total) * 100) }))
    .sort((a, b) => b.duties - a.duties || compareValues(a.shift, b.shift));
}

/**
 * What to look at first after a run, from its own rows and warnings, as { kind, text, option }: the blockers first
 * (areas without minimum demand, where nobody would be planned, named with their option as the last way; new areas, a
 * minimum only in the last months of the history, that keep the demand of the whole history, with the option that
 * changes it), then shifts without an area, rows with a red note and new areas whose recent demand was taken.
 */
export function firstItems(report, run) {
  const unmapped = reportGroups(report.columns ?? [], report.rows ?? []).find((g) => g.type === 'nicht_zugeordnet')?.rows.length ?? 0;
  const notices = (report.rows ?? []).filter((r) => NOTICE_STATUSES.has(r.status)).length;
  const ignored = ignoredShifts(report);
  const newAreas = report.newAreas ?? [];
  const open = newAreas.filter((a) => !a.taken);
  const taken = newAreas.filter((a) => a.taken);
  // a new area without any minimum is named as new, not twice
  const without = (report.areasWithoutDemand ?? []).filter((a) => !open.some((n) => n.areaId === a.areaId));
  const noDemand = without.map((a) => a.name);
  // an area whose demand Dispofold's corrections replaced: its missing minimum is the corrections' own
  const corrected = without.filter((a) => (report.rows ?? []).some((r) => r.pruefung === 'korrektur' && r.feld === `demand:${a.areaId}` && r.status !== 'ungueltig')).map((a) => a.name);
  return [
    noDemand.length > 0 && { kind: 'noDemand', option: 'demand', areas: noDemand, corrected, all: noDemand.length >= (run?.counts?.areas ?? 0),
      text: noDemand.length >= (run?.counts?.areas ?? 0)
        ? (without.some((a) => a.onlyOn?.length) ? t('plugin.sp5.report.first.noDemandAllDated', { areas: without.map(noDemandLabel).join('; ') }) : t('plugin.sp5.report.first.noDemandAll'))
        : t('plugin.sp5.report.first.noDemand', { count: noDemand.length, areas: without.map(noDemandLabel).join('; ') }) },
    open.length && { kind: 'newAreas', option: 'newAreaDemand',
      text: t('plugin.sp5.report.first.newAreas', { count: open.length, areas: newAreasText(open), months: open[0].months }) },
    unmapped && { kind: 'unmapped', text: t('plugin.sp5.report.first.unmapped', { count: unmapped }) },
    ignored.length && { kind: 'ignored', text: t('plugin.sp5.report.first.ignored', { count: ignored.length, percent: Math.round(IGNORED_SHARE * 100),
      shifts: ignored.map((s) => t('plugin.sp5.report.first.ignoredShift', s)).join('; ') }) },
    notices && { kind: 'notices', text: t('plugin.sp5.report.first.notices', { count: notices }) },
    taken.length && { kind: 'newAreasTaken',
      text: t('plugin.sp5.report.first.newAreasTaken', { count: taken.length, areas: newAreasText(taken), months: taken[0].months }) },
  ].filter(Boolean);
}

/** What blocks the planning, of what to look at first: an option to change, or shifts with duties without a rule. */
export const isBlocker = (item) => Boolean(item.option) || item.kind === 'unmapped';

/** The blockers of a run (firstItems): for the tick "Trotzdem weiter" of the guided flow. */
export const blockerItems = (report, run) => firstItems(report, run).filter(isBlocker);

/**
 * The verdict at the top of a run's result: fine (nothing to look at, the month before the first planning month
 * planned in the folder or in Dispofold) or the first things to look at without the blockers (those the guided flow lists at its tick
 * "Trotzdem weiter"), each with the count of warnings to check; null when it says nothing.
 */
export function verdictOf(report, run, known = []) {
  const all = firstItems(report, run);
  const items = all.filter((i) => !isBlocker(i));
  // only what is to check counts: the information about the run asks nothing
  const warned = splitWarnings(report.warnings).check.length;
  if (!all.length && !previousMonthOpen(run, known)) return { kind: 'fine', items: [], warned };
  return items.length ? { kind: 'first', items, warned } : null;
}

/**
 * The rows grouped by row type, in the order of ROW_TYPES, then unknown types in the order they come: [{ type, columns,
 * rows }]. columns: the type's columns that one of its rows fills, then any other filled column (in the order of the
 * report's columns), so that nothing is dropped.
 */
export function reportGroups(columns, rows) {
  const byType = new Map();
  for (const row of rows) {
    const type = row[TYPE_COLUMN] ?? '';
    if (!byType.has(type)) byType.set(type, []);
    byType.get(type).push(row);
  }
  const order = [...Object.keys(ROW_TYPES).filter((x) => byType.has(x)), ...[...byType.keys()].filter((x) => !Object.hasOwn(ROW_TYPES, x))];
  return order.map((type) => {
    const list = byType.get(type);
    const filled = new Set(list.flatMap((r) => Object.keys(r).filter((k) => k !== TYPE_COLUMN && r[k] !== '' && r[k] != null)));
    const listed = (ROW_TYPES[type] ?? []).filter((c) => filled.has(c));
    const rest = [...columns, ...filled].filter((c, i, all) => filled.has(c) && !listed.includes(c) && all.indexOf(c) === i);
    return { type, columns: [...listed, ...rest], rows: list };
  });
}

const DAY_TYPES = { MON: 0, TUE: 1, WED: 2, THU: 3, FRI: 4, SAT: 5, SUN: 6 };
const dayLabel = (code) => (code === 'HOL' ? t('plugin.sp5.day.HOL') : WEEKDAY_SHORT[DAY_TYPES[code]] ?? code);

/** How a report value shows: day types, restrictions, statuses and fields in German, else as the report has it. */
export function cellText(column, value) {
  if (value == null || value === '') return '';
  if (column === 'tagestyp') return dayLabel(value);
  if (column === 'einschraenkung' || column === 'status') return known('plugin.sp5.value', value) ?? value;
  if (column === 'feld') return value.startsWith('demand:') ? t('plugin.sp5.value.demandOf', { area: value.slice(7) }) : fieldLabel(value);
  return String(value);
}

/** What a report value sorts by: day types in week order (the holiday last), German values by their text, else as it is. */
export function sortValue(column, value) {
  if (value == null || value === '') return '';
  if (column === 'tagestyp') return value === 'HOL' ? 7 : DAY_TYPES[value] ?? value;
  return column === 'einschraenkung' || column === 'status' || column === 'feld' ? cellText(column, value) : value;
}

/** The people and areas a row is about (for the filters). */
export const rowPeople = (row) => (row.person ? [row.person] : []);
export function rowAreas(row) {
  const areas = new Set([row.bereich, ...String(row.bereiche ?? '').split(/[\s,]+/)].filter(Boolean));
  if (String(row.feld ?? '').startsWith('demand:')) areas.add(row.feld.slice(7));
  return [...areas];
}

/** True when the row passes the filters { terms, type, person, area } (empty: any); the search sees raw and German values. */
export function rowMatches(row, { terms = [], type = '', person = '', area = '' } = {}) {
  if (type && row[TYPE_COLUMN] !== type) return false;
  if (person && !rowPeople(row).includes(person)) return false;
  if (area && !rowAreas(row).includes(area)) return false;
  const text = Object.entries(row).map(([k, v]) => `${v} ${cellText(k, v)}`).join(' ');
  return matchesTerms(`${text} ${typeLabel(row[TYPE_COLUMN] ?? '')}`, terms);
}

/** A warning names the id or code as a whole word (or nothing is asked for): the person and area filters. */
export function names(warning, value) {
  if (!value) return true;
  return new RegExp(`(^|[^\\p{L}\\p{N}_])${value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}($|[^\\p{L}\\p{N}_])`, 'u').test(warning);
}

/** The kind of a warning for its filter: its first word ("Schicht", "Bedarf", ...). */
export const warningKind = (warning) => String(warning).trim().split(/[\s:,]+/, 1)[0] ?? '';

// The warnings that are information about the run (counts and notes, nothing to do), by their text as the import
// writes it (port/Sp5Import.java and others, its line there); any other warning is to check, a new kind as well.
const D = String.raw`\d+`;
const H = String.raw`\d+\.\d Stunden`;
const whole = (source) => new RegExp(`^${source}$`);
// each anchored to its full form with its numbers, so that a later wording of the same start stays to check
const INFO_WARNINGS = [
  whole(String.raw`Schicht ohne Bereich ignoriert: SP5-Id \S+, Kürzel (['"]).*\1`), // 529: with duties also "Schicht '…' nicht zugeordnet: …" (to check)
  whole(String.raw`Ausgeblendete Schichten: ${D} übernommen, weil in Gebrauch \(Dienste in den Planungsmonaten oder den ${D} Monaten davor\), ${D} nicht übernommen`), // 592
  whole(`${D} Mitarbeiter nur teilweise im Monat beschäftigt; Ein- und Austritt sind übernommen`), // 784
  whole(String.raw`${D} Mitarbeiter nicht übernommen \((ausgeschlossene Gruppe|nicht beschäftigt im Monat|ausgeblendet)\)`), // 789
  whole(String.raw`Wochenstunden nach CALCBASE: 0 \(Tag\) ${D}, 1 \(Woche\) ${D}, 2 \(Monat\) ${D}, 3 \(gesamt\) ${D}; HRSWEEK weicht bei ${D} davon ab`), // 795
  whole(String.raw`Stundenkonto und offene Ersatzruhetage werden aus SP5 nicht übernommen \(0\)`), // 797
  whole(`${D} weitere Abwesenheiten am selben Tag ignoriert`), // 971
  whole(`Dienste auf ignorierten Schichten im \\d{4}-\\d{2}: ${D} Tage, ${H} als Abwesenheit 'EXT' übernommen`), // 1035
  whole(String.raw`Bedarf im Bereich .+, Spitze je Tagestyp aus der Historie/aus SP5: .*; ${D} Dienste in den ${D} Monaten (?:davor|bis \d{4}-\d{2}) gezählt, davon ${D} von Mitarbeitern, die nicht übernommen werden; ${D} nicht gezählt \(ausgeschlossene Gruppe\)`), // 1526
  whole(`Bedarf aus der Historie: Median je Bereich und Tagestyp über die ${D} Monate davor`), // 1535
  whole(String.raw`Bedarf aus SP5 \(5SHDEM, 5SPDEM\); die Historie nur zum Vergleich`), // 1538
  whole(String.raw`Schicht (['"]).*\1 ignoriert: ${D} Dienste, ${H} in den ${D} Monaten davor`), // 1585, ignoreShifts
  whole(`Schichten ohne Bereich: ${D} Schichten, ${D} Dienste, ${H} in den ${D} Monaten davor`), // 1596
  // 1651 to 1672
  whole(String.raw`Verworfene Dienste \S+, Schicht (nicht zugeordnet|ignoriert \(ignoreShifts\)|ausgeblendet \(HIDE\)|länger als 12 Stunden oder ohne Dienstzeit): ${D} Dienste, ${H}`),
  whole(String.raw`Verworfene Dienste \S+, sonstige: ${D} Dienste, ${H} \(${D} ohne Schicht in 5SHIFT, ${D} an Tagen mit ganztägiger Abwesenheit, ${D} neben einem anderen Eintrag desselben Tags\)`),
  whole(String.raw`Verworfene Dienste (\S+): zusammen ${D} Dienste übernommener Mitarbeiter auf Schichten, die nicht übernommen werden \(wie die Warnung '\.\.\. Dienste \1 mit nicht zugeordneter Schicht ignoriert'\)`),
  whole(String.raw`Verworfene Dienste \S+, Mitarbeiter nicht übernommen: ${D} Dienste, ${H} auf übernommenen Schichten \(im Bedarf gezählt außer ausgeschlossene Gruppe\), dazu ${D} Dienste, ${H} auf Schichten, die nicht übernommen werden`),
  whole(`Bereich .+: ${D} Mitarbeiter mit Diensten in den ${D} Monaten davor ohne den Bereich aus Gruppen, ${D} mit dem Bereich aus Gruppen ohne Dienst darin`), // 2053
  whole(`0 Mitarbeiter ohne Bereich aus Gruppen haben in den ${D} Monaten davor zugeordnete Schichten gearbeitet`), // 2059: more than 0 is to check
  whole(String.raw`Bereiche aus Diensten \(mindestens ${D}\): ${D} Bereiche ergänzt, davon für ${D} Mitarbeiter ohne Bereich aus Gruppen, die damit übernommen werden`), // 2104
  whole(String.raw`Bereiche einer Person aus der Historie \(ab ${D} Diensten(, Gruppen als Reserve)?\): ${D} Bereiche aus der Historie, ${D} aus Gruppen als Reserve nur von Hand, ${D} aus Gruppen weggelassen; ${D} Mitarbeiter ohne Bereich mit ${D} Diensten behalten die Bereiche aus Gruppen`), // 2161
  whole(`Bereiche aus Gruppen als Reserve: ${D} Einschränkungen 'nur von Hand' ergänzt`), // 2212
  whole(`Schichten im Bereich .+: ${D} Mitarbeiter mit (keinem Dienst|weniger als ${D} Diensten) in mindestens einer Schicht des Bereichs in den ${D} Monaten davor, ${D} Paare aus Mitarbeiter und Schicht`), // 2284
  whole(String.raw`Schichten aus Diensten: ${D} Mitarbeiter mit zu kurzer Historie \(weniger als ${D} Dienste in ihren Bereichen oder Eintritt nach \S+\) nicht bewertet, ${D} Paare aus Mitarbeiter und Schicht mit Einschränkung aus SP5 belassen`), // 2288
  whole(String.raw`Schichten aus Diensten \(mindestens ${D}\): ${D} Einschränkungen 'nur auf Anfrage' ergänzt`), // 2292
  whole(String.raw`Bereiche nicht mehr gearbeitet \(kein Dienst in den letzten ${D} Monaten mit Diensten\): ${D} Mitarbeiter, ${D} Paare aus Mitarbeiter und Bereich, ${D} Einschränkungen 'nur auf Anfrage' ergänzt; ${D} Mitarbeiter mit weniger als ${D} Monaten mit Diensten oder Eintritt ab \S+ nicht bewertet`), // 2351
  whole(`Schichtmix aus der Historie: ${D} Mitarbeiter mit Mix, ${D} mit weniger als ${D} Diensten in den ${D} Monaten davor ohne Mix`), // 2398
  whole(`Korrekturen: ${D} Mitarbeiter korrigiert, ${D} Felder angewendet, ${D} Felder übersprungen`), // Sp5Export.java
  whole(`Korrekturen Version 2: ${D} Mitarbeiter ausgeschlossen, Bedarf in ${D} Bereichen ersetzt, ${D} Bereiche übersprungen`), // Corrections.java
];
// 869 (restrictions only for holidays), 1099 (half holidays) and 1316 (a date without demand in the source) name source
// data the plan will not respect: to check


/** 'info' for a warning that is information about the run, else 'check': someone has to act or decide. */
export const warningGroup = (warning) => (INFO_WARNINGS.some((p) => p.test(String(warning))) ? 'info' : 'check');

/** The warnings of a run as { check, info }, each in their order. */
export function splitWarnings(warnings) {
  const all = warnings ?? [];
  return { check: all.filter((w) => warningGroup(w) === 'check'), info: all.filter((w) => warningGroup(w) === 'info') };
}

// The counts per area among the information (2053, 2284, 1526): each pattern, its columns and their values
const AREA_LINES = [
  [/^Bereich (.+): (\d+) Mitarbeiter mit Diensten in den (\d+) Monaten davor ohne den Bereich aus Gruppen, (\d+) mit dem Bereich aus Gruppen ohne Dienst darin$/,
    (x) => ({ worked: x[2], idle: x[4] })],
  [/^Schichten im Bereich (.+): (\d+) Mitarbeiter mit (keinem Dienst|weniger als \d+ Diensten) in mindestens einer Schicht des Bereichs in den (\d+) Monaten davor, (\d+) Paare aus Mitarbeiter und Schicht$/,
    (x) => ({ few: x[2], pairs: x[5] }), 4, 3],
  [/^Bedarf im Bereich (.+), Spitze je Tagestyp aus der Historie\/aus SP5: (.*); (\d+) Dienste in den (\d+) Monaten (?:davor|bis \d{4}-\d{2}) gezählt, davon (\d+) von Mitarbeitern, die nicht übernommen werden; (\d+) nicht gezählt \(ausgeschlossene Gruppe\)$/,
    (x) => ({ peaks: x[2].replace(/\b(MON|TUE|WED|THU|FRI|SAT|SUN|HOL)\b/g, dayLabel), counted: x[3], notTaken: x[5], excluded: x[6] }), 4],
];
const AREA_COLUMNS = ['area', 'worked', 'idle', 'few', 'pairs', 'peaks', 'counted', 'notTaken', 'excluded'];

/**
 * The counts per area among the information about a run as one table: { columns: [{ key, label }] (only those of
 * the kinds there are), rows (one per area, in the order they come), months (of the history they count), lines (the
 * other lines, and one of those kinds that does not fit its pattern) }.
 */
export function areaTable(info) {
  const rows = new Map();
  const lines = [];
  let months = null;
  let few = 'keinem Dienst';
  for (const line of info) {
    const found = AREA_LINES.map(([pattern, values, monthAt = 3, fewAt]) => [pattern.exec(line), values, monthAt, fewAt]).find(([x]) => x);
    if (!found) {
      lines.push(line);
      continue;
    }
    const [x, values, monthAt, fewAt] = found;
    months ??= x[monthAt];
    if (fewAt) few = x[fewAt];
    if (!rows.has(x[1])) rows.set(x[1], { area: x[1] });
    Object.assign(rows.get(x[1]), values(x));
  }
  const all = [...rows.values()];
  const columns = AREA_COLUMNS.filter((key) => all.some((r) => r[key] !== undefined))
    .map((key) => ({ key, label: t(`plugin.sp5.info.col.${key}`, { few }) }));
  return { columns, rows: all, months, lines };
}

// ---- comparison ----

/** Natural order of ids (E9 before E10), then by name. */
export const byId = (list) => [...list].sort((a, b) => compareValues(a.id, b.id) || compareValues(a.name, b.name));

/** The German name of a section of the dataset in the counts (the raw name for an unknown one). */
export const sectionName = (section) => known('plugin.sp5.compare.count', section) ?? section;

/** "+3", "−2" or "0". */
export function difference(old, now) {
  const d = (Number(now) || 0) - (Number(old) || 0);
  return d > 0 ? `+${d.toLocaleString('de-AT')}` : d < 0 ? `−${(-d).toLocaleString('de-AT')}` : '0';
}

const isoDate = /^\d{4}-\d{2}-\d{2}$/;
const de = (iso) => `${iso.slice(8, 10)}.${iso.slice(5, 7)}.${iso.slice(0, 4)}`;

/** A person's field value as text: dates, numbers, lists, shift mix and family rules readable, empty as "offen". */
export function fieldValue(field, value, areaName = (id) => id) {
  if (value == null || value === '' || (Array.isArray(value) && !value.length)) return t('plugin.sp5.compare.empty');
  if (field === 'shiftMix') return mixText(value, areaName) || t('plugin.sp5.compare.empty');
  if (field === 'familyRules' && Array.isArray(value)) return value.map(familyText).join('; ');
  if (field === 'areaIds' && Array.isArray(value)) return value.map(areaName).join(', ');
  if (typeof value === 'boolean') return value ? t('common.yes') : t('common.no');
  if (typeof value === 'number') return value.toLocaleString('de-AT', { maximumFractionDigits: 2 });
  if (typeof value === 'string' && isoDate.test(value)) return de(value);
  if (Array.isArray(value)) return value.map((v) => fieldValue(field, v, areaName)).join(', ');
  if (typeof value === 'object') return JSON.stringify(value);
  return String(value);
}

/** The label of a person field: the core's, else the plugin's own. */
export const fieldName = (field) => (fieldLabel(field) !== field ? fieldLabel(field) : known('plugin.sp5.field', field) ?? field);

/** The restriction changes of a person as ["+ text", "− text"]; shifts maps shift ids to shift types. */
export function restrictionLines(change, shifts = new Map()) {
  return [...(change.added ?? []).map((r) => `+ ${restrictionText(r, shifts)}`), ...(change.removed ?? []).map((r) => `− ${restrictionText(r, shifts)}`)];
}

const DAYS = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN'];
/** Days of a demand rule: runs of weekdays as "Mo–Fr", then single days and the holiday. */
export function daysLabel(days) {
  const set = new Set(days ?? []);
  const parts = [];
  for (let i = 0; i < DAYS.length; i++) {
    if (!set.has(DAYS[i])) continue;
    let j = i;
    while (j + 1 < DAYS.length && set.has(DAYS[j + 1])) j++;
    parts.push(j - i >= 2 ? `${dayLabel(DAYS[i])}–${dayLabel(DAYS[j])}` : DAYS.slice(i, j + 1).map(dayLabel).join(', '));
    i = j;
  }
  if (set.has('HOL')) parts.push(dayLabel('HOL'));
  for (const d of set) if (!DAYS.includes(d) && d !== 'HOL') parts.push(d);
  return parts.join(', ');
}

/** "AN Mo–Fr 07:00–19:00", with the date "AN 06.01.2027 00:00–00:00", on the day after "AN Mo 05:00–07:00 am Folgetag". */
export function demandLabel(d) {
  const when = d.date ? de(d.date) : daysLabel(d.days);
  return [d.areaId, when, `${String(d.from).slice(0, 5)}–${String(d.to).slice(0, 5)}`, d.nextDay && t('plugin.sp5.compare.nextDay')].filter(Boolean).join(' ');
}

/**
 * The staffing of a demand group: "1–2" for each rule; an empty max means the minimum is also the maximum (as on the
 * core's demand page), so "2"; no rule "–".
 */
export function demandValues(list) {
  if (!list?.length) return '–';
  // an empty max: the minimum is also the maximum ("2"); a max equal to the minimum is written out ("2–2")
  return list.map((x) => (x.max == null ? String(x.min) : `${x.min}–${x.max}`)).join(', ');
}

// ---- mapping editor ----

export const ENTRY_LISTS = ['areas', 'shifts', 'groups'];
export const PATTERN_LISTS = ['ignoreShifts', 'ignoreGroups', 'excludeGroups', 'volunteerGroups', 'compensatoryRestAbsences', 'ignoreAbsences', 'sickAbsences'];
export const KNOWN_KEYS = [...ENTRY_LISTS, ...PATTERN_LISTS, 'ignoreShiftsAsAbsence'];
export const isObject = (x) => x != null && typeof x === 'object' && !Array.isArray(x);

/** A new entry of a section. */
export function newEntry(section) {
  if (section === 'areas') return { id: '', name: '', color: '#E8E8E8' };
  if (section === 'shifts') return { match: '', areaId: '' };
  if (section === 'groups') return { match: '', areaIds: [] };
  return '';
}

/** The mapping with a list of a section (created when missing); the mapping's key order stays. */
export function sectionList(mapping, section) {
  if (!Array.isArray(mapping[section])) mapping[section] = [];
  return mapping[section];
}

/** Moves the entry at i by delta (−1 up, +1 down) within the list; returns its new index. */
export function moveEntry(list, i, delta) {
  const j = i + delta;
  if (j < 0 || j >= list.length) return i;
  [list[i], list[j]] = [list[j], list[i]];
  return j;
}

/** Sets an optional key: absent for '' (the default), else the value; the other keys keep their order. */
export function setOptional(entry, key, value) {
  if (value === '' || value === undefined) delete entry[key];
  else entry[key] = value;
}

/** Switches an area of a group rule on or off; areaIds stay in the order of the areas, unknown ids after them. */
export function toggleArea(rule, areaId, on, areaOrder) {
  const ids = new Set(Array.isArray(rule.areaIds) ? rule.areaIds : []);
  if (on) ids.add(areaId);
  else ids.delete(areaId);
  rule.areaIds = [...areaOrder.filter((a) => ids.has(a)), ...[...ids].filter((a) => !areaOrder.includes(a))];
}

/** The mapping as mapping.json: two spaces, the key order kept, a final newline. */
export const mappingJson = (mapping) => `${JSON.stringify(mapping, null, 2)}\n`;

// ---- codes of the folder ----

const CATEGORY = { EARLY: 'early', DAY: 'day', LATE: 'late', NIGHT: 'night' };
export const categoryLabel = (c) => (CATEGORY[c] ? t(`plugin.sp5.category.${CATEGORY[c]}`) : c);

/** What a rule decides for a shift, a group or an absence type, as text; none: no rule (not imported). */
export function resultText(kind, result) {
  const n = (result.index ?? 0) + 1;
  switch (result.kind) {
    case 'rule':
      return kind === 'groups' ? t('plugin.sp5.codes.ruleGroup', { n, areas: (result.areaIds ?? []).join(', ') })
        : t('plugin.sp5.codes.ruleShift', { n, area: result.areaId ?? '', category: result.category ? `, ${categoryLabel(result.category)}` : '' });
    case 'ignored':
      return t('plugin.sp5.codes.ignored', { list: t(`plugin.sp5.map.${{ shifts: 'ignoreShifts', groups: 'ignoreGroups', absenceTypes: 'ignoreAbsences' }[kind]}`), n });
    case 'excluded':
      return t('plugin.sp5.codes.excluded', { n });
    case 'compensatoryRest':
      return t('plugin.sp5.codes.compensatoryRest', { n });
    case 'inherited':
      return t('plugin.sp5.codes.inherited', { name: result.fromName ?? result.from ?? '', result: resultText(kind, result.result ?? {}) });
    default:
      return kind === 'absenceTypes' ? t('plugin.sp5.codes.absence') : t('plugin.sp5.codes.none');
  }
}

/** Which section and entry decides each result: { '<section>': Map(index → [labels]) } for the "trifft" cells. */
export function hitsBySection(codes) {
  const out = Object.fromEntries([...ENTRY_LISTS, ...PATTERN_LISTS].map((s) => [s, new Map()]));
  const add = (section, index, label) => {
    if (!out[section].has(index)) out[section].set(index, []);
    out[section].get(index).push(label);
  };
  const SECTION = {
    shifts: { rule: 'shifts', ignored: 'ignoreShifts' },
    groups: { rule: 'groups', ignored: 'ignoreGroups', excluded: 'excludeGroups' },
    absenceTypes: { compensatoryRest: 'compensatoryRestAbsences', ignored: 'ignoreAbsences' },
  };
  for (const kind of Object.keys(SECTION)) {
    for (const x of codes?.[kind] ?? []) {
      const section = SECTION[kind][x.result?.kind];
      if (section) add(section, x.result.index, kind === 'groups' ? x.name : x.code);
      if (kind === 'absenceTypes' && x.sick != null) add('sickAbsences', x.sick, x.code);
      if (kind === 'groups' && x.volunteer != null) add('volunteerGroups', x.volunteer, x.name);
    }
  }
  return out;
}

/** Shifts and groups of the folder without a rule and not ignored: { shifts: [codes], groups: [names] }. */
export function unmatched(codes) {
  // a hidden shift without a rule is left out: the import drops it unless it has duties, and then it warns
  return { shifts: (codes?.shifts ?? []).filter((x) => x.result?.kind === 'none' && !x.hidden).map((x) => x.code),
    groups: (codes?.groups ?? []).filter((x) => x.result?.kind === 'none').map((x) => x.name) };
}

// ---- proposals ----

export const PROPOSAL_SECTIONS = ['areas', 'shifts', 'groups', 'compensatoryRest'];

/**
 * Takes a proposal into the mapping (in place): an area, a shift rule (a choice with the chosen area), a group rule,
 * an ignored shift or group, a compensatory rest type. A new area the entry needs comes along (the proposal's
 * newAreas). Returns the ids of the areas added.
 */
export function takeProposal(mapping, section, proposal, choice = null) {
  const added = [];
  const addArea = (area) => {
    const areas = sectionList(mapping, 'areas');
    if (area && !areas.some((a) => isObject(a) && a.id === area.id)) {
      areas.push({ id: area.id, name: area.name, color: area.color });
      added.push(area.id);
    }
  };
  if (section === 'areas') {
    addArea(proposal);
    return added;
  }
  const needed = proposal.kind === 'choice' ? [choice] : proposal.kind === 'rule' ? (proposal.areaId ? [proposal.areaId] : proposal.areaIds ?? []) : [];
  for (const area of proposal.newAreas ?? []) if (needed.includes(area.id)) addArea(area);
  if (section === 'shifts') {
    if (proposal.kind === 'ignored') sectionList(mapping, 'ignoreShifts').push(proposal.match);
    else sectionList(mapping, 'shifts').push({ match: proposal.match, areaId: proposal.kind === 'choice' ? choice : proposal.areaId });
  } else if (section === 'groups') {
    if (proposal.kind === 'ignored') sectionList(mapping, 'ignoreGroups').push(proposal.match);
    else sectionList(mapping, 'groups').push({ match: proposal.match, areaIds: [...proposal.areaIds] });
  } else if (section === 'compensatoryRest') sectionList(mapping, 'compensatoryRestAbsences').push(proposal.match);
  return added;
}

/** The short text of what a proposal adds: "A1 → TA", "A1: ignorieren", "Team Annahme → TA". */
export function proposalTitle(section, p) {
  const what = (section === 'areas' ? `${p.id} ${p.name}` : section === 'groups' ? p.name : `${p.code} ${p.name ?? ''}`).trim();
  if (section === 'areas') return p.family ? t('plugin.sp5.propose.areaFamily', { what, family: p.family }) : t('plugin.sp5.propose.area', { what, group: p.group });
  if (section === 'compensatoryRest') return t('plugin.sp5.propose.rest', { what });
  if (p.kind === 'ignored') return t('plugin.sp5.propose.ignored', { what });
  if (p.kind === 'choice') return t('plugin.sp5.propose.choice', { what, areas: p.choices.map((c) => c.areaId).join(', ') });
  return t('plugin.sp5.propose.rule', { what, areas: p.areaId ?? (p.areaIds ?? []).join(', ') });
}

/**
 * Takes every proposal that needs no choice into the mapping (in place), section by section, as "Alle übernehmen" of
 * each section does: an area that came along with a rule is no proposal of its own any more. Returns what was taken
 * ({ count, areas: the areas added }) and the proposals left (those with a choice of areas).
 */
export function takeEvery(mapping, proposals) {
  const left = Object.fromEntries(PROPOSAL_SECTIONS.map((s) => [s, [...(proposals?.[s] ?? [])]]));
  const areas = [];
  let count = 0;
  for (const section of PROPOSAL_SECTIONS) {
    for (const p of left[section].filter((x) => x.kind !== 'choice')) {
      if (!left[section].includes(p)) continue;
      const added = takeProposal(mapping, section, p);
      areas.push(...added);
      count += 1;
      left[section] = left[section].filter((x) => x !== p);
      if (section !== 'areas') left.areas = left.areas.filter((a) => !added.includes(a.id));
    }
  }
  return { count, areas, left };
}

/** How many proposals there are. */
export const proposalCount = (proposals) => PROPOSAL_SECTIONS.reduce((n, s) => n + (proposals?.[s]?.length ?? 0), 0);
