// The menu model (lib/nav.js) with made-up routes.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { OLD_GROUPS, menuEntries, tabRoute, pageTabs, pageViews } from '../src/lib/nav.js';

test('menu entries keep the first route of each group in route order', () => {
  const routes = [
    { path: 'b1', group: 'b' },
    { path: 'a1', group: 'a' },
    { path: 'b2', group: 'b' },
    { path: 'c1', group: 'c' },
    { path: 'a2', group: 'a' },
  ];
  assert.deepEqual(menuEntries(routes), [routes[0], routes[1], routes[3]]);
  assert.deepEqual(menuEntries([]), []);
});

test('a group with one page has no tabs', () => {
  const routes = [{ path: 'a1', group: 'a' }, { path: 'b1', group: 'b' }];
  assert.deepEqual(pageTabs(routes, routes[0]), []);
  assert.equal(tabRoute(routes, routes[0]), routes[0]);
});

test('tabs skip views and mark the tab of the current view', () => {
  const routes = [
    { path: 'a1', group: 'a' },
    { path: 'a2', group: 'a', tabOf: 'a1' },
    { path: 'b1', group: 'b' },
    { path: 'a3', group: 'a' },
  ];
  assert.equal(tabRoute(routes, routes[1]), routes[0]);
  assert.deepEqual(pageTabs(routes, routes[1]), [
    { route: routes[0], current: true },
    { route: routes[3], current: false },
  ]);
  assert.deepEqual(pageTabs(routes, routes[3]), [
    { route: routes[0], current: false },
    { route: routes[3], current: true },
  ]);
  assert.deepEqual(pageTabs(routes.slice(0, 3), routes[1]), []);
});

test('views list the tab first and its group views in order with the current route', () => {
  const routes = [
    { path: 'a2', group: 'a', tabOf: 'a1' },
    { path: 'b1', group: 'b', tabOf: 'a1' },
    { path: 'a1', group: 'a' },
    { path: 'a3', group: 'a', tabOf: 'a1' },
    { path: 'a4', group: 'a' },
  ];
  assert.deepEqual(pageViews(routes, routes[0]), [
    { route: routes[2], current: false },
    { route: routes[0], current: true },
    { route: routes[3], current: false },
  ]);
  assert.deepEqual(pageViews(routes, routes[2]), [
    { route: routes[2], current: true },
    { route: routes[0], current: false },
    { route: routes[3], current: false },
  ]);
  assert.deepEqual(pageViews(routes, routes[4]), []);
});

test('unknown tab paths and paths in another group are treated as no tabOf', () => {
  const routes = [
    { path: 'a1', group: 'a', tabOf: 'missing' },
    { path: 'a2', group: 'a', tabOf: 'b1' },
    { path: 'b1', group: 'b' },
  ];
  for (const route of routes.slice(0, 2)) {
    assert.equal(tabRoute(routes, route), route);
    assert.deepEqual(pageViews(routes, route), []);
  }
  assert.deepEqual(pageTabs(routes, routes[0]), [
    { route: routes[0], current: true },
    { route: routes[1], current: false },
  ]);
});

test('old menu groups point to plan', () => {
  assert.deepEqual(OLD_GROUPS, { inputs: 'plan', check: 'plan', fairness: 'plan', guide: 'settings' });
});

test('an old address leads to the page it moved to and keeps what follows it', async () => {
  const { movedAddress } = await import('../src/lib/nav.js');
  const moved = { sichern: 'fachleute/dateien', import: 'uebernehmen' };
  assert.deepEqual(movedAddress(moved, ['sichern', 'korrekturen']), ['fachleute', 'dateien', 'korrekturen']);
  assert.deepEqual(movedAddress(moved, ['sichern']), ['fachleute', 'dateien']);
  assert.deepEqual(movedAddress(moved, ['import']), ['uebernehmen']);
  assert.equal(movedAddress(moved, ['plan', 'x']), null, 'not moved');
});
