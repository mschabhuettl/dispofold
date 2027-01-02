// Einstellungen → Updates. Everywhere: the version and whether to show what is new after an update. In the desktop
// program also edition and data folder; update source, check on start, check now, install, update from a file.
import { installAndRestart, mayInstall } from '../lib/desktop.js';
import { append, ask, guarded, h, keyboardBack } from '../lib/dom.js';
import { updateProblem } from '../lib/codes.js';
import { info as help } from '../lib/info.js';
import { browserStorage } from '../lib/planning-values.js';
import { t } from '../lib/texts.js';
import { setShown, shown } from '../lib/whats-new.js';

const EDITIONS = {
  installer: () => t('settings.edition.installer'),
  portable: () => t('settings.edition.portable'),
  store: () => t('settings.edition.store'),
  packageManager: () => t('settings.edition.packageManager'),
  flatpak: () => t('settings.edition.flatpak'),
  appimage: () => t('settings.edition.appimage'),
};

// which edition runs and where its data are (two editions side by side keep their data apart)
function installation(desktop) {
  const edition = EDITIONS[desktop.edition]?.() ?? desktop.edition;
  return h('section.section', { 'aria-labelledby': 'h-installation' },
    h('h2', { id: 'h-installation' }, t('settings.installation')),
    h('p', {}, t('settings.edition', { edition })),
    h('p', {}, t('settings.dataDir'), ' ', h('code', { id: 'data-dir' }, desktop.dataDir)));
}

// what is new after an update: the switch of its dialog (stored at once, in this browser) and the full list
function whatsNew(ctx) {
  const user = ctx.me.username;
  const box = h('input', { id: 'whats-new', type: 'checkbox', checked: shown(browserStorage(), user),
    onchange: () => setShown(browserStorage(), user, box.checked) });
  return h('section.section', { 'aria-labelledby': 'h-whats-new' }, h('h2', { id: 'h-whats-new' }, t('whatsNew.title')),
    h('div.with-info', {}, h('label.check', {}, box, t('whatsNew.setting')), help(t('help.field.whatsNew'), t('whatsNew.setting'))),
    h('p', {}, h('a', { href: '#/aenderungen' }, t('whatsNew.all'))));
}

export async function render(root, ctx) {
  const { api } = ctx;
  if (!ctx.desktop) {
    root.append(h('h1', {}, t('settings.title')),
      h('div.settings', {},
        h('section.section', { 'aria-labelledby': 'h-update' }, h('h2', { id: 'h-update' }, t('settings.updates')),
          h('p', {}, t('settings.current', { version: ctx.version }))),
        whatsNew(ctx)));
    return;
  }
  const desktop = await api.desktopInfo();
  let info = await api.desktopUpdate(false);
  if (info.flatpak || info.packageManager != null) {
    // Flatpak or the package manager brings the updates: no source, no check, no file
    const command = info.flatpak ? 'flatpak update io.github.mschabhuettl.Dispofold' : info.packageManager;
    root.append(h('h1', {}, t('settings.title')),
      h('div.settings', {},
        h('section.section', { 'aria-labelledby': 'h-update' }, h('h2', { id: 'h-update' }, t('settings.updates')),
          h('p', {}, t('settings.current', { version: info.current ?? '?' })),
          h('p', {}, info.flatpak ? t('settings.flatpak') : t('settings.packageManager')),
          command && !info.flatpak ? h('p', {}, t('settings.packageManager.command')) : null,
          command ? h('pre', {}, command) : null),
        whatsNew(ctx),
        installation(desktop)));
    return;
  }
  let checked = false; // "Kein Update verfügbar" only after a search (check=false never asks the source)

  const source = h('input', { id: 'update-source', type: 'text', value: info.source ?? '', spellcheck: 'false',
    placeholder: t('settings.source.placeholder') });
  const checkOnStart = h('input', { id: 'update-on-start', type: 'checkbox', checked: Boolean(info.checkOnStart) });
  const status = h('div', { 'aria-live': 'polite' });
  const file = h('input', { id: 'update-file', type: 'file', accept: '.zip,application/zip' });

  const button = (label, fn, cls = 'btn-secondary') => {
    const b = h(`button.btn.${cls}`, { type: 'button' }, label);
    b.addEventListener('click', async () => {
      const back = keyboardBack(b);
      b.disabled = true;
      try { await fn(); } finally {
        b.disabled = false;
        back();
      }
    });
    return b;
  };

  async function install(action) {
    if (!await ctx.mayLeave() || !await mayInstall(api, (q) => ctx.ask(q))) return;
    await guarded(() => installAndRestart(action, () => ctx.stop()));
  }

  function drawStatus() {
    const a = info.available;
    const problem = updateProblem(info);
    status.replaceChildren();
    append(status, [
      h('p', {}, t('settings.current', { version: info.current ?? '?' })),
      problem && (problem.fault ? h('p.alert.alert-error', { role: 'alert' }, t('settings.error', { error: problem.text }))
        : h('p.muted', {}, problem.text)),
      a ? h('div.alert', {},
        h('strong', {}, t('settings.available', { version: a.version })),
        a.notes && h('pre', {}, a.notes),
        h('p.release-install-what', {}, t('release.installWhat')),
        h('div.row', { style: { marginTop: '.6rem', marginBottom: 0 } },
          button(t('settings.install'), () => install(() => api.desktopInstall()), 'btn-primary')))
        : checked && !problem && h('p.muted', {}, t('settings.none')),
    ]);
  }

  root.append(h('h1', {}, t('settings.title')),
    h('div.settings', {},
      h('section.section', { 'aria-labelledby': 'h-update' }, h('h2', { id: 'h-update' }, t('settings.updates')),
        status,
        h('div.field', {}, h('label', { for: 'update-source' }, t('settings.source')), source,
          h('span.muted', {}, t('settings.source.help', { url: info.releases ?? '' }))),
        h('div.with-info', {}, h('label.check', {}, checkOnStart, t('settings.checkOnStart')),
          help(t('help.field.settings.checkOnStart'), t('settings.checkOnStart'))),
        h('div.row', {},
          button(t('common.save'), async () => {
            const body = { source: source.value.trim(), checkOnStart: checkOnStart.checked };
            const res = await guarded(() => api.desktopSettings(body), t('settings.saved'));
            if (res !== undefined) Object.assign(info, body);
          }, 'btn-primary'),
          button(t('settings.checkNow'), async () => {
            const res = await guarded(() => api.desktopUpdate(true));
            if (res) {
              info = res;
              checked = true;
              drawStatus();
            }
          }))),
      h('section.section', { 'aria-labelledby': 'h-file' }, h('h2', { id: 'h-file' }, t('settings.file')),
        h('p.muted', {}, t('settings.file.help')),
        h('div.field', {}, h('label', { for: 'update-file' }, t('settings.file.label')), file),
        button(t('settings.file.install'), async () => {
          const f = file.files[0];
          if (!f) return guarded(() => Promise.reject(new Error(t('settings.file.missing'))));
          if (!await ask(t('settings.file.confirm', { name: f.name }))) return undefined;
          return install(() => api.desktopUploadUpdate(f));
        })),
      whatsNew(ctx),
      installation(desktop)));
  drawStatus();
}
