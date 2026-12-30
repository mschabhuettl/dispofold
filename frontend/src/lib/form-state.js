// What a form holds, as text: two states that differ mean that something is entered and not saved. A page compares the
// open form with the form as it was filled from the saved data (ctx.isDirty, main.js asks before leaving).

/**
 * The state of the fields of a form: value, or checked of boxes and radio buttons. Fields with a name count by name, so
 * the order of rows does not matter; the others by their place. extra: what the form shows without a field for it.
 */
export function formState(form, extra = null) {
  const fields = [...form.querySelectorAll('input, select, textarea')]
    .map((f) => [f.name ?? '', f.type === 'checkbox' || f.type === 'radio' ? f.checked : f.value]);
  // sort is stable: fields of one name (a group of boxes) and those without a name keep their order
  return JSON.stringify([fields.sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0)), extra]);
}
