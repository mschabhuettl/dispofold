// Alle Änderungen: the change log of every version up to this one (CHANGELOG.md, built by scripts/build.mjs), readable
// without internet, for planners and viewers.
import { CHANGELOG_FILE } from '../lib/guide.js';
import { t } from '../lib/texts.js';
import { addressesAsText, builtInPage, opensOutside } from './guide.js';

export async function render(container, ctx) {
  const body = await builtInPage(CHANGELOG_FILE);
  if (!body) throw new Error(t('changelog.missing'));
  if (!opensOutside(ctx)) addressesAsText(body);
  container.append(body.querySelector('h1'), body);
}
