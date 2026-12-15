// Check of the guide (docs/anleitung) against the user interface texts: every menu path written "A > B" or "A → B"
// names current groups (no former groups), tabs and sections, and every term in bold that is no run-in heading
// (ending in ":") or question is a text of the interface (lib/texts.js, the extensions' texts) or listed below as a word of the
// guide itself; a term in bold after "Reiter" is a tab. A renamed button, tab or setting then fails here until the
// guide follows. Other documents that lead through the menu (README.md, docs/vorfuehren.md, docs/datenformat.md) are
// checked for menu paths and former menu names only: their other words in bold are no texts of the interface.
//   node scripts/check-guide.mjs [folder of the guide]
import { readFileSync, readdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..', '..');
const guide = process.argv[2] ?? join(root, 'docs', 'anleitung');

const texts = [];
const tabs = new Set(); // the names of the tabs: "Reiter **X**" names one of them, not a menu group of the same name
for (const file of [join(root, 'frontend', 'src', 'lib', 'texts.js'),
  ...readdirSync(join(root, 'plugins')).map((p) => join(root, 'plugins', p, 'frontend', 'texts.js'))]) {
  let module;
  try {
    module = await import(pathToFileURL(file));
  } catch {
    continue;
  }
  // labels only: help texts, rule descriptions, hits and messages name things in passing, and an old word in one of
  // them would let a renamed button pass
  // them would let a renamed button pass; a short one is a label too (a link text such as "Mehr dazu in der Anleitung")
  Object.entries(module.TEXTS).filter(([key]) => key.startsWith('nav.tab.')).forEach(([, text]) => tabs.add(text));
  texts.push(...Object.entries(module.TEXTS).filter(([key, text]) => String(text).split(/\s+/).length <= 5
    || !/^(help|hit|error)\.|\.(description|intro\w*|help\w*)$/.test(key)).map(([, text]) => text));
}
/** A text as the interface shows it, without placeholders, plural forms and quotes. */
const plain = (s) => String(s).replace(/\{[^}]*\}/g, ' ').replace(/[„“"]/g, '').replace(/\s+/g, ' ').trim();
const ui = texts.map(plain);
/** A text with placeholders as a pattern that a term with the values filled in matches. */
const escape = (s) => s.replace(/[.*+?^$()|[\]\\]/g, '\\$&');
// only texts with enough of their own words: "{a} {b}" would match anything; a value is at most a few words
const patterns = texts.filter((s) => /\{[^}]*\}/.test(s) && plain(s).replace(/[^A-Za-zÄÖÜäöüß]/g, '').length >= 6).map((s) =>
  new RegExp(`^${String(s).replace(/[„“"]/g, '').split(/\{[^}]*\}/).map((part) => escape(part.replace(/\s+/g, ' '))).join('[^ ]+(?: [^ ]+){0,2}?')}$`));
const inUi = (term) => ui.some((text) => text.includes(term)) || patterns.some((re) => re.test(term));
const exact = new Set(ui);

/** Words in bold that are the guide's own: run-in headings such as "Wann ändern", keys, glossary terms, words of the
 * operating system; a new one goes here on purpose. */
const GUIDE_WORDS = new Set(JSON.parse(readFileSync(join(dirname(fileURLToPath(import.meta.url)), 'guide-words.json'), 'utf8')));

/** Menu entries of earlier versions, which are no menu entry now ("Daten übernehmen" and "Ausgeben" took their place). */
const FORMER_MENU = new Set(['Daten', 'Ausgabe']);
const OTHERS = ['README.md', join('docs', 'vorfuehren.md'), join('docs', 'datenformat.md')].map((f) => join(root, f));

const problems = [];
let paths = 0;
let terms = 0;
for (const [file, all] of [...readdirSync(guide).filter((f) => f.endsWith('.md')).map((f) => [join(guide, f), true]),
  ...(process.argv[2] ? [] : OTHERS.map((f) => [f, false]))]) {
  const name = all ? file.slice(guide.length + 1) : file.slice(root.length + 1);
  // paragraph by paragraph: a term in bold may run over a line break
  const lines = readFileSync(file, 'utf8').split('\n');
  const paragraphs = [];
  lines.forEach((text, i) => {
    if (!text.trim() || /^\s*(#|\||[-*] |\d+\. )/.test(text) || !paragraphs.length) paragraphs.push({ line: i + 1, text });
    else paragraphs[paragraphs.length - 1].text += ` ${text.trim()}`;
  });
  paragraphs.forEach(({ line: start, text: line }) => {
    const where = `${name}:${start}`;
    // a menu path starts at a menu group; each further step is a tab or a section: one word or a text of the interface
    // of several (Für Fachleute); the last step ends where the words stop being one
    for (const [group] of line.replace(/\*\*/g, '').matchAll(/(?<![\wäöüßÄÖÜ-]| > | → )(?:Dienstplan|Eingaben|Prüfen|Daten)(?= > | → )/g)) {
      problems.push(`${where}: menu path starts with former group "${group}"`);
    }
    for (const [path] of line.replace(/\*\*/g, '').matchAll(/(?:Daten übernehmen|Planen|Ausgeben|Personen|Stammdaten|Einstellungen)(?:(?: > | → )[A-ZÄÖÜ][\wäöüßÄÖÜ-]*(?: [A-ZÄÖÜ][\wäöüßÄÖÜ-]*)*)+/g)) {
      paths++;
      const parts = path.split(/ > | → /).map((p) => p.trim());
      parts.forEach((part, i) => {
        const words = part.split(' ');
        const known = i < parts.length - 1 ? exact.has(part) : words.some((_, n) => exact.has(words.slice(0, n + 1).join(' ')));
        if (!known) problems.push(`${where}: menu path "${path}": "${part}" is no text of the interface`);
      });
    }
    for (const [, bold] of line.matchAll(/\*\*([^*]+)\*\*/g)) {
      if (FORMER_MENU.has(bold.trim())) problems.push(`${where}: **${bold}** is a menu entry of an earlier version`);
    }
    if (!all) return;
    for (const [, tab] of line.replace(/\[([^\]]*)\]\([^)]*\)/g, '$1').matchAll(/Reitern?:? \*\*([^*]+)\*\*/g)) {
      if (!tabs.has(tab)) problems.push(`${where}: tab **${tab}** is no tab of the interface`);
    }
    for (const [, bold] of line.replace(/\[([^\]]*)\]\([^)]*\)/g, '$1').matchAll(/\*\*([^*]+)\*\*/g)) {
      // run-in headings end in ".", "?" or ":"; one of at most three words before ":" is mostly a field name and is
      // checked; a trailing comma belongs to the sentence
      if (/[.?]\s*$/.test(bold) || / > | → /.test(bold)) continue;
      if (/:\s*$/.test(bold) && bold.trim().split(/\s+/).length > 3) continue;
      const term = plain(bold).replace(/[,:]$/, '');
      if (!term || !/[A-Za-zÄÖÜäöü]/.test(term)) continue;
      terms++;
      if (!inUi(term) && !GUIDE_WORDS.has(term)) problems.push(`${where}: **${term}** is no text of the interface`);
    }
  });
}
for (const p of problems) console.log(`FAIL ${p}`);
console.log(`${problems.length ? 'FAIL' : 'ok  '} guide: ${paths} menu paths and ${terms} terms in bold checked, ${problems.length} not found`);
process.exit(problems.length ? 1 : 0);
