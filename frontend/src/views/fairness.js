// Fairness-Übersicht: "Fällt auf" in plain sentences, dot strips of the key figures, and the sortable table of all
// metrics behind a disclosure. Planners and viewers get the same sections; viewers lack the personal figures (the
// loads, hours against the goal, account, wishes).
import { disclosure } from '../lib/disclosure.js';
import { monthDates, monthLabel } from '../lib/dates.js';
import { fmt, h, svg } from '../lib/dom.js';
import { fairnessRows, KEY_METRICS, metricSpreads, metricsFor, nightOutside, nightReasonText, sortRows, standoutReasons, standouts } from '../lib/fairness.js';
import { personName } from '../lib/grid-model.js';
import { info } from '../lib/info.js';
import { nightShareIgnored } from '../lib/shift-mix.js';
import { t } from '../lib/texts.js';

export async function render(root, ctx) {
  const metrics = metricsFor(ctx.canEdit);
  const { api, month } = ctx;
  // inputs, plan and rules only for the reasons under "Fällt auf" (planners: the reasons tell restrictions, wishes and
  // the usual mix); the page works without them
  const extra = (load) => (ctx.canEdit ? load().catch(() => null) : null);
  const [dataset, analysis, period, state, rules] = await Promise.all([ctx.dataset(), api.analysis(month).catch(() => null),
    extra(() => api.period(month)), extra(() => api.planState(month)), extra(() => api.rules())]);
  root.append(h('h1', {}, t('fairness.title', { month: monthLabel(month) })));
  if (!analysis?.people?.length) {
    root.append(h('p.alert', {}, t('common.noPlan')));
    return;
  }
  let sortKey = 'name';
  let ascending = true;
  const rows = fairnessRows(analysis.people, dataset.people);
  const spreads = metricSpreads(rows);
  // the key figures a role may see: viewers get no goal, so no hours chart
  const keyMetrics = KEY_METRICS.map((id) => metrics.find((m) => m.id === id)).filter(Boolean);
  // the table scrolls in its own box, its header row and first column stay
  const tableHost = h('div.fairness-table-wrap', {});

  root.append(
    standoutSection(rows, ctx.canEdit ? { dataset, period, plan: state?.plan, rules, dates: monthDates(month) } : null),
    h('h2', {}, t('fairness.spreadHeading')),
    h('p.muted', {}, t('fairness.spreadHelp')),
    h('div.grid-2', {}, keyMetrics.map((m) => spreadStrip(m, rows, spreads[m.id]))),
    disclosure({ id: 'fairness-table', variant: 'b', title: h('h2.fold-title', {}, t('fairness.tableHeading')) },
      ctx.canEdit ? h('p.fairness-measure', {}, t('fairness.measure')) : '',
      analysis.people.some(nightOutside) ? h('p.muted', {}, t('fairness.nightHelp'),
        rows.some((r) => nightShareIgnored(r.stats, r.person.shiftMix)) ? [' ', t('mix.never.help')] : '') : '',
      tableHost),
  );

  function draw() {
    const sorted = sortRows(rows, sortKey, ascending);
    const th = (key, label, num, help) => h('th', { class: num ? 'num' : '', scope: 'col', 'aria-sort': sortKey === key ? (ascending ? 'ascending' : 'descending') : 'none' },
      h('button', { type: 'button', 'data-sort': key, onclick: () => {
        ascending = sortKey === key ? !ascending : true;
        sortKey = key;
        draw();
        tableHost.querySelector(`[data-sort="${key}"]`).focus({ preventScroll: true }); // the keyboard stays on the header
      } },
        label, sortKey === key ? (ascending ? ' ▲' : ' ▼') : ''), help && info(help, label));
    tableHost.replaceChildren(h('table.data', {},
      h('thead', {}, h('tr', {}, th('name', t('fairness.person'), false), metrics.map((m) => th(m.id, m.label, true, t(`help.figure.${m.id}`))))),
      h('tbody', {}, sorted.map((r) => h('tr', {},
        h('th', { scope: 'row' }, h('a', { href: `#/person/${encodeURIComponent(r.person.id)}` }, personName(r.person))),
        metrics.map((m) => h('td.num', {}, format(m, r.values[m.id]), m.id === 'nightLoad' && nightMark(r.stats, r.person.shiftMix))))))));
  }
  draw();
}

/**
 * "Fällt auf": one sentence per person far above the mean of a duty count, with the reasons the data give (planners
 * only, data null for viewers), above the charts; or that nobody is.
 */
function standoutSection(rows, data) {
  const list = standouts(rows);
  return h('section.section', { id: 'fairness-standouts', 'aria-labelledby': 'h-standouts' },
    h('h2', { id: 'h-standouts' }, t('fairness.standout.title'), info(t('help.fairness.standout'), t('fairness.standout.title'))),
    list.length ? h('ul', {}, list.map((x) => h('li', {},
      h('a', { href: `#/person/${encodeURIComponent(x.person.id)}` }, personName(x.person)), ' ',
      standoutText(x.metric.id, { value: format(x.metric, x.value), mean: format(x.metric, Math.round(x.mean * 10) / 10) }),
      data ? reasonText(standoutReasons(x, data)) : '')))
      : h('p', {}, t('fairness.standout.none')));
}

/** The reasons after the sentence, nothing without one (the name links to the person's page). */
function reasonText(reasons) {
  return reasons.length ? [' ', h('span.standout-reason', {}, t('fairness.standout.reasons', { list: reasons.join('; ') }))] : '';
}

/** The sentence of a standout after the name, per duty count. */
function standoutText(id, values) {
  if (id === 'nights') return t('fairness.standout.nights', values);
  if (id === 'weekendsWorked') return t('fairness.standout.weekendsWorked', values);
  if (id === 'holidays') return t('fairness.standout.holidays', values);
  return t('fairness.standout.unpopular', values);
}

/** Marks a person outside the night comparison, with the reason (planners only: viewers get no reason). usual: the stored mix. */
function nightMark(stats, usual) {
  const reason = nightOutside(stats);
  if (!reason) return null;
  const text = nightReasonText(reason);
  const title = nightShareIgnored(stats, usual) ? t('mix.never.title') : t('fairness.night.title', { reason: text });
  return [' ', h('span.badge.night-outside', { title, 'data-reason': reason }, text)];
}

function format(metric, v) {
  if (metric.percent) return fmt.pct(v);
  return fmt.num(v, metric.digits ?? (Number.isInteger(v) ? 0 : 1));
}

function spreadStrip(metric, rows, s) {
  const width = 420;
  const height = 46;
  const pad = 12;
  const title = h('div', { style: { fontWeight: 600 } }, metric.label, ' ',
    h('span.muted', { style: { fontWeight: 400 } }, s.count ? t('fairness.summary', { min: format(metric, s.min), mean: format(metric, s.mean), max: format(metric, s.max) }) : t('fairness.noValues')));
  if (!s.count) return h('div.spread', {}, title);
  const lo = metric.percent ? 0 : Math.min(0, s.min);
  const hi = metric.percent ? 1 : Math.max(s.max, lo + 1);
  const x = (v) => pad + ((v - lo) / (hi - lo)) * (width - 2 * pad);
  const dots = rows.filter((r) => r.values[metric.id] != null).map((r, i) =>
    svg('circle', { cx: x(r.values[metric.id]), cy: 18 + ((i % 3) - 1) * 5, r: 3.5, class: 'chart-dot' },
      svg('title', {}, `${personName(r.person)}: ${format(metric, r.values[metric.id])}`)));
  return h('div.spread', {}, title, svg('svg', { width, height, viewBox: `0 0 ${width} ${height}`, role: 'img',
    'aria-label': t('fairness.chartLabel', { metric: metric.label, min: format(metric, s.min), mean: format(metric, s.mean), max: format(metric, s.max) }) },
  svg('rect', { x: x(s.min) - 5, y: 6, width: x(s.max) - x(s.min) + 10, height: 24, class: 'chart-range' }),
  ...dots,
  svg('line', { x1: x(s.mean), x2: x(s.mean), y1: 2, y2: 34, class: 'chart-mean', 'stroke-width': 2.5 }),
  svg('text', { x: pad, y: 44 }, format(metric, lo)),
  svg('text', { x: width - pad, y: 44, 'text-anchor': 'end' }, format(metric, hi))));
}
