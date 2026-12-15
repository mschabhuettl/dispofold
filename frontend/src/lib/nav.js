// The menu and the tabs above a page (main.js): one menu entry per group, the pages of a group as tabs, and pages
// that are views of another page's tab (tabOf) as a switch under that tab.
/** Earlier menu groups and the group that now holds their pages (the guide is the question mark in the header now). */
export const OLD_GROUPS = { inputs: 'plan', check: 'plan', fairness: 'plan', guide: 'settings' };

/** Returns the first route of each group in route order. */
export function menuEntries(routes) {
  const groups = new Set();
  return routes.filter((route) => {
    if (groups.has(route.group)) return false;
    groups.add(route.group);
    return true;
  });
}

/** Returns the route whose tab shows this route. */
export function tabRoute(routes, route) {
  return routes.find((entry) => entry.group === route.group && entry.path === route.tabOf) ?? route;
}

/** Returns the group's tabs with the current tab marked, unless fewer than two exist. */
export function pageTabs(routes, route) {
  const current = tabRoute(routes, route);
  const tabs = routes.filter((entry) => entry.group === route.group && tabRoute(routes, entry) === entry);
  return tabs.length < 2 ? [] : tabs.map((entry) => ({ route: entry, current: entry === current }));
}

/** Returns the tab and its views with the current route marked, unless fewer than two exist. */
export function pageViews(routes, route) {
  const tab = tabRoute(routes, route);
  const views = [tab, ...routes.filter((entry) => entry.group === tab.group && entry.tabOf === tab.path)];
  return views.length < 2 ? [] : views.map((entry) => ({ route: entry, current: entry === route }));
}

/** The parts of an old address ([path, ...rest]) under the address its page moved to (moved: { path: 'new/path' }), the
 * rest kept (#/sichern/korrekturen leads to the same part of the new page); null when the page did not move. */
export function movedAddress(moved, [path, ...rest]) {
  return Object.hasOwn(moved, path) ? [...moved[path].split('/'), ...rest] : null;
}
