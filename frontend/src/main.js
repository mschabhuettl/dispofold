// Application shell: user, month picker, navigation and hash routing.
import { createApi } from './lib/api.js';
import { datasetCache as createDatasetCache } from './lib/dataset-cache.js';
import { withEffectiveRestrictions } from './lib/area-states.js';
import { addMonths, monthLabel } from './lib/dates.js';
import { installAndRestart, mayInstall, programStillRuns, quitHasEnded, frontEndMode, showPage } from './lib/desktop.js';
import { ask, clearOfKeyboard, downloadFailedText, guarded, h, toast } from './lib/dom.js';
import { EXTRA_PAGES, guideHref, SECTIONS } from './lib/guide.js';
import { logOut } from './lib/logout.js';
import { dismissMenuNotice, menuNotice } from './lib/menu-notice.js';
import { menuEntries, movedAddress, pageTabs, pageViews } from './lib/nav.js';
import { extensionParts } from './lib/expert-parts.js';
import { browserStorage, resetValues } from './lib/planning-values.js';
import { helpPages, pagePath, register, routes as pluginRoutes } from './lib/plugins.js';
import { askForChecks, showReleaseNotice } from './lib/release.js';
import { applyTexts, t } from './lib/texts.js';
import { initThemeToggle } from './lib/theme.js';
import { markStart, showWhatsNew } from './lib/whats-new.js';
import * as roster from './views/roster.js';
import * as timeline from './views/timeline.js';
import * as functions from './views/functions.js';
import * as person from './views/person.js';
import * as areaMatrix from './views/area-matrix.js';
import * as fairness from './views/fairness.js';
import * as check from './views/check.js';
import * as rules from './views/rules.js';
import * as inputs from './views/inputs.js';
import * as masterdata from './views/masterdata.js';
import * as experts from './views/experts.js';
import * as months from './views/months.js';
import * as output from './views/output.js';
import * as takeOver from './views/take-over.js';
import * as settings from './views/settings.js';
import * as guide from './views/guide.js';
import * as changelog from './views/changelog.js';
import { view as extensionsView } from './views/extensions.js';
import BUILT_IN from 'dispofold:plugins';
import HIGHLIGHTS from '../../highlights.json';
import { version } from '../package.json';

/** The plugins built into this program (scripts/build.mjs), with their texts added; see lib/plugins.js. */
const PLUGINS = BUILT_IN.map((p) => register(p));

// Pages in menu groups: the menu shows one entry per group, the pages of a group are tabs above the page; a page with
// tabOf is a view of that tab (a switch under the tabs, viewLabel: the tab page's name there). month: the page belongs
// to the selected month (the month picker shows only there). viewer: the page is offered to viewers too, as a string
// the group it has for them.
const ROUTES = [
  { path: 'uebernehmen', group: 'data', label: t('nav.takeOver'), tab: t('nav.tab.takeOver'), view: takeOver },
  { path: 'plan', group: 'plan', label: t('nav.plan'), tab: t('nav.tab.plan'), viewLabel: t('nav.tab.people'),
    view: roster, month: true, viewer: 'plan' },
  { path: 'funktionen', group: 'plan', label: t('nav.functions'), tab: t('nav.tab.functions'), tabOf: 'plan',
    view: functions, month: true, viewer: 'plan' },
  { path: 'zeitachse', group: 'plan', label: t('nav.timeline'), tab: t('nav.tab.timeline'), tabOf: 'plan',
    view: timeline, month: true, viewer: 'plan' },
  { path: 'eingaben', group: 'plan', label: t('nav.inputs'), view: inputs, month: true },
  { path: 'pruefen', group: 'plan', label: t('nav.check'), tab: t('nav.tab.problems'), view: check, month: true },
  { path: 'fairness', group: 'plan', label: t('nav.fairness'), tab: t('nav.tab.fairness'),
    view: fairness, month: true, viewer: 'plan' },
  { path: 'ausgeben', group: 'output', label: t('nav.group.output'), tab: t('nav.group.output'),
    view: output, month: true },
  { path: 'monate', group: 'output', label: t('nav.months'), tab: t('nav.tab.months'), view: months },
  { path: 'person', group: 'people', label: t('nav.person'), tab: t('nav.tab.peopleList'),
    view: person, month: true, viewer: 'people' },
  { path: 'bereiche', group: 'people', label: t('nav.areaMatrix'), tab: t('nav.tab.areaMatrix'),
    view: areaMatrix, viewer: 'people' },
  { path: 'stammdaten', group: 'masterdata', label: t('nav.masterdata'),
    tab: t('nav.tab.masterdata'), view: masterdata },
  { path: 'regeln', group: 'settings', label: t('nav.rules'), tab: t('nav.tab.rules'), view: rules },
];
/** Old addresses (bookmarks, links of older versions) and where they lead now; plugins add their own (moved). */
const MOVED = { import: 'uebernehmen', sichern: 'fachleute/dateien' };
// planners: version and what is new after an update; in the desktop program also its updates
const SETTINGS_ROUTE = { path: 'einstellungen', group: 'settings', label: t('nav.settings'), tab: t('nav.tab.updates'), view: settings };
// planners: the plugins, switched on and off; a change shows the program anew with the plugin's pages or without
const EXTENSIONS_ROUTE = { path: 'erweiterungen', group: 'settings', label: t('nav.extensions'), tab: t('nav.tab.extensions'),
  view: extensionsView(PLUGINS, () => location.reload()) };
// planners: the parts for experts (views/experts.js); title, intro, guide section and month picker of the part shown
const EXPERTS_ROUTE = { path: 'fachleute', group: 'settings', label: t('nav.experts'), tab: t('nav.tab.experts'), view: experts,
  month: true, partOf: (params) => experts.expertPart(ctx, params) };
// the guide built into the program (every form, also for viewers); the documentation site is only a fallback
const GUIDE_ROUTE = { path: 'anleitung', group: 'guide', label: t('nav.guide'), view: guide };
// the change log built into the program, in every form, also for viewers
const CHANGELOG_ROUTE = { path: 'aenderungen', group: 'changelog', label: t('whatsNew.all'), view: changelog };
/** The intro under the title of each page, by path. */
const INTROS = { plan: t('help.page.plan'), funktionen: t('help.page.funktionen'), zeitachse: t('help.page.zeitachse'),
  pruefen: t('help.page.pruefen'), fairness: t('help.page.fairness'), eingaben: t('help.page.eingaben'), person: t('help.page.person'), bereiche: t('help.page.bereiche'),
  regeln: t('help.page.regeln'), stammdaten: t('help.page.stammdaten'), uebernehmen: t('help.page.uebernehmen'), monate: t('help.page.monate'),
  ausgeben: t('help.page.ausgeben'), fachleute: t('help.page.fachleute'), einstellungen: t('help.page.einstellungen'),
  erweiterungen: t('help.page.erweiterungen'), anleitung: t('help.page.anleitung'), aenderungen: t('help.page.aenderungen') };
const GROUPS = { data: t('nav.group.data'), plan: t('nav.group.plan'), output: t('nav.group.output'),
  people: t('nav.group.people'), masterdata: t('nav.group.masterdata'), settings: t('nav.group.settings') };

let desktop = false;
let frontEnd = 'window'; // desktop only: 'window' or 'browser' (GET /__shell/mode)
/** Link to the guide or one of its sections: its copy built into the program, readable without internet. */
const guideLink = (anchor = '') => ({ href: guideHref(true, anchor) });
const api = createApi({
  onUnauthorized: () => {
    // the desktop program has no login page: the request did not come through its window
    if (desktop) {
      stopView();
      showPage(t('desktop.unauthorized.title'), frontEnd === 'browser' ? t('desktop.unauthorized.restart') : t('desktop.unauthorized.text'));
    } else location.href = 'login.html';
  },
  onRestarting: (on) => {
    // desktop window: the backend restarts, requests are repeated meanwhile; not an error
    const status = document.getElementById('restart-status');
    if (status) status.hidden = !on;
    if (!on && ctx.month && !shown.isDirty?.()) render(); // load the data again from the restarted backend
  },
});

// desktop window: the shell saved a download and tells where (never fired in a browser)
window.addEventListener('dispofold-download', (e) => {
  const { name, folder } = e.detail ?? {};
  if (name) toast(t('desktop.download.saved', { name, folder: folder ?? '' }));
});
window.addEventListener('dispofold-download-failed', (e) => toast(downloadFailedText(e.detail), true));
const main = document.getElementById('main');
const monthInput = document.getElementById('month');
let cleanup = null;
// the pages see the area states as read and `restrictions` with them as rows, as the server plans (lib/area-states.js)
// (planners only: viewers get no restrictions and see the states only on Personen → Bereiche)
const datasetCache = createDatasetCache(() => api.dataset().then((d) => (ctx.canEdit ? withEffectiveRestrictions(d) : { ...d, exceptions: [] })));
let renderCount = 0;
let currentHash = location.hash;
const MONTH_RE = /^\d{4}-(0[1-9]|1[0-2])$/;

const ctx = {
  api,
  month: null,
  me: null,
  canEdit: false,
  /** Dataset, loaded once per view (see render) and again after an import or a change of master data. */
  dataset: () => datasetCache.get(),
  invalidateDataset: () => datasetCache.invalidate(),
  /** To another page. Nothing once the view was left: an answer that comes late does not take the page now shown away. */
  navigate(path) { if (this === shown) location.hash = `#/${path}`; },
  /**
   * Switches the planning month, e.g. to the month of freshly imported data. quiet: only on a page that does not
   * belong to a month, which then stays as it is (with what it shows, e.g. the result of an import); on a month page
   * nothing is switched and false returned (the page offers the switch itself).
   */
  setMonth: (month, { quiet = false } = {}) => setMonth(month, quiet),
  /**
   * Set by a view with unsaved changes; asked before leaving the view or changing the month. Each view sets its own
   * (render), so one that loads late does not touch that of the page opened meanwhile.
   */
  isDirty: null,
  /** For a view that takes away what is typed, e.g. by reading the page again; false once the view is left. */
  async mayLeave() { return await mayLeave() && this === shown; },
  /**
   * A question of the view (ask in lib/dom.js), closed when the page is really left. Once the view is left it is not
   * asked: null.
   */
  ask(question) { return this === shown ? ask(question, mayLeave) : null; },
  /**
   * The address of what the view shows now, without a page change (a new entry that got its id). Nothing once the view
   * was left: an answer that comes late leaves the address of the page now shown. While leaving is asked about after a
   * page change (Back), the address is already that of the page wanted: this one comes back with Abbrechen.
   */
  setAddress(path) {
    if (this !== shown) return;
    const wanted = location.hash !== currentHash;
    currentHash = `#/${path}`;
    if (!wanted) history.replaceState(null, '', currentHash);
  },
  /** Ends the current view (timers, listeners) before the page is replaced, e.g. for a restart. */
  stop: () => stopView(),
  /** Desktop only: 'window' or 'browser', see frontEnd. */
  frontEnd: 'window',
  /** The desktop program: no login, the planning values of the browser hold until they are reset. */
  desktop: false,
  /** The version of this program. */
  version,
  /** The front ends of the switched on plugins (lib/plugins.js). */
  plugins: [],
  /** Planners: the plugins with an import source that are switched off (offered on the empty start). */
  importSourcesOff: [],
};

/** The ctx of the view shown, with its isDirty. */
let shown = ctx;

function stopView() {
  renderCount++; // a view still loading is discarded
  if (cleanup) cleanup();
  cleanup = null;
  shown = ctx;
}

let leaving = null;
let pageChange = false; // a page change (a menu entry, Back) waits for the answer
/** true, or with unsaved changes the promise of the answer: one question for all that want to leave while it is open. */
function mayLeave() {
  // a view may name what would be lost
  const dirty = shown.isDirty?.();
  if (!dirty) return true;
  leaving ??= ask(typeof dirty === 'string' ? dirty : t('common.unsavedChanges')).then((yes) => {
    // OK to a page change: the view is left from here on, before anything else that waited for the answer goes on
    if (yes && pageChange) shown = ctx;
    return yes;
  }).finally(() => { leaving = null; });
  return leaving;
}

function defaultMonth(months) {
  const now = new Date();
  const next = addMonths(`${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`, 1);
  const stored = sessionStorage.getItem('month');
  if (MONTH_RE.test(stored ?? '')) return stored;
  if (months.some((m) => m.month === next) || months.length === 0) return next;
  return months.at(-1).month;
}

function parseHash() {
  const parts = location.hash.replace(/^#\/?/, '').split('/');
  // a plugin page: #/plugin/<id>/<page>/<params>
  let [path, ...rest] = parts[0] === 'plugin' ? [parts.slice(0, 3).join('/'), ...parts.slice(3)] : parts;
  // an old address: the page it moved to, under that page's address
  const moved = movedAddress(MOVED, [path, ...rest]);
  if (moved && ROUTES.some((r) => r.path === moved[0])) {
    [path, ...rest] = moved;
    history.replaceState(null, '', `#/${moved.join('/')}`);
  }
  const route = ROUTES.find((r) => r.path === path) ?? ROUTES.find((r) => r.path === 'plan');
  // an unknown or hidden page (e.g. Daten übernehmen for viewers) shows the Dienstplan under its own address
  if (route.path !== path && path) history.replaceState(null, '', `#/${route.path}`);
  const decode = (x) => { try { return decodeURIComponent(x); } catch { return x; } };
  return { route, params: rest.map(decode) };
}

let releaseAsked = 0;
/**
 * Server build, planners only (viewers are not told): what the server's own check found. Asked again on a page change
 * at most every 10 minutes, so an open session also learns of a release the server finds later; never on a timer, so
 * an idle page is not sent to the login page.
 */
function serverRelease() {
  if (desktop || !ctx.canEdit || Date.now() - releaseAsked < 600000) return;
  releaseAsked = Date.now();
  api.release().then((r) => showReleaseNotice(document.getElementById('banner'), r?.available, { current: r?.current }))
    .catch(() => {});
}

async function render() {
  serverRelease();
  const token = ++renderCount;
  const { route, params } = parseHash();
  // the guide section of the page: the header's "?" and the link in the intro open it
  const part = route.partOf?.(params);
  const section = part?.section ?? route.section ?? SECTIONS[route.path];
  document.getElementById('help-link').href = guideHref(true, section);
  for (const a of document.querySelectorAll('#nav a')) {
    if (a.dataset.group === route.group) a.setAttribute('aria-current', 'page');
    else a.removeAttribute('aria-current');
  }
  if (route.path === 'anleitung') document.getElementById('help-link').setAttribute('aria-current', 'page');
  else document.getElementById('help-link').removeAttribute('aria-current');
  document.querySelector('.month-picker').hidden = !(part?.month ?? route.month);
  currentHash = location.hash;
  const at = document.activeElement;
  if (main.contains(at) || at?.closest('.popover')) keyboardFrom = at.closest('.page-tabs, .page-views')?.classList[0] ?? 'page';
  if (cleanup) cleanup();
  cleanup = null;
  const own = Object.create(ctx);
  shown = own;
  datasetCache.invalidate(); // master data may have changed elsewhere since the last view
  main.replaceChildren(h('p.muted', {}, t('common.loading')));
  document.title = t('app.title', { page: part ? `${route.label}: ${part.label}` : route.label });
  try {
    const container = h('div', {});
    const result = await route.view.render(container, own, params);
    if (token !== renderCount) {
      // a newer navigation started while this view was loading
      if (typeof result === 'function') result();
      return;
    }
    // the short intro of the page under its title, again after a view draws itself anew
    // one person's page has its own intro, the list the general one
    const text = part?.intro ?? route.intro ?? (route.path === 'person' && params[0] && params[0] !== 'neu' ? t('help.page.personOne') : INTROS[route.path]);
    const intro = h('p.page-intro.muted', {}, text, section && [' ', h('a', guideLink(section), t('help.guideLink'))]);
    const placeIntro = () => {
      const title = container.querySelector('h1');
      if (title && title.nextElementSibling !== intro) title.after(intro);
    };
    placeIntro();
    new MutationObserver(placeIntro).observe(container, { childList: true });
    main.replaceChildren(...tabs(route), container);
    keyboardToPage();
    if (typeof result === 'function') cleanup = result;
  } catch (e) {
    if (token !== renderCount) return;
    main.replaceChildren(...tabs(route), h('h1', {}, route.label), h('p.alert.alert-error', { role: 'alert' }, e.message || String(e)));
    keyboardToPage();
  }
}

let keyboardFrom = null; // what had the keyboard on the page that goes: 'page-tabs', 'page-views' or the page itself
/**
 * A link or button of the old page goes with it and leaves the keyboard nowhere: it goes on at the same tab, which is
 * the current one now, or at the title of the new page. A view that puts it somewhere itself does so after this.
 */
function keyboardToPage() {
  const from = keyboardFrom;
  keyboardFrom = null;
  if (!from || document.activeElement !== document.body) return;
  const tab = main.querySelector(`.${from} a[aria-current="page"]`);
  const title = main.querySelector('h1');
  if (!tab && title) title.tabIndex = -1;
  (tab ?? title)?.focus({ preventScroll: true });
}

/** Tabs of the pages in the group of the route (none for a group of one page), then the views of its tab. */
function tabs(route) {
  const tabs = pageTabs(ROUTES, route);
  const views = pageViews(ROUTES, route);
  const elements = [];
  if (tabs.length) elements.push(h('nav.page-tabs', { 'aria-label': GROUPS[route.group] },
    tabs.map(({ route: r, current }) =>
      h('a', { href: r.href ?? `#/${r.path}`, 'aria-current': current ? 'page' : null }, r.tab ?? r.label))));
  // the views under the tab, with a visible label (the nav already has it as its accessible name)
  if (views.length) elements.push(h('nav.page-views', { 'aria-label': t('nav.views') },
    h('span.muted', { 'aria-hidden': 'true' }, t('nav.views')), views.map(({ route: r, current }) =>
      h('a', { href: `#/${r.path}`, 'aria-current': current ? 'page' : null }, r.viewLabel ?? r.tab ?? r.label))));
  return elements;
}

/** Month choices: a year back and forward around the selected month. */
function renderMonthOptions(center) {
  const months = Array.from({ length: 25 }, (_, i) => addMonths(center, i - 12));
  monthInput.replaceChildren(...months.map((m) => h('option', { value: m }, monthLabel(m))));
}

function setMonth(month, quiet = false) {
  const shown = parseHash();
  if (quiet && (shown.route.partOf?.(shown.params)?.month ?? shown.route.month)) return false;
  const stay = () => { monthInput.value = ctx.month ?? ''; };
  if (!MONTH_RE.test(month ?? '')) return stay();
  const may = quiet || !ctx.month || month === ctx.month || mayLeave();
  if (may !== true) {
    may.then((yes) => (yes ? showMonth(month) : stay()));
    return undefined;
  }
  return showMonth(month, quiet);
}

function showMonth(month, quiet = false) {
  ctx.month = month;
  renderMonthOptions(month);
  monthInput.value = month;
  sessionStorage.setItem('month', month);
  if (!quiet) render();
  return true;
}

async function start() {
  const me = await guarded(() => api.me());
  if (!me) return;
  ctx.me = me;
  ctx.canEdit = me.role === 'planner';
  // viewers get the plan, the people and the fairness overview only
  // the pages of the switched on plugins, each after the pages of its menu group (own groups at the end)
  const listed = (await api.extensions().catch(() => null)) ?? [];
  const enabled = new Set(listed.filter((x) => x.enabled).map((x) => x.id));
  if (ctx.canEdit) ROUTES.push(EXTENSIONS_ROUTE, EXPERTS_ROUTE);
  for (const r of pluginRoutes(PLUGINS, enabled, GROUPS, t)) {
    // after the page it names, else after the last page of its group but before Für Fachleute
    const after = r.after ? ROUTES.findIndex((x) => x.path === r.after && x.group === r.group) : -1;
    const last = after >= 0 ? after : ROUTES.findLastIndex((x) => x.group === r.group && x !== EXPERTS_ROUTE);
    if (last < 0) ROUTES.push(r);
    else ROUTES.splice(last + 1, 0, r);
  }
  for (const p of PLUGINS.filter((x) => enabled.has(x.id))) {
    for (const [from, to] of Object.entries(p.moved ?? {})) MOVED[pagePath(p.id, from)] = to;
  }
  EXTRA_PAGES.push(...helpPages(PLUGINS, enabled));
  ctx.plugins = PLUGINS.filter((p) => enabled.has(p.id));
  // the parts of Für Fachleute from the switched on extensions (views/experts.js); a clash of two leaves theirs out
  ({ sections: ctx.expertSections, problem: ctx.expertProblem } = extensionParts(PLUGINS, enabled,
    Object.fromEntries(listed.map((x) => [x.id, x.name ?? x.id]))));
  ctx.importSourcesOff = PLUGINS.filter((p) => p.importSource && listed.some((x) => x.id === p.id && !x.enabled));
  if (!ctx.canEdit) {
    const order = ['plan', 'people'];
    const rank = (g) => (order.includes(g) ? order.indexOf(g) : order.length);
    ROUTES.splice(0, ROUTES.length, ...ROUTES.filter((r) => r.viewer).map((r) => ({ ...r, group: r.viewer }))
      .sort((a, b) => rank(a.group) - rank(b.group)));
  }
  document.getElementById('user-name').textContent = me.username;
  document.getElementById('user-role').textContent = ctx.canEdit ? t('app.role.planner') : t('app.role.readonly');
  desktop = me.desktop === true;
  ctx.desktop = desktop;
  if (ctx.canEdit) {
    // Updates with the other settings, before Erweiterungen
    const settingsEnd = ROUTES.findLastIndex((r) => r.group === 'settings' && r !== EXTENSIONS_ROUTE && r !== EXPERTS_ROUTE);
    ROUTES.splice(settingsEnd + 1, 0, desktop ? SETTINGS_ROUTE
      : { ...SETTINGS_ROUTE, section: 'updates#was-ist-neu', intro: t('help.page.updates') });
  }
  let asked = Promise.resolve(); // the question of the desktop program about the update check, if any
  if (desktop) {
    frontEnd = await frontEndMode();
    ctx.frontEnd = frontEnd;
    if (!guide.opensOutside(ctx)) {
      // the program window opens no outside page: the address to copy instead of a link that does nothing
      const source = document.querySelector('.sidebar a.source-link[target="_blank"]');
      source.replaceWith(h('p.source-link.muted', { style: { margin: '1.5rem .5rem 0', padding: '.5rem .8rem', fontSize: '.85rem', overflowWrap: 'anywhere' } },
        `${source.textContent}: `, h('code', {}, source.href)));
    }
    const quitButton = document.getElementById('quit');
    quitButton.hidden = false;
    quitButton.addEventListener('click', quit);
    asked = updateSettings();
    asked.then(checkForUpdate);
  } else {
    const logout = document.getElementById('logout');
    logout.hidden = false;
    logout.addEventListener('click', async () => {
      // the planning values end with the login (also lib/login.js, for an expired session)
      resetValues(browserStorage());
      await logOut(api);
    });
  }
  const items = menuEntries(ROUTES).map((r) => h('li', {},
    h('a', { href: `#/${r.path}`, 'data-group': r.group }, GROUPS[r.group])));
  ROUTES.push(GUIDE_ROUTE, CHANGELOG_ROUTE);
  markStart(browserStorage(), version, desktop); // before the menu notice, which marks this browser as used
  document.getElementById('nav').replaceChildren(...items);
  // once, for a browser that knew the old menu (lib/menu-notice.js)
  try {
    const storage = localStorage;
    if (menuNotice(storage)) {
      const notice = document.getElementById('menu-notice');
      // readers have only Planen and Personen: their own short text
      notice.replaceChildren(h('span', {}, ctx.canEdit
        ? [t('menuNotice.text'), t('menuNotice.output'), t('menuNotice.masterdata')].join(' ') : t('menuNotice.viewer')),
        h('a', { href: guideHref(true, 'index') }, t('menuNotice.guide')),
        h('button.btn.btn-secondary.btn-small', { type: 'button', onclick: () => {
          dismissMenuNotice(storage);
          notice.hidden = true;
        } }, t('menuNotice.dismiss')));
      notice.hidden = false;
    }
  } catch { /* no storage */ }

  // Enter held down presses a button or link once: the keyboard stays on it, and each repeat would save, load or sort again
  document.addEventListener('keydown', (e) => { if (e.repeat && e.key === 'Enter' && e.target.closest('button, a, summary')) e.preventDefault(); });

  // the toast gives way to what has the keyboard, which moves with the focus, the scrolling and the size of the page
  for (const type of ['focusin', 'scroll', 'resize']) window.addEventListener(type, clearOfKeyboard, true);
  new ResizeObserver(clearOfKeyboard).observe(main);

  const months = (await guarded(() => api.months())) ?? [];
  monthInput.addEventListener('change', () => setMonth(monthInput.value));
  document.getElementById('month-prev').addEventListener('click', () => setMonth(addMonths(ctx.month, -1)));
  document.getElementById('month-next').addEventListener('click', () => setMonth(addMonths(ctx.month, 1)));
  window.addEventListener('hashchange', async () => {
    pageChange = true;
    const yes = await mayLeave();
    pageChange = false;
    if (yes) render();
    else history.replaceState(null, '', currentHash || '#/');
  });
  window.addEventListener('beforeunload', (e) => { if (shown.isDirty?.()) e.preventDefault(); });
  // closing the program window causes no beforeunload: the shell asks here (desktop-shell/src/close.rs)
  window.__dispofoldClose = mayLeave;
  // narrow windows: the menu is folded away behind a button and folds again after a choice; wide windows: the button
  // narrows the menu to a bar and back, and the choice is remembered
  const navToggle = document.getElementById('nav-toggle');
  const sidebar = document.querySelector('.sidebar');
  const narrow = matchMedia('(max-width: 720px)');
  let collapsed = false;
  try { collapsed = localStorage.getItem('nav-collapsed') === '1'; } catch { /* no storage */ }
  const sync = () => {
    sidebar.classList.toggle('collapsed', collapsed);
    navToggle.setAttribute('aria-expanded', String(narrow.matches ? sidebar.classList.contains('open') : !collapsed));
  };
  const fold = (open) => {
    sidebar.classList.toggle('open', open);
    sync();
  };
  navToggle.addEventListener('click', () => {
    if (narrow.matches) return fold(!sidebar.classList.contains('open'));
    collapsed = !collapsed;
    try { localStorage.setItem('nav-collapsed', collapsed ? '1' : '0'); } catch { /* no storage */ }
    return sync();
  });
  narrow.addEventListener('change', sync);
  sync();
  document.querySelector('.sidebar').addEventListener('click', (e) => { if (e.target.closest('a')) fold(false); });
  document.querySelector('.skip-link').addEventListener('click', (e) => {
    e.preventDefault();
    main.focus();
  });
  setMonth(defaultMonth(months));
  // switched off in the dialog over the Updates page: its switch follows
  if (ctx.canEdit) asked.then(() => showWhatsNew(browserStorage(), me.username, version, HIGHLIGHTS,
    () => { if (parseHash().route.view === settings) render(); }));
}

/** Desktop: ends the program after a confirmation and shows the end page in place. */
async function quit() {
  if (!await mayLeave() || !await ask(t('desktop.quit.confirm'))) return;
  try {
    await api.desktopQuit();
  } catch (e) {
    // no answer is expected when the program is already gone
    if (!quitHasEnded(e)) {
      toast(e.message, true);
      return;
    }
    // a lost answer does not say that the request arrived: the end page only when the program stops answering
    if (e.status !== 0 && await programStillRuns()) {
      toast(t('desktop.quit.notEnded'), true);
      return;
    }
  }
  stopView();
  // in the program window the shell closes the window; a browser tab stays open and is closed by the user
  if (frontEnd === 'browser') showPage(t('desktop.quit.ended'), t('desktop.quit.closeTab'));
  else showPage(t('desktop.quit.title'), null);
}

/**
 * Desktop: the update settings; without saved ones asks once whether to check for new versions ("Ja" sets the project's
 * releases API, "Nein" no source). Null: nothing to check.
 */
async function updateSettings() {
  let info = await api.desktopUpdate(false).catch(() => null);
  if (!info || info.flatpak || info.packageManager != null) return null; // updated by Flatpak or the package manager
  if (info.ask) {
    const answer = await askForChecks();
    if (answer === null) return null; // no answer: nothing saved, nothing checked
    const settings = { source: answer ? info.releases : '', checkOnStart: true };
    if (await guarded(() => api.desktopSettings(settings)) === undefined) return null;
    info = { ...info, ...settings };
    // the Updates page may have loaded behind the question: show the saved settings there (the modal question kept
    // anyone from editing the form meanwhile)
    if (parseHash().route === SETTINGS_ROUTE) render();
  }
  return info;
}

/**
 * Desktop: with a source and the check on start switched on, asks the source once. Nothing goes to the network before
 * the answer to the question above.
 */
async function checkForUpdate(info) {
  if (!info?.source || !info.checkOnStart) return;
  const found = await api.desktopUpdate(true).catch(() => null);
  showReleaseNotice(document.getElementById('banner'), found?.available, { current: found?.current,
    window: frontEnd !== 'browser', install: installUpdate });
}

/**
 * Desktop: "Jetzt installieren" in the notice; the same flow as in Einstellungen > Updates. A failure is thrown to
 * the release dialog, which shows it (a toast would sit behind the modal dialog).
 */
async function installUpdate() {
  if (!await mayLeave() || !await mayInstall(api)) return;
  await installAndRestart(() => api.desktopInstall(), stopView);
}

applyTexts();
initThemeToggle(document.querySelector('.theme-toggle'));
start();
