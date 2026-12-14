// Login page: forgets the address kept for after the login (lib/login-target.js), fills the texts, shows the error
// message after a failed login (/login.html?error=1) and the switch that shows the typed password.
import { applyTexts } from './lib/texts.js';
import { initThemeToggle } from './lib/theme.js';
import { forgetLoginTarget } from './lib/login-target.js';

forgetLoginTarget();
applyTexts();
initThemeToggle(document.querySelector('.theme-toggle'));
if (new URLSearchParams(location.search).has('error')) document.getElementById('login-error').hidden = false;
// shows or hides the typed password
document.getElementById('show-password').addEventListener('change', (e) => {
  document.getElementById('j_password').type = e.target.checked ? 'text' : 'password';
});
