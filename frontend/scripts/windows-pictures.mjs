// Draws the pictures of the first start on Windows for the quick start (docs/screenshots/windows-*.png): the browser
// warning for a download, Microsoft Defender SmartScreen, the "Zulassen" box of a ZIP file and the checksum in PowerShell.
// They are drawings of those windows (no Windows machine is used, and no text of the program is in them); the guide
// says so. The file name shows "…" instead of a version, so the pictures stay right in every release.
//   node scripts/windows-pictures.mjs ../docs/screenshots     (Chromium via `npx playwright install chromium`)
import { mkdirSync } from 'node:fs';
import { resolve } from 'node:path';
import { launchBrowser } from './browser.mjs';

const out = resolve(process.argv[2] ?? '../docs/screenshots');
mkdirSync(out, { recursive: true });
const FILE = 'Dispofold-…-windows-setup.exe';
const ZIP = 'Dispofold-…-windows-portable.zip';

const css = `
  * { box-sizing: border-box; }
  body { margin: 0; padding: 24px; background: #dfe6eb; font: 15px/1.35 "Noto Sans", "DejaVu Sans", sans-serif; color: #1b1b1b; width: max-content; }
  .row { display: flex; gap: 28px; align-items: flex-start; }
  .cap { font-size: 13px; color: #4a5963; margin: 0 0 6px; }
  .mark { position: absolute; width: 26px; height: 26px; border-radius: 50%; background: #c0261b; color: #fff; font-weight: 700; font-size: 15px;
    display: grid; place-items: center; box-shadow: 0 0 0 2px #fff; }
  .rel { position: relative; }
  .win { background: #fff; border: 1px solid #8a8a8a; box-shadow: 0 8px 24px rgba(0,0,0,.25); }
  .btn { display: inline-block; padding: 6px 18px; border: 1px solid #8a8a8a; background: #e1e1e1; font-size: 14px; }
  .btn.def { background: #0067c0; color: #fff; border-color: #0067c0; }
  .ss { width: 560px; background: #0b57a4; color: #fff; padding: 0; }
  .ss h1 { font-size: 22px; font-weight: 600; margin: 0 0 14px; }
  .ss .body { padding: 28px 30px 20px; }
  .ss .foot { padding: 14px 30px 22px; text-align: right; }
  .ss .btn { background: #0b57a4; color: #fff; border: 1px solid #fff; margin-left: 10px; }
  .ss a { color: #fff; text-decoration: underline; }
  .ss dl { margin: 14px 0 0; display: grid; grid-template-columns: 110px 1fr; gap: 6px 10px; }
  .ss dt { opacity: .85; } .ss dd { margin: 0; font-weight: 600; }
  .bubble { width: 430px; padding: 16px 18px; }
  .bubble .t { font-weight: 600; margin-bottom: 4px; } .bubble .s { color: #4a5963; font-size: 13px; margin-bottom: 12px; }
  .menu { width: 250px; padding: 4px 0; } .menu div { padding: 7px 18px; }
  .props { width: 400px; } .props .title { padding: 8px 12px; background: #f3f3f3; border-bottom: 1px solid #ccc; }
  .props .tabs { padding: 8px 12px 0; display: flex; gap: 2px; } .props .tabs span { padding: 4px 10px; border: 1px solid #bbb; border-bottom: 0; background: #f0f0f0; font-size: 13px; }
  .props .tabs .on { background: #fff; } .props .pane { padding: 14px 16px; border-top: 1px solid #bbb; font-size: 14px; }
  .props .sec { border-top: 1px solid #ddd; margin-top: 14px; padding-top: 12px; display: grid; grid-template-columns: 70px 1fr; gap: 6px; }
  .ps { width: 760px; background: #012456; color: #eee; font: 14px/1.5 "DejaVu Sans Mono", monospace; padding: 14px 18px; }
  .ps .y { color: #f0e68c; } .ps .hl { background: #fff3; padding: 0 3px; }
`;

const page = (body, width) => `<!doctype html><meta charset="utf-8"><style>${css}</style><body style="width:${width}px">${body}`;
const mark = (n, x, y) => `<div class="mark" style="left:${x}px;top:${y}px">${n}</div>`;

const pictures = {
  'windows-download-warnung': { width: 1000, html: `
    <div class="row">
      <div><p class="cap">Microsoft Edge</p><div class="rel"><div class="win bubble">
        <div class="t">${FILE}</div><div class="s">Die Datei wird nicht häufig heruntergeladen.</div>
        <span class="btn def">Löschen</span> <span class="btn">Beibehalten</span>
      </div>${mark(1, 300, 74)}</div>
      <div class="win menu rel" style="margin-top:6px"><div>Beibehalten</div><div style="background:#e5f1fb">Trotzdem beibehalten</div><div>Mehr erfahren</div>${mark(2, 220, 38)}</div></div>
      <div><p class="cap">Google Chrome</p><div class="rel"><div class="win bubble">
        <div class="t">${FILE}</div><div class="s">Die Datei wird nicht häufig heruntergeladen.</div>
        <span class="btn">Verwerfen</span> <span class="btn def">Behalten</span>
      </div>${mark(1, 332, 74)}</div></div>
    </div>` },
  'windows-smartscreen-1': { width: 640, html: `
    <div class="rel"><div class="win ss"><div class="body"><h1>Der Computer wurde durch Windows geschützt</h1>
      <div>Von Microsoft Defender SmartScreen wurde der Start einer unbekannten App verhindert. Die Ausführung dieser App stellt unter Umständen ein Risiko für den PC dar.</div>
      <p style="margin:14px 0 0"><a>Weitere Informationen</a></p></div>
      <div class="foot"><span class="btn">Nicht ausführen</span></div></div>${mark(1, 24, 168)}</div>` },
  'windows-smartscreen-2': { width: 640, html: `
    <div class="rel"><div class="win ss"><div class="body"><h1>Der Computer wurde durch Windows geschützt</h1>
      <div>Von Microsoft Defender SmartScreen wurde der Start einer unbekannten App verhindert. Die Ausführung dieser App stellt unter Umständen ein Risiko für den PC dar.</div>
      <dl><dt>App:</dt><dd>${FILE}</dd><dt>Herausgeber:</dt><dd>Unbekannter Herausgeber</dd></dl></div>
      <div class="foot"><span class="btn">Trotzdem ausführen</span><span class="btn">Nicht ausführen</span></div></div>${mark(2, 372, 290)}</div>` },
  'windows-zip-zulassen': { width: 470, html: `
    <div class="rel"><div class="win props"><div class="title">Eigenschaften von ${ZIP}</div>
      <div class="tabs"><span class="on">Allgemein</span><span>Sicherheit</span><span>Details</span></div>
      <div class="pane"><div>Dateityp: ZIP-Archiv<br>Größe: …</div>
        <div class="sec"><div>Sicherheit:</div><div>Die Datei stammt von einem anderen Computer und wurde möglicherweise aus Sicherheitsgründen blockiert.
          <div style="margin-top:8px">☑ <b>Zulassen</b></div></div></div>
        <div style="text-align:right;margin-top:16px"><span class="btn">OK</span> <span class="btn">Abbrechen</span></div></div></div>
      ${mark(1, 96, 236)}${mark(2, 206, 276)}</div>` },
  'windows-pruefsumme': { width: 820, html: `
    <div class="rel"><div class="ps">
      <div>PS C:\\Users\\Name\\Downloads&gt; <span class="y">Get-FileHash</span> -Algorithm SHA256 .\\${FILE}</div><br>
      <div>Algorithm       Hash</div><div>---------       ----</div>
      <div>SHA256          <span class="hl">9F3A7C51D0E48B26A1C94E7D3B8052F6C1AE9047DB35F82E6A70C4D91B3E58A2</span> …</div></div>${mark(1, 66, 108)}
      <div style="margin-top:10px;font-size:14px;color:#4a5963">Beispiel mit erfundenem Wert: Die Zeichen müssen mit der Zeile der Datei in <b>dispofold-…-windows-SHA256SUMS.txt</b> übereinstimmen.</div></div>` },
};

const browser = await launchBrowser();
try {
  const context = await browser.newContext({ locale: 'de-DE', deviceScaleFactor: 1 });
  for (const [name, { html, width }] of Object.entries(pictures)) {
    const page_ = await context.newPage();
    await page_.setViewportSize({ width, height: 400 });
    await page_.setContent(page(html, width - 48));
    await page_.locator('body').screenshot({ path: `${out}/${name}.png` });
    await page_.close();
    console.log('wrote', name);
  }
} finally {
  await browser.close();
}
