// Bericht (a fold of the step Ergebnis under Daten übernehmen): the report of the last run (GET lauf/bericht), one section per row type with its own columns, a search
// over all columns, filters by row type, person and area, sorting by a click on a header. "Bericht als CSV" saves the
// file as the export writes it. The warnings of the run have their own folds above it: Zu prüfen (renderWarnings) and
// Auskunft zum Lauf (renderInfo).
import { guarded, h, info, matchesTerms, saveBlob, searchTerms, sortableTable, t } from '../../../frontend/src/lib/plugin-api.js';
import { NOTICE_STATUSES, cellText, columnLabel, isNumberColumn, newAreasText, noDemandRows, reportGroups, rowAreas, rowMatches, rowPeople, sortValue,
  typeHelp, typeLabel, names, warningKind, splitWarnings, areaTable, verdictOf, SEARCH_FROM, searchLines, areaLabel } from './model.js';
import { ID, noRun, orNoRun, stepHref } from './shared.js';

/**
 * In plain words, for the top of a run's result: whether the run looks fine and what else to look at first
 * (firstItems without the blockers: those the guided flow lists at its tick "Trotzdem weiter"); with blockers, or with
 * the month before the first planning month planned neither in the folder nor in Dispofold (its own note stands above), it is never "in Ordnung", and
 * without anything else it says nothing.
 */
export function verdict(report, run, known = []) {
  const v = verdictOf(report, run, known);
  if (!v) return '';
  const { items, warned } = v;
  if (v.kind === 'fine') {
    return h('p.alert', { id: 'sp5-report-verdict', role: 'note' },
      warned ? t('plugin.sp5.report.fine', { warnings: warned }) : t('plugin.sp5.report.fineNothing'));
  }
  return h('div.alert', { id: 'sp5-report-verdict', role: 'note' },
    h('p', {}, t('plugin.sp5.report.firstTitle')),
    h('ul', {}, items.map((i) => h('li', { 'data-kind': i.kind }, i.text,
      i.kind === 'ignored' ? [' ', h('a', { href: stepHref('zuordnung') }, t('plugin.sp5.toMapping'))] : ''))),
    warned ? h('p', {}, t('plugin.sp5.report.then', { warnings: warned })) : '');
}

/** A choice of the report's filters: all, or one of the options [value, text]. */
const select = (id, label, all, options, onchange) => h('div.field', {}, h('label', { for: id }, label),
  h('select', { id, onchange }, h('option', { value: '' }, all), options.map(([v, text]) => h('option', { value: v }, text))));
const sorted = (values) => [...new Set(values)].sort((a, b) => a.localeCompare(b, 'de', { numeric: true }));

// the export program's words shown with today's (the file keeps them, for the comparison byte for byte)
const today = (w) => w.replaceAll('nur auf Anfrage', 'nur von Hand').replaceAll('wie die Warnung ', 'wie die Meldung ');

/** The warnings of a run that are to check, in their own fold above the report; without any, a sentence that says so. */
export function renderWarnings(root, report) {
  const { check } = splitWarnings(report.warnings);
  if (!check.length) {
    root.append(h('p', { id: 'sp5-nothing-to-check' }, t('plugin.sp5.report.nothingToCheck')));
    return;
  }
  const lines = check.map(today);
  const list = h('ul', { id: 'sp5-warnings' });
  const count = h('p.muted', { id: 'sp5-warnings-count', 'aria-live': 'polite' });
  const search = h('input', { id: 'sp5-warnings-search', type: 'search', autocomplete: 'off', oninput: apply });
  function apply() {
    const shown = searchLines(lines, search.value);
    list.replaceChildren(...shown.map((w) => h('li', {}, w)));
    count.textContent = shown.length === lines.length ? '' : `${t('plugin.sp5.report.warningsSome', { shown: shown.length, total: lines.length })} ${shown.length ? '' : t('plugin.sp5.report.noMatch')}`.trim();
  }
  // a search for a long list (a handful of lines needs none)
  if (lines.length > SEARCH_FROM) {
    root.append(h('div.toolbar', {}, h('div.field', {}, h('label', { for: 'sp5-warnings-search' }, t('plugin.sp5.report.search')), search)), count);
  }
  root.append(list);
  apply();
}


/**
 * The information about a run (the other warnings), in a closed fold: the counts per area as one table, the other
 * lines below it with a search and filters by kind and area (the area also for the table).
 */
export function renderInfo(root, report) {
  const table = areaTable(splitWarnings(report.warnings).info);
  const lines = table.lines.map(today);
  // the area's name next to its id where the run knows it (the counts name the id only)
  const labelOf = (id) => areaLabel(report.areas, id);
  const search = h('input', { id: 'sp5-info-search', type: 'search', autocomplete: 'off', oninput: apply });
  const kindFilter = select('sp5-info-kind', t('plugin.sp5.report.warningKind'), t('plugin.sp5.report.all'),
    sorted(lines.map(warningKind)).map((k) => [k, `${k} (${lines.filter((w) => warningKind(w) === k).length})`]), apply);
  const areaFilter = select('sp5-info-area', t('plugin.sp5.col.bereich'), t('plugin.sp5.report.all'),
    sorted([...(report.rows ?? []).flatMap(rowAreas), ...table.rows.map((r) => r.area)]).map((a) => [a, labelOf(a)]), apply);
  const body = h('tbody', {});
  const areas = table.rows.length ? h('div', {},
    Number(table.months) > 0 ? h('p', { id: 'sp5-info-areas-caption' }, t('plugin.sp5.info.areas', { months: Number(table.months) })) : '',
    h('table.data', { id: 'sp5-info-areas', 'aria-labelledby': Number(table.months) > 0 ? 'sp5-info-areas-caption' : null },
      h('thead', {}, h('tr', {}, table.columns.map((c) => h('th', { scope: 'col' }, c.label)))), body)) : '';
  const list = h('ul', { id: 'sp5-info' });
  function apply() {
    const terms = searchTerms(search.value);
    const kind = kindFilter.querySelector('select').value;
    const area = areaFilter.querySelector('select').value;
    body.replaceChildren(...table.rows.filter((r) => !area || r.area === area).map((r) => h('tr', {},
      table.columns.map((c) => (c.key === 'area' ? h('th', { scope: 'row' }, labelOf(r[c.key] ?? ''))
        : c.key === 'peaks' ? h('td', {}, r[c.key] ?? '') : h('td.num', {}, r[c.key] ?? ''))))));
    const shown = lines.filter((w) => (!kind || warningKind(w) === kind) && matchesTerms(w, terms) && names(w, area));
    list.replaceChildren(...shown.map((w) => h('li', {}, w)));
    if (!shown.length) list.append(h('li.muted', {}, lines.length ? t('plugin.sp5.report.noMatch') : t('plugin.sp5.report.noWarnings')));
  }
  root.append(h('p.muted', {}, t('plugin.sp5.info.help')), areas,
    h('div.toolbar', {}, h('div.field', {}, h('label', { for: 'sp5-info-search' }, t('plugin.sp5.report.search')), search),
      kindFilter, areaFilter), list);
  apply();
}

/** The report of the last run, inside the result of Einlesen (its verdict stands on top of that result). */
export async function render(root, ctx) {
  const api = ctx.api.plugin(ID);
  const [report, dataset] = await Promise.all([orNoRun(() => api.get('lauf/bericht')), ctx.dataset().catch(() => null)]);
  if (!report) {
    root.append(noRun());
    return;
  }
  const people = new Set((dataset?.people ?? []).map((p) => p.id));
  const groups = reportGroups(report.columns ?? [], report.rows ?? []);
  const search = h('input', { id: 'sp5-report-search', type: 'search', autocomplete: 'off', oninput: apply });
  const typeFilter = select('sp5-report-type', t('plugin.sp5.report.type'), t('plugin.sp5.report.all'),
    groups.map((g) => [g.type, `${typeLabel(g.type)} (${g.rows.length})`]), apply);
  const personFilter = select('sp5-report-person', t('plugin.sp5.col.person'), t('plugin.sp5.report.all'),
    sorted((report.rows ?? []).flatMap(rowPeople)).map((p) => [p, p]), apply);
  const areaFilter = select('sp5-report-area', t('plugin.sp5.col.bereich'), t('plugin.sp5.report.all'),
    sorted((report.rows ?? []).flatMap(rowAreas)).map((a) => [a, a]), apply);
  const count = h('p', { id: 'sp5-report-count', 'aria-live': 'polite' });
  const csv = h('button.btn.btn-secondary', { id: 'sp5-report-csv', type: 'button' }, t('plugin.sp5.report.csv'));
  csv.addEventListener('click', async () => {
    const file = await guarded(() => api.file('lauf/bericht.csv', 'dispofold-sp5-bericht.csv'));
    if (file) saveBlob(file.blob, file.filename);
  });

  const cell = (column, row) => {
    const value = row[column];
    const text = cellText(column, value);
    if (column === 'person' && value && people.has(value)) return h('a', { href: `#/person/${encodeURIComponent(value)}` }, value);
    if (column === 'status' && NOTICE_STATUSES.has(value)) return h('span.badge.badge-hard', { title: value }, text);
    return text !== String(value ?? '') ? h('span', { title: value }, text) : text;
  };
  const sections = groups.map((g) => {
    const id = `sp5-type-${g.type.replace(/[^a-z0-9_-]/gi, '')}`;
    const table = sortableTable(g.columns.map((c) => ({ label: columnLabel(c), title: c, num: isNumberColumn(c),
      value: (row) => sortValue(c, row[c]), cell: (row) => cell(c, row) })), { label: typeLabel(g.type) });
    const heading = h('h4', { id: `h-${id}` });
    const element = h('section.section', { id, 'aria-labelledby': `h-${id}`, 'data-type': g.type }, heading,
      h('p.muted', {}, typeHelp(g.type)), table.element);
    return { g, table, heading, element };
  });

  function apply() {
    const filter = { terms: searchTerms(search.value), type: typeFilter.querySelector('select').value,
      person: personFilter.querySelector('select').value, area: areaFilter.querySelector('select').value };
    let shown = 0;
    for (const s of sections) {
      const rows = s.g.rows.filter((r) => rowMatches(r, filter));
      shown += rows.length;
      s.table.show(rows);
      s.element.hidden = !rows.length;
      s.heading.replaceChildren(typeLabel(s.g.type), ' ', h('span.muted', {},
        rows.length === s.g.rows.length ? `(${rows.length})` : t('plugin.sp5.report.some', { shown: rows.length, total: s.g.rows.length })));
    }
    const total = report.rows?.length ?? 0;
    count.textContent = shown === total ? t('plugin.sp5.report.count', { total })
      : [t('plugin.sp5.report.countSome', { shown, total }), shown ? '' : t('plugin.sp5.report.noMatch')].join(' ').trim();
  }

  // not in the file: the areas for which only the last months of the history give a minimum demand
  const newAreas = report.newAreas ?? [];
  // nor the areas without minimum demand with their duties in the history
  const noDemand = noDemandRows(report);
  root.append(
    newAreas.length ? h('section.section', { id: 'sp5-new-areas', 'aria-labelledby': 'h-sp5-new-areas' },
      h('h4', { id: 'h-sp5-new-areas' }, t('plugin.sp5.report.newAreas'), ' ', h('span.muted', {}, `(${newAreas.length})`)),
      h('p.muted', {}, t('plugin.sp5.report.newAreas.help')),
      h('ul', {}, newAreas.map((a) => h('li', { 'data-area': a.areaId }, t(a.taken ? 'plugin.sp5.report.newArea.taken' : 'plugin.sp5.report.newArea.open',
        { area: newAreasText([a]), months: a.months }))))) : '',
    noDemand.length ? h('section.section', { id: 'sp5-report-no-demand', 'aria-labelledby': 'h-sp5-report-no-demand' },
      h('h4', { id: 'h-sp5-report-no-demand' }, t('plugin.sp5.report.noDemand'), ' ', h('span.muted', {}, `(${noDemand.length})`)),
      h('p.muted', {}, t('plugin.sp5.report.noDemand.help')),
      h('table.data', { 'aria-labelledby': 'h-sp5-report-no-demand' }, h('thead', {}, h('tr', {}, h('th', { scope: 'col' }, columnLabel('bereich')), h('th.num', { scope: 'col' }, columnLabel('dienste_historie')))),
        h('tbody', {}, noDemand.map(([name, duties]) => h('tr', {}, h('td', {}, name), h('td.num', {}, String(duties))))))) : '',
    h('div.toolbar', {},
      h('div.field', {}, h('label', { for: 'sp5-report-search' }, t('plugin.sp5.report.search')), search),
      info(t('plugin.sp5.report.search.help'), t('plugin.sp5.report.search')),
      typeFilter, personFilter, areaFilter, csv),
    count,
    ...sections.map((s) => s.element));
  apply();
}
