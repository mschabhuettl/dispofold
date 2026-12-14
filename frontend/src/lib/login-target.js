// After a login the server sends the browser to the request that met the login (cookie quarkus-redirect-location).
// In the server stack that is always an API call, since the web server serves the pages itself: a tab left open
// while an update ended the session would show that call's data instead of the program. The login page forgets it,
// so a login always lands on the start page.

/** Deletes the remembered address where the server sets it: path /, this host only. */
export function forgetLoginTarget(doc = document) {
  doc.cookie = 'quarkus-redirect-location=; Max-Age=0; Path=/; SameSite=Strict';
}
