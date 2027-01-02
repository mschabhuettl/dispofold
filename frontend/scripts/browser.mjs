// Shared Playwright launch for the check scripts and screenshots.mjs: the full Chromium (channel 'chromium', not the
// headless shell, which has only English UI strings) with --lang and LANG/LANGUAGE renders native date fields and
// file pickers in German. `npx playwright install chromium` provides both builds.
import { chromium } from 'playwright';

/** args: further arguments of Chromium. */
export async function launchBrowser(args = []) {
  const browser = await chromium.launch({ channel: 'chromium', args: ['--lang=de-DE', ...args], env: { ...process.env, LANG: 'de_DE.UTF-8', LANGUAGE: 'de' } });
  const newContext = browser.newContext.bind(browser);
  browser.newContext = async (options) => questionsAsDialogs(await newContext(options)); // browser.newPage uses it too
  return browser;
}

/**
 * The questions of the pages (src/lib/dom.js ask) are elements of the page, not dialogs of the browser: they reach a
 * script as the same 'dialog' event, with message(), accept() and dismiss(). Without a listener they are dismissed, as
 * Playwright does with the browser's own.
 */
export async function questionsAsDialogs(context) {
  await context.exposeBinding('answerQuestion', ({ page }, message) => new Promise((resolve) => {
    const dialog = { type: () => 'confirm', message: () => message, accept: async () => resolve(true), dismiss: async () => resolve(false) };
    if (!page.emit('dialog', dialog)) resolve(false);
  }));
  await context.addInitScript(() => new MutationObserver(async () => {
    const question = document.querySelector('dialog.question:not([data-seen])');
    if (!question) return;
    question.dataset.seen = '';
    const yes = await window.answerQuestion(question.querySelector('#question-text').textContent);
    question.querySelector(yes ? '.btn-primary' : '.btn-secondary').click();
  }).observe(document, { childList: true, subtree: true }));
  return context;
}
