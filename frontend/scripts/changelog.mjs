// CHANGELOG.md as an HTML fragment for the page Alle Änderungen (views/changelog.js), built by build.mjs. HTML in the
// text stays text. Links into the guide become routes of the program, links to other documents go to the documentation
// site or the repository; an old entry may name a heading that is gone, the guide then opens at the top of the page.
import { Marked } from 'marked';
import { SITE, guideHref } from '../src/lib/guide.js';

const REPOSITORY = 'https://github.com/mschabhuettl/dispofold/blob/main/';
const escape = (s) => s.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);

function target(href, pageIds) {
  if (/^https?:\/\//.test(href)) return href;
  const [, folder = '', name, anchor = ''] = /^((?:[a-z0-9-]+\/)*)([A-Za-z0-9_-]+)\.md(?:#(.*))?$/.exec(href) ?? [];
  if (!name) throw new Error(`CHANGELOG.md links to ${href}, which the program cannot show`);
  const plugin = /^plugins\/([a-z0-9]+)\/docs\/$/.exec(folder)?.[1];
  const page = folder === 'docs/anleitung/' ? name : plugin ? `plugin-${plugin}-${name}` : null;
  if (pageIds.includes(page)) return guideHref(true, `${page}${anchor && `#${anchor}`}`);
  if (folder === 'docs/') return `${SITE}${name}/${anchor && `#${anchor}`}`;
  return `${REPOSITORY}${href}`;
}

/** The HTML of the change log; pageIds: the pages of the guide built into the program. */
export function renderChangelog(markdown, pageIds) {
  return new Marked({
    walkTokens(token) {
      if (token.type === 'image') throw new Error(`CHANGELOG.md shows ${token.href}: no images here`);
      if (token.type === 'link') token.href = target(token.href, pageIds);
    },
    renderer: {
      html: ({ text }) => escape(text),
      link({ href, tokens }) {
        const outside = href.startsWith('#') ? '' : ' target="_blank" rel="noopener"';
        return `<a href="${escape(href)}"${outside}>${this.parser.parseInline(tokens)}</a>`;
      },
    },
  }).parse(markdown);
}
