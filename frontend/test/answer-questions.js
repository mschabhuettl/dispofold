const press = (dialog, label) => dialog.all().find((e) => e.tagName === 'BUTTON' && e.textContent === label).listeners.click[0]({});

/**
 * Answers the questions of ask() (src/lib/dom.js) in a test with fake elements: answer(text) is true for OK. The
 * element gets what a <dialog> has.
 */
export function answerQuestions(answer) {
  globalThis.window ??= { addEventListener() {}, removeEventListener() {} };
  globalThis.document.body = {
    append(dialog) {
      dialog.close = (value = '') => {
        dialog.returnValue = value;
        for (const fn of dialog.listeners.close) fn({});
      };
      dialog.remove = () => {};
      dialog.showModal = () => queueMicrotask(() => press(dialog, answer(dialog.children[0].textContent) ? 'OK' : 'Abbrechen'));
    },
  };
}
