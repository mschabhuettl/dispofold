// Bericht (a fold of the step Ergebnis under Daten übernehmen): the report of the last run (GET lauf/bericht), one section per row type with its own columns, a search
// over all columns, filters by row type, person and area, sorting by a click on a header. "Bericht als CSV" saves the
// file as the export writes it. The warnings of the run have their own fold above it (renderWarnings).
import { guarded, h, info, matchesTerms, saveBlob, searchTerms, sortableTable, t } from '../../../frontend/src/lib/plugin-api.js';
import { NOTICE_STATUSES, cellText, columnLabel, firstItems, isBlocker, isNumberColumn, newAreasText, noDemandRows, reportGroups, rowAreas, rowMatches, rowPeople, sortValue,
  typeHelp, typeLabel, names, warningKind } from './model.js';
import { ID, noRun, orNoRun } from './shared.js';

/**
 * In plain words, for the top of a run's result: whether the run looks fine and what else to look at first
 * (firstItems without the blockers: those the guided flow lists at its tick "Trotzdem weiter"); with blockers it is
 * never "in Ordnung", and without anything else it says nothing.
 */
export function verdict(report, run) {
  const all = firstItems(report, run);
  const items = all.filter((i) => !isBlocker(i));
  const warned = (report.warnings ?? []).length;
  if (!all.length) return h('p.alert', { id: 'sp5-report-verdict', role: 'note' }, t('plugin.sp5.report.fine', { warnings: warned }));
  if (!items.length) return '';
  return h('div.alert', { id: 'sp5-report-verdict', role: 'note' },
    h('p', {}, t('plugin.sp5.report.firstTitle')),
    h('ul', {}, items.map((i) => h('li', { 'data-kind': i.kind }, i.text))),
    h('p', {}, t('plugin.sp5.report.then', { warnings: warned })));
}

/** A choice of the report's filters: all, or one of the options [value, text]. */
const select = (id, label, all, options, onchange) => h('div.field', {}, h('label', { for: id }, label),
  h('select', { id, onchange }, h('option', { value: '' }, all), options.map(([v, text]) => h('option', { value: v }, text))));
const sorted = (values) => [...new Set(values)].sort((a, b) => a.localeCompare(b, 'de', { numeric: true }));

/** The warnings of a run, in their own fold above the report: a search and filters by kind and area. */
export function renderWarnings(root, report) {
  // the export program's words shown with today's (the file keeps them, for the comparison byte for byte)
  const warnings = (report.warnings ?? []).map((w) => w.replaceAll('nur auf Anfrage', 'nur von Hand'));
  const search = h('input', { id: 'sp5-warning-search', type: 'search', autocomplete: 'off', oninput: apply });
  const kindFilter = select('sp5-warning-kind', t('plugin.sp5.report.warningKind'), t('plugin.sp5.report.all'),
    sorted(warnings.map(warningKind)).map((k) => [k, `${k} (${warnings.filter((w) => warningKind(w) === k).length})`]), apply);
  const areaFilter = select('sp5-warning-area', t('plugin.sp5.col.bereich'), t('plugin.sp5.report.all'),
    sorted((report.rows ?? []).flatMap(rowAreas)).map((a) => [a, a]), apply);
  const list = h('ul', { id: 'sp5-warnings' });
  function apply() {
    const terms = searchTerms(search.value);
    const kind = kindFilter.querySelector('select').value;
    const area = areaFilter.querySelector('select').value;
    const shown = warnings.filter((w) => (!kind || warningKind(w) === kind) && matchesTerms(w, terms) && names(w, area));
    list.replaceChildren(...shown.map((w) => h('li', {}, w)));
    if (!shown.length) list.append(h('li.muted', {}, warnings.length ? t('plugin.sp5.report.noMatch') : t('plugin.sp5.report.noWarnings')));
  }
  root.append(h('div.toolbar', {}, h('div.field', {}, h('label', { for: 'sp5-warning-search' }, t('plugin.sp5.report.search')), search),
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
      h('table.data', {}, h('thead', {}, h('tr', {}, h('th', { scope: 'col' }, columnLabel('bereich')), h('th.num', { scope: 'col' }, columnLabel('dienste_historie')))),
        h('tbody', {}, noDemand.map(([name, duties]) => h('tr', {}, h('td', {}, name), h('td.num', {}, String(duties))))))) : '',
    h('div.toolbar', {},
      h('div.field', {}, h('label', { for: 'sp5-report-search' }, t('plugin.sp5.report.search')), search),
      info(t('plugin.sp5.report.search.help'), t('plugin.sp5.report.search')),
      typeFilter, personFilter, areaFilter, csv),
    count,
    ...sections.map((s) => s.element));
  apply();
}
