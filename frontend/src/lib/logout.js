// "Abmelden" in the server build.
import { guarded } from './dom.js';

/** Ends the login and leaves for the login page; a failed logout shows its message and the page stays. */
export async function logOut(api, leave = () => { globalThis.location.href = 'login.html'; }) {
  if (await guarded(() => api.logout()) !== undefined) leave();
}
