// The two READMEs (README.md, the start page of the repository and of the documentation site, and the English short
// version README.en.md) against the repository, without network: every relative link and image names a file, every
// anchor a heading; the install table names only ways of the release check (docs/release.md); the quick start stays
// short.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..', '..');
const read = (file) => readFileSync(join(root, file), 'utf8');
const READMES = ['README.md', 'README.en.md'];

/** The anchor of a heading as GitHub and the documentation site make it (umlauts kept). */
const slug = (heading) => heading.trim().toLowerCase().replace(/[^\p{L}\p{N}\s_-]/gu, '').replace(/\s/g, '-');
const anchors = (markdown) => new Set([...markdown.replace(/```[\s\S]*?```/g, '').matchAll(/^#{1,6} (.+)$/gm)]
  .map(([, h]) => slug(h)));
/** The section under a level 2 heading, up to the next one. */
const section = (markdown, heading) => markdown.split(/^## /m).find((s) => s.startsWith(`${heading}\n`)) ?? '';

for (const file of READMES) {
  test(`${file}: every relative link and image names a file of the repository, every anchor a heading`, () => {
    assert.ok(existsSync(join(root, file)), `${file} is missing`);
    const markdown = read(file);
    const broken = [];
    for (const [, target] of markdown.replace(/```[\s\S]*?```/g, '').matchAll(/\]\(([^)\s]+)\)/g)) {
      if (/^(https?:|mailto:)/.test(target)) continue;
      const [path, anchor] = target.split('#');
      if (path && !existsSync(join(root, decodeURIComponent(path)))) broken.push(`${target}: no such file`);
      else if (anchor !== undefined && (!path || path.endsWith('.md'))
        && !anchors(path ? read(decodeURIComponent(path)) : markdown).has(decodeURIComponent(anchor))) broken.push(`${target}: no such heading`);
    }
    assert.deepEqual(broken, []);
  });
}

test('the two READMEs lead to each other in their first lines', () => {
  assert.match(read('README.md').split('\n').slice(0, 12).join('\n'), /\]\(README\.en\.md\)/);
  assert.match(read('README.en.md').split('\n').slice(0, 12).join('\n'), /\]\(README\.md\)/);
});

// a way of getting the program is only named once the release check tests it
const WAYS = { winget: /winget/i, 'Microsoft Store': /Store/, Chocolatey: /Chocolatey|choco /, Scoop: /Scoop/, Flatpak: /Flatpak/,
  Snap: /\bSnap\b|snap install/, AppImage: /AppImage/, Homebrew: /Homebrew|brew install/, Nix: /\bNix\b|nix run|nix profile/,
  AUR: /AUR/, deb: /\.deb\b/, rpm: /\.rpm\b/, dmg: /\bdmg\b/, Docker: /Docker/ };
for (const [file, heading] of [['README.md', 'Installieren'], ['README.en.md', 'Install']]) {
  test(`${file}: the install table names only ways of the release check`, () => {
    const install = section(read(file), heading);
    assert.ok(install.includes('|'), `${file} has no table under "## ${heading}"`);
    const release = read('docs/release.md');
    const untested = Object.entries(WAYS).filter(([, re]) => re.test(install) && !re.test(release)).map(([way]) => way);
    assert.deepEqual(untested, []);
  });
}

for (const [file, heading] of [['README.md', 'Schnellstart'], ['README.en.md', 'Quick start']]) {
  test(`${file}: the quick start has at most six lines of commands`, () => {
    const blocks = [...section(read(file), heading).matchAll(/```\w*\n([\s\S]*?)```/g)];
    assert.ok(blocks.length, `${file} has no commands under "## ${heading}"`);
    const lines = blocks.flatMap(([, body]) => body.split('\n').filter((l) => l.trim()));
    assert.ok(lines.length <= 6, `${lines.length} lines`);
  });
}

test('the READMEs have no emoji in their headings and no long dashes', () => {
  for (const file of READMES) {
    const markdown = read(file);
    assert.deepEqual([...markdown.matchAll(/^#+ .*\p{Extended_Pictographic}.*$/gmu)].map(([h]) => h), [], file);
    assert.ok(!markdown.includes('—'), `${file} has a long dash`);
  }
});
