// Dispofold program window: starts the Java launcher, checks the identity of the backend it starts and shows
// the interface through the dispofold scheme, which forwards every request with the session secret.
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod browser;
mod close;
#[cfg(any(target_os = "macos", test))]
mod mac_menu;
mod protocol;
#[cfg(target_os = "macos")]
mod quit_request;
mod rules;
mod selftest;

use protocol::FromLauncher;
use rules::OWN;
use serde_json::json;
use std::borrow::Cow;
use std::io::{BufRead, BufReader, Write};
use std::path::{Path, PathBuf};
use std::process::{Child, ChildStdin, Command, Stdio};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;
use tauri::http::{header, Request, Response, StatusCode};
use tauri::webview::{DownloadEvent, PageLoadEvent};
use tauri::{AppHandle, Manager, RunEvent, WebviewUrl, WebviewWindowBuilder, WindowEvent};
use tauri_plugin_dialog::{DialogExt, MessageDialogKind};
use tokio::sync::watch;

const SCHEME: &str = "dispofold";
const SESSION_HEADER: &str = "x-dispofold-session";
const CSP: &str = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; \
font-src 'self' data:; connect-src 'self'; object-src 'none'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'";
/// The connection to the backend was made and the request lost after it (not a restart): the request may have arrived.
const REQUEST_LOST: &str = r#"{"code":"desktop.requestLost","params":{},"error":"Die Anfrage ist verloren gegangen; ob sie angekommen ist, ist unklar."}"#;
const RESTARTING: &str = r#"{"code":"desktop.restarting","params":{},"error":"Dispofold startet neu."}"#;
const QUIT_GRACE: Duration = Duration::from_secs(30);

/// What the window can do right now.
#[derive(Clone, Debug, PartialEq)]
enum Phase {
    /// Launcher or backend (re)starting: API requests get 503 desktop.restarting, pages the wait page.
    Waiting,
    NeedPassword { first_start: bool, error: Option<String> },
    /// Backend proved its identity; requests go to 127.0.0.1:port with the session value of this start.
    Ready { port: u16, session: String },
    Failed { code: String },
}

struct Core {
    secret: [u8; 32],
    phase: watch::Sender<Phase>,
    stdin: Mutex<Option<ChildStdin>>,
    child: Mutex<Option<Child>>,
    /// Forwards page requests; follows redirects only to the same host and port.
    proxy: reqwest::Client,
    /// Identity challenge: no redirects, no session header.
    direct: reqwest::Client,
    quitting: AtomicBool,
    closing: Mutex<close::Closing>,
    warned_network: AtomicBool,
    downloads: PathBuf,
    selftest: Option<Arc<selftest::SelfTest>>,
    app: OnceLock<AppHandle>,
    /// Set when the interface runs in the user's browser (Linux default) instead of the window.
    browser: OnceLock<Arc<browser::Browser>>,
}

/// Where a request came from: the window's own scheme, or the loopback listener of the browser front end.
#[derive(Clone, Copy, PartialEq, Debug)]
enum Via {
    Scheme,
    Listener,
}

impl Core {
    fn new(secret: [u8; 32], downloads: PathBuf, selftest: Option<Arc<selftest::SelfTest>>) -> Core {
        Core {
            secret,
            phase: watch::channel(Phase::Waiting).0,
            stdin: Mutex::new(None),
            child: Mutex::new(None),
            proxy: reqwest::Client::builder()
                .no_proxy()
                .redirect(reqwest::redirect::Policy::custom(|a| {
                    let prev = a.previous().last().expect("a previous URL");
                    if rules::redirect_allowed(prev, a.url(), a.previous().len()) {
                        a.follow()
                    } else {
                        a.stop()
                    }
                }))
                .build()
                .expect("http client"),
            direct: reqwest::Client::builder()
                .no_proxy()
                .redirect(reqwest::redirect::Policy::none())
                .timeout(Duration::from_secs(15))
                .build()
                .expect("http client"),
            quitting: AtomicBool::new(false),
            closing: Mutex::default(),
            warned_network: AtomicBool::new(false),
            downloads,
            selftest,
            app: OnceLock::new(),
            browser: OnceLock::new(),
        }
    }

    fn send(&self, line: &str) {
        if let Some(stdin) = self.stdin.lock().unwrap().as_mut() {
            if writeln!(stdin, "{line}").and_then(|_| stdin.flush()).is_err() {
                eprintln!("[window] launcher stdin closed");
            }
        }
    }

    fn set(&self, p: Phase) {
        self.phase.send_replace(p);
    }

    fn app(&self) -> &AppHandle {
        self.app.get().expect("app handle set in setup")
    }

    /// The user closes the window: the page is asked first (close.rs); one that does not react closes as well. The small
    /// window of the browser front end has nothing to lose.
    fn request_close(self: &Arc<Self>) {
        if self.quitting.load(Ordering::SeqCst) {
            return;
        }
        let Some(w) = self.app().get_webview_window("main").filter(|_| self.browser.get().is_none()) else {
            return self.begin_quit();
        };
        let id = self.closing.lock().unwrap().request();
        if w.eval(close::script(id)).is_err() {
            return self.begin_quit();
        }
        let core = self.clone();
        std::thread::spawn(move || {
            std::thread::sleep(close::REACTION);
            if core.closing.lock().unwrap().give_up(id) {
                eprintln!("[window] the page did not react to closing the window");
                core.begin_quit();
            }
        });
    }

    /// The page's answer to a close request (POST /__shell/close-answer).
    fn close_answer(self: &Arc<Self>, id: u64, answer: &str) {
        let next = self.closing.lock().unwrap().answer(id, answer);
        match next {
            close::Next::Quit => self.begin_quit(),
            // closed from the taskbar or the Dock while minimized
            close::Next::Show => {
                if let Some(w) = self.app().get_webview_window("main") {
                    let _ = w.unminimize();
                    let _ = w.show();
                    let _ = w.set_focus();
                }
            }
            close::Next::Nothing => {}
        }
    }

    /// The program ends (the window closed after its question, or the shell's own "Beenden"): ask the launcher to stop, give it time, then end anyway.
    fn begin_quit(self: &Arc<Self>) {
        if self.quitting.swap(true, Ordering::SeqCst) {
            return;
        }
        if let Some(w) = self.app().get_webview_window("main") {
            let _ = w.hide();
        }
        self.send(&protocol::quit());
        let core = self.clone();
        std::thread::spawn(move || {
            std::thread::sleep(QUIT_GRACE);
            eprintln!("[window] launcher did not end in time, stopping it");
            core.kill_child();
            core.app().exit(0);
        });
    }

    /// Window: load the unlock page; browser: open the browser again (fresh launch code, the wait page then
    /// leads to the unlock page).
    fn show_unlock(&self) {
        if let Some(b) = self.browser.get() {
            if let Err(e) = b.open() {
                eprintln!("[window] {e}");
            }
        } else if let Some(w) = self.app().get_webview_window("main") {
            if let Ok(u) = format!("{}/__shell/unlock", OWN.base()).parse() {
                let _ = w.navigate(u);
            }
        }
    }

    fn kill_child(&self) {
        self.stdin.lock().unwrap().take();
        if let Some(mut c) = self.child.lock().unwrap().take() {
            if matches!(c.try_wait(), Ok(None)) {
                let _ = c.kill();
            }
            let _ = c.wait();
        }
    }

    /// A state the program cannot continue from: German message, then end.
    fn fatal(self: &Arc<Self>, code: &str) {
        self.fatal_with(code, &serde_json::Map::new());
    }

    fn fatal_with(self: &Arc<Self>, code: &str, params: &serde_json::Map<String, serde_json::Value>) {
        eprintln!("[window] fatal: {code}");
        self.set(Phase::Failed { code: code.into() });
        self.quitting.store(true, Ordering::SeqCst);
        if let Some(st) = &self.selftest {
            st.step("launcher", false, 0, code);
            self.kill_child();
            st.finish(self.app());
            return;
        }
        if let Some(w) = self.app().get_webview_window("main") {
            let _ = w.hide();
        }
        self.app()
            .dialog()
            .message(rules::message(code, params))
            .title("Dispofold")
            .kind(MessageDialogKind::Error)
            .blocking_show();
        self.send(&protocol::quit());
        self.kill_child();
        self.app().exit(1);
    }
}

/// Folder holding runtime/ and app/: next to the executable on Windows and in the ZIP, the resource folder of
/// the installed package elsewhere. `--program-dir` overrides it for development builds.
fn program_dir(app: &AppHandle, arg: Option<&PathBuf>) -> PathBuf {
    let dir = arg.cloned().unwrap_or_else(|| app.path().resource_dir().expect("resource folder"));
    // absolute, because the launcher runs with the program folder as its working folder; without the Windows
    // verbatim prefix \\?\ that the canonical exe path carries and that Java does not accept in paths
    plain_path(std::path::absolute(&dir).unwrap_or(dir))
}

fn plain_path(p: PathBuf) -> PathBuf {
    dunce::simplified(&p).to_path_buf()
}

fn java_path(program: &Path) -> PathBuf {
    if cfg!(windows) {
        program.join("runtime").join("bin").join("javaw.exe")
    } else {
        program.join("runtime").join("bin").join("java")
    }
}

/// Arguments of the launcher: shell mode, the program folder and the user's launcher options as given.
fn launcher_args(jar: &Path, program: &Path, args: &Args) -> Vec<std::ffi::OsString> {
    let mut v: Vec<std::ffi::OsString> = vec!["-jar".into(), jar.into(), "--shell".into(), "--program-dir".into(), program.into()];
    if let Some(d) = &args.data {
        v.extend(["--data".into(), d.into()]);
    }
    for (name, value) in &args.launcher_options {
        v.extend([name.into(), value.into()]);
    }
    v
}

fn start_launcher(core: &Arc<Core>, program: &Path, args: &Args) -> Result<(), String> {
    let java = java_path(program);
    let jar = program.join("app").join("dispofold-launcher.jar");
    if !java.is_file() || !jar.is_file() {
        return Err("desktop.program.incomplete".into());
    }
    let mut cmd = Command::new(&java);
    cmd.args(launcher_args(&jar, program, args));
    cmd.current_dir(program).stdin(Stdio::piped()).stdout(Stdio::piped()).stderr(Stdio::inherit());
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        cmd.creation_flags(CREATE_NO_WINDOW);
    }
    let mut child = cmd.spawn().map_err(|_| "desktop.program.incomplete".to_string())?;
    let mut stdin = child.stdin.take().expect("piped stdin");
    let stdout = child.stdout.take().expect("piped stdout");
    writeln!(stdin, "{}", protocol::hello(&core.secret)).map_err(|_| "desktop.launcher.ended".to_string())?;
    *core.stdin.lock().unwrap() = Some(stdin);
    *core.child.lock().unwrap() = Some(child);
    let core = core.clone();
    std::thread::spawn(move || read_launcher(core, stdout));
    Ok(())
}

/// Owns the launcher's stdout for its whole life and turns its lines into window states.
fn read_launcher(core: Arc<Core>, stdout: std::process::ChildStdout) {
    let mut exit_code: Option<i32> = None;
    let mut had_ready = false;
    let mut started = None;
    for line in BufReader::new(stdout).lines() {
        let Ok(line) = line else { break };
        let Some(msg) = protocol::parse_line(&line) else {
            eprintln!("[window] ignored launcher line");
            continue;
        };
        match msg {
            FromLauncher::NeedPassword { first_start, error } => match &core.selftest {
                Some(st) if error.is_none() => {
                    if !st.password_requested(first_start) {
                        core.kill_child();
                        st.finish(core.app());
                        return;
                    }
                    core.send(&protocol::unlock(&st.password));
                }
                Some(_) => return core.fatal(error.as_deref().unwrap_or("desktop.password.wrong")),
                None => {
                    let was_running = matches!(*core.phase.borrow(), Phase::Ready { .. } | Phase::Waiting) && had_ready;
                    core.set(Phase::NeedPassword { first_start, error });
                    // rare: a later start asks again (e.g. a restored backup with an older password); an open
                    // interface page would only see 503, so bring the user to the unlock page
                    if was_running {
                        core.show_unlock();
                    }
                }
            },
            FromLauncher::Locked { error } => return core.fatal(error.as_deref().unwrap_or("desktop.lock.held")),
            FromLauncher::Starting { version } => {
                started = version;
                core.set(Phase::Waiting);
            }
            FromLauncher::Ready { port, pid, nonce, proof } => {
                if !protocol::verify_ready(&core.secret, &nonce, port, pid, &proof) {
                    return core.fatal("desktop.identity.failed");
                }
                if !tauri::async_runtime::block_on(challenge(&core, port)) {
                    return core.fatal("desktop.identity.failed");
                }
                eprintln!("[window] backend verified on port {port}");
                if let Some(st) = &core.selftest {
                    st.step("backend verified", true, st.elapsed_ms(), "proof and challenge");
                    st.check_copy(started.as_deref());
                }
                had_ready = true;
                // until here (since `starting`) nothing was forwarded; from now on with this start's session
                core.set(Phase::Ready { port, session: protocol::session_value(&core.secret, &nonce) });
            }
            FromLauncher::Warning { code, params } => {
                // the network warning once per start, every other warning as it comes
                let repeat = code == "desktop.dataFolder.network" && core.warned_network.swap(true, Ordering::SeqCst);
                if core.selftest.is_some() {
                    eprintln!("[window] warning {code}");
                } else if !repeat {
                    core.app()
                        .dialog()
                        .message(rules::message(&code, &params))
                        .title("Dispofold")
                        .kind(MessageDialogKind::Warning)
                        .show(|_| {});
                }
            }
            FromLauncher::Failed { code, params } => return core.fatal_with(&code, &params),
            FromLauncher::Exit { code } => exit_code = Some(code),
        }
    }
    // launcher ended
    let code = exit_code.unwrap_or(-1);
    eprintln!("[window] launcher ended with {code}");
    if let Some(st) = &core.selftest {
        st.step("launcher exit", code == 0, st.elapsed_ms(), &format!("code {code}"));
        core.kill_child();
        st.finish(core.app());
        return;
    }
    if code == 0 || core.quitting.load(Ordering::SeqCst) {
        core.kill_child();
        core.app().exit(0);
    } else {
        core.fatal("desktop.launcher.ended");
    }
}

/// The listener on the port must hold the secret: a fresh challenge must come back signed.
async fn challenge(core: &Core, port: u16) -> bool {
    let c = protocol::random_b64::<16>();
    let r = core
        .direct
        .post(format!("http://127.0.0.1:{port}/api/desktop/challenge"))
        .header(header::CONTENT_TYPE, "application/json")
        .body(json!({ "challenge": c }).to_string())
        .send()
        .await;
    let Ok(r) = r else { return false };
    if !r.status().is_success() {
        return false;
    }
    let Ok(body) = r.bytes().await else { return false };
    let v: serde_json::Value = serde_json::from_slice(&body).unwrap_or_default();
    protocol::verify_challenge(&core.secret, &c, port, v["response"].as_str().unwrap_or(""))
}

fn respond(status: StatusCode, content_type: &str, body: impl Into<Vec<u8>>) -> Response<Vec<u8>> {
    Response::builder()
        .status(status)
        .header(header::CONTENT_TYPE, content_type)
        .header(header::CACHE_CONTROL, "no-store")
        .header("content-security-policy", CSP)
        .body(body.into())
        .unwrap()
}

fn shell_asset(app: &AppHandle, name: &str) -> Response<Vec<u8>> {
    match name {
        "fonts/plex-400.woff2" => {
            return respond(StatusCode::OK, "font/woff2", &include_bytes!("../../frontend/public/fonts/ibm-plex-sans-latin-400-normal.woff2")[..])
        }
        "icon.svg" => return respond(StatusCode::OK, "image/svg+xml", &include_bytes!("../../branding/icon.svg")[..]),
        "fonts/plex-600.woff2" => {
            return respond(StatusCode::OK, "font/woff2", &include_bytes!("../../frontend/public/fonts/ibm-plex-sans-latin-600-normal.woff2")[..])
        }
        _ => {}
    }
    let file = match name {
        "unlock" => "unlock.html".to_string(),
        "wait" => "wait.html".to_string(),
        "running" => "running.html".to_string(),
        "launch" => "launch.html".to_string(),
        "relogin" => "relogin.html".to_string(),
        n if n.ends_with(".js") || n.ends_with(".css") => n.to_string(),
        _ => return respond(StatusCode::NOT_FOUND, "text/plain", "nicht gefunden"),
    };
    match app.asset_resolver().get(file) {
        Some(a) => respond(StatusCode::OK, &a.mime_type, a.bytes),
        None => respond(StatusCode::NOT_FOUND, "text/plain", "nicht gefunden"),
    }
}

fn state_json(p: &Phase) -> String {
    match p {
        Phase::Waiting => json!({ "phase": "waiting" }),
        Phase::NeedPassword { first_start, error } => json!({ "phase": "needPassword", "firstStart": first_start, "error": error }),
        Phase::Ready { .. } => json!({ "phase": "ready" }),
        Phase::Failed { code } => json!({ "phase": "failed", "code": code }),
    }
    .to_string()
}

/// Requests below /__shell/ are answered here and never reach the backend.
async fn shell_request(core: &Arc<Core>, via: Via, method: &tauri::http::Method, path: &str, body: &[u8]) -> Response<Vec<u8>> {
    let name = path.trim_start_matches("/__shell/");
    let name = name.split('?').next().unwrap_or("");
    match (method.as_str(), name) {
        ("GET", "state") => respond(StatusCode::OK, "application/json", state_json(&core.phase.borrow())),
        ("GET", "mode") => {
            let front = if core.browser.get().is_some() { "browser" } else { "window" };
            respond(StatusCode::OK, "application/json", json!({ "frontEnd": front }).to_string())
        }
        // buttons of the small "Dispofold läuft" window; never reachable from the browser
        ("POST", "open") if via == Via::Scheme => match core.browser.get() {
            Some(b) => {
                if let Err(e) = b.open() {
                    eprintln!("[window] {e}");
                }
                respond(StatusCode::OK, "application/json", "{}")
            }
            None => respond(StatusCode::NOT_FOUND, "text/plain", ""),
        },
        ("POST", "quit") if via == Via::Scheme => {
            core.begin_quit();
            respond(StatusCode::OK, "application/json", "{}")
        }
        ("POST", "close-answer") if via == Via::Scheme => {
            let Some((id, answer)) = close::parse(path) else {
                return respond(StatusCode::BAD_REQUEST, "application/json", "{}");
            };
            core.close_answer(id, answer);
            respond(StatusCode::OK, "application/json", "{}")
        }
        ("POST", "unlock") => {
            let v: serde_json::Value = serde_json::from_slice(body).unwrap_or_default();
            let Some(password) = v["password"].as_str() else {
                return respond(StatusCode::BAD_REQUEST, "application/json", "{}");
            };
            let mut rx = core.phase.subscribe();
            rx.mark_unchanged();
            // only one answer per password request: check and switch to Waiting in one step
            let claimed = core.selftest.is_none()
                && core.phase.send_if_modified(|p| {
                    let asked = matches!(p, Phase::NeedPassword { .. });
                    if asked {
                        *p = Phase::Waiting;
                    }
                    asked
                });
            if !claimed {
                return respond(StatusCode::CONFLICT, "application/json", state_json(&core.phase.borrow()));
            }
            core.send(&protocol::unlock(password));
            // keep the request open until the launcher answers: ready, a new password request, or failure
            loop {
                let wait = tokio::time::timeout(Duration::from_secs(600), rx.changed()).await;
                if !matches!(wait, Ok(Ok(()))) {
                    break;
                }
                if !matches!(*rx.borrow(), Phase::Waiting) {
                    break;
                }
            }
            let p = rx.borrow().clone();
            respond(StatusCode::OK, "application/json", state_json(&p))
        }
        // the folder dialog for plugins (docs/plugins.md): the shell itself allows the picked folder in the backend,
        // with a header the page cannot send (rules::forward_request_header)
        ("POST", "pick-folder") => pick_folder(core).await,
        // as the user ends the program apart from the window's X (macOS: Cmd+Q, "Beenden" in the Dock)
        ("POST", "selftest/quit-request") if via == Via::Scheme && core.selftest.is_some() => {
            #[cfg(target_os = "macos")]
            let sent = core.app().run_on_main_thread(quit_request::send).is_ok();
            // no such request elsewhere: what it leads to on macOS
            #[cfg(not(target_os = "macos"))]
            let sent = {
                core.request_close();
                true
            };
            respond(StatusCode::OK, "application/json", json!({ "sent": sent }).to_string())
        }
        ("POST", "selftest/quit-request") if via == Via::Scheme => respond(StatusCode::NOT_FOUND, "text/plain", "nicht gefunden"),
        ("GET", "selftest/begin") | ("GET", "selftest/restore-file") | ("POST", "selftest/report") | ("POST", "selftest/keep-backup") | ("POST", "selftest/close") | ("POST", "selftest/abort") if via == Via::Scheme => match &core.selftest {
            Some(st) => st.handle(core.app(), name, body),
            None => respond(StatusCode::NOT_FOUND, "text/plain", "nicht gefunden"),
        },
        ("GET", n) => shell_asset(core.app(), n),
        _ => respond(StatusCode::METHOD_NOT_ALLOWED, "text/plain", ""),
    }
}

/// Opens the folder dialog; a picked folder is allowed in the backend (POST /api/files/roots) and answered as { id },
/// no folder as { id: null }.
async fn pick_folder(core: &Arc<Core>) -> Response<Vec<u8>> {
    let (tx, rx) = tokio::sync::oneshot::channel();
    core.app().dialog().file().set_title("Ordner wählen").pick_folder(move |folder| {
        let _ = tx.send(folder.and_then(|f| f.into_path().ok()));
    });
    let Ok(Some(folder)) = rx.await else {
        return respond(StatusCode::OK, "application/json", r#"{"id":null}"#);
    };
    allow_folder(core, &folder).await
}

/// The backend's answer to allowing the picked folder.
async fn allow_folder(core: &Core, folder: &Path) -> Response<Vec<u8>> {
    let Phase::Ready { port, session } = core.phase.borrow().clone() else {
        return respond(StatusCode::SERVICE_UNAVAILABLE, "application/json", RESTARTING);
    };
    let body = json!({ "path": folder.to_string_lossy() }).to_string();
    let sent = core
        .proxy
        .post(format!("http://127.0.0.1:{port}/api/files/roots"))
        .header(SESSION_HEADER, &session)
        .header(rules::PICKED_HEADER, "1")
        .header(header::CONTENT_TYPE, "application/json")
        .body(body)
        .send()
        .await;
    let answer = match sent {
        Ok(r) => {
            let status = r.status();
            r.text().await.map(|text| (status, text))
        }
        Err(e) => Err(e),
    };
    match answer {
        Ok((status, text)) => respond(status, "application/json", text),
        Err(e) => send_failed(&e),
    }
}

/// The answer to a change that could not be sent on: a restart only when the connection itself failed (the request
/// never arrived); after the connection was made it may have been done (#89).
fn send_failed(e: &reqwest::Error) -> Response<Vec<u8>> {
    if e.is_connect() {
        respond(StatusCode::SERVICE_UNAVAILABLE, "application/json", RESTARTING)
    } else {
        respond(StatusCode::BAD_GATEWAY, "application/json", REQUEST_LOST)
    }
}

async fn handle(core: Arc<Core>, via: Via, req: Request<Vec<u8>>) -> Response<Vec<u8>> {
    let (parts, body) = req.into_parts();
    let path = parts.uri.path_and_query().map(|p| p.as_str().to_string()).unwrap_or_else(|| "/".into());
    if path.starts_with("/__shell/") {
        return shell_request(&core, via, &parts.method, &path, &body).await;
    }
    let phase = core.phase.borrow().clone();
    let Phase::Ready { port, session } = phase else {
        if path.starts_with("/api/") {
            return respond(StatusCode::SERVICE_UNAVAILABLE, "application/json", RESTARTING);
        }
        // page load while the backend is not ready: the wait page reloads once it is
        return shell_asset(core.app(), "wait");
    };
    let mut rb = core.proxy.request(parts.method.clone(), format!("http://127.0.0.1:{port}{path}"));
    let mut forwarded = Vec::new();
    for (k, v) in parts.headers.iter() {
        if rules::forward_request_header(k.as_str()) {
            rb = rb.header(k, v);
            forwarded.push(k.as_str().to_string());
        }
    }
    let rb = rb.header(SESSION_HEADER, &session).body(body);
    let resp = match rb.send().await {
        Ok(r) => r,
        // backend gone between ready and now (restart): the answer of a restart when the connection itself failed, as
        // the request never reached the backend, and for a read, which is asked again. Any other request lost after the
        // connection was made (a reset) may have been done: its own answer (#89)
        Err(e) if path.starts_with("/api/") && !e.is_connect() && !matches!(parts.method.as_str(), "GET" | "HEAD") => {
            return respond(StatusCode::BAD_GATEWAY, "application/json", REQUEST_LOST)
        }
        Err(_) if path.starts_with("/api/") => return respond(StatusCode::SERVICE_UNAVAILABLE, "application/json", RESTARTING),
        Err(_) => return shell_asset(core.app(), "wait"),
    };
    let status = resp.status();
    let mut out = Response::builder().status(status);
    for (k, v) in resp.headers().iter() {
        if rules::forward_response_header(k.as_str()) {
            out = out.header(k, v);
        }
    }
    out = out.header("content-security-policy", CSP);
    // a 428 means a guarded action came without its version header: the names of the headers that were passed on say
    // whether the window sent it (the self-test prints this header when a step fails)
    if status == StatusCode::PRECONDITION_REQUIRED {
        out = out.header("x-dispofold-forwarded", forwarded.join(","));
    }
    match resp.bytes().await {
        Ok(b) => out.body(b.to_vec()).unwrap(),
        Err(_) => respond(StatusCode::BAD_GATEWAY, "application/json", r#"{"code":"desktop.unreachable","params":{}}"#),
    }
}

/// Largest request body through the browser listener: the update file (1 GiB) plus some room.
const MAX_BODY: usize = (1 << 30) + (1 << 20);

const DESKTOP_LOGIN: &str =
    r#"{"code":"security.desktopLogin","params":{},"error":"Bitte Dispofold neu starten."}"#;

/// Browser front end: host, launch code, cookie and origin checks in front of the same handler as the window.
async fn browser_gate(core: Arc<Core>, b: Arc<browser::Browser>, mut req: Request<Vec<u8>>) -> Response<Vec<u8>> {
    let header = |r: &Request<Vec<u8>>, n: header::HeaderName| r.headers().get(n).and_then(|v| v.to_str().ok()).map(String::from);
    if !b.host_ok(header(&req, header::HOST).as_deref()) {
        return respond(StatusCode::MISDIRECTED_REQUEST, "text/plain", "");
    }
    let path = req.uri().path().to_string();
    let cookie_ok = b.cookie_ok(header(&req, header::COOKIE).as_deref());
    if path == "/__shell/launch" && req.method() == tauri::http::Method::POST {
        let v: serde_json::Value = serde_json::from_slice(req.body()).unwrap_or_default();
        let fresh = b.take_code(v["code"].as_str().unwrap_or(""));
        if !fresh && !cookie_ok {
            return respond(StatusCode::FORBIDDEN, "application/json", DESKTOP_LOGIN);
        }
        let mut r = respond(StatusCode::OK, "application/json", "{}");
        if fresh {
            r.headers_mut().insert(header::SET_COOKIE, b.set_cookie().parse().unwrap());
        }
        return r;
    }
    // the launch page and its look work without the cookie; nothing else does
    let open = matches!(
        path.as_str(),
        "/__shell/launch" | "/__shell/launch.js" | "/__shell/shell.css" | "/__shell/icon.svg" | "/__shell/fonts/plex-400.woff2"
            | "/__shell/fonts/plex-600.woff2"
    );
    if !open && !cookie_ok {
        if path.starts_with("/api/") {
            return respond(StatusCode::UNAUTHORIZED, "application/json", DESKTOP_LOGIN);
        }
        let mut r = shell_asset(core.app(), "relogin");
        *r.status_mut() = StatusCode::UNAUTHORIZED;
        return r;
    }
    if !b.origin_ok(header(&req, header::ORIGIN).as_deref()) {
        return respond(StatusCode::FORBIDDEN, "application/json", DESKTOP_LOGIN);
    }
    // the backend accepts only the window origins; the browser origin was checked here
    req.headers_mut().remove(header::ORIGIN);
    handle(core, Via::Listener, req).await
}

/// Loopback HTTP/1.1 listener of the browser front end.
async fn serve_browser(core: Arc<Core>, b: Arc<browser::Browser>, listener: std::net::TcpListener) {
    use http_body_util::BodyExt;
    listener.set_nonblocking(true).expect("non-blocking listener");
    let listener = tokio::net::TcpListener::from_std(listener).expect("listener");
    loop {
        let stream = match listener.accept().await {
            Ok((stream, _)) => stream,
            Err(_) => {
                // e.g. too many open files: do not spin
                tokio::time::sleep(Duration::from_millis(200)).await;
                continue;
            }
        };
        let (core, b) = (core.clone(), b.clone());
        tauri::async_runtime::spawn(async move {
            let svc = hyper::service::service_fn(move |req: hyper::Request<hyper::body::Incoming>| {
                let (core, b) = (core.clone(), b.clone());
                async move {
                    let (parts, body) = req.into_parts();
                    let host = parts.headers.get(header::HOST).and_then(|v| v.to_str().ok());
                    let out = if !b.host_ok(host) {
                        // refused before the body is read
                        respond(StatusCode::MISDIRECTED_REQUEST, "text/plain", "")
                    } else {
                        match http_body_util::Limited::new(body, MAX_BODY).collect().await {
                            Ok(c) => browser_gate(core, b, Request::from_parts(parts, c.to_bytes().to_vec())).await,
                            Err(_) => respond(StatusCode::PAYLOAD_TOO_LARGE, "text/plain", ""),
                        }
                    };
                    let (p, out) = out.into_parts();
                    Ok::<_, std::convert::Infallible>(hyper::Response::from_parts(p, http_body_util::Full::new(bytes::Bytes::from(out))))
                }
            });
            let io = hyper_util::rt::TokioIo::new(stream);
            let _ = hyper::server::conn::http1::Builder::new().serve_connection(io, svc).await;
        });
    }
}

/// Command line: `[--window | --browser] [--data <folder>] [--keep-backups <n>] [--ready-timeout <s>] [--selftest <result.json> --data <empty folder>] [--program-dir <folder>]`.
#[derive(Default)]
struct Args {
    selftest: Option<PathBuf>,
    data: Option<PathBuf>,
    program_dir: Option<PathBuf>,
    window: bool,
    browser: bool,
    /// Launcher options passed on unchanged (name, value).
    launcher_options: Vec<(String, String)>,
}

fn parse_args(mut it: impl Iterator<Item = String>) -> Result<Args, String> {
    let mut a = Args::default();
    while let Some(arg) = it.next() {
        let mut value = || it.next().map(PathBuf::from).ok_or(format!("{arg} needs a value"));
        match arg.as_str() {
            "--selftest" => a.selftest = Some(value()?),
            "--data" => a.data = Some(value()?),
            "--program-dir" => a.program_dir = Some(value()?),
            "--window" => a.window = true,
            "--browser" => a.browser = true,
            "--keep-backups" | "--ready-timeout" => {
                let v = it.next().ok_or(format!("{arg} needs a value"))?;
                if v.is_empty() || !v.bytes().all(|b| b.is_ascii_digit()) {
                    return Err(format!("{arg} needs a number"));
                }
                a.launcher_options.push((arg.clone(), v));
            }
            _ => return Err(format!("unknown argument {arg}")),
        }
    }
    if a.selftest.is_some() && a.data.is_none() {
        return Err("--selftest needs --data".into());
    }
    if a.window && a.browser {
        return Err("--window and --browser exclude each other".into());
    }
    Ok(a)
}

/// Fixes the password of a self-test, so that a later start can open the data folder it leaves.
const SELFTEST_PASSWORD: &str = "DISPOFOLD_SELFTEST_PASSWORD";

/// The password a self-test answers the launcher with: the one of SELFTEST_PASSWORD, else a random one. None in a
/// normal start, whatever the environment holds: there only the user's input unlocks the data.
fn selftest_password(args: &Args, env: impl Fn(&str) -> Option<String>) -> Option<String> {
    args.selftest.as_ref()?;
    Some(env(SELFTEST_PASSWORD).filter(|p| !p.is_empty()).unwrap_or_else(protocol::random_b64::<18>))
}

/// Flatpak puts this file into every sandbox. There the host's browser cannot reach the sandbox's loopback listener
/// (no network permission), so the program window is the front end, and the single-instance name lies below the
/// app ID, the only names the sandbox may own on the session bus.
fn in_flatpak() -> bool {
    Path::new("/.flatpak-info").is_file()
}

/// snapd names the snap in its environment. A strict snap starts no program of the host, and its xdg-open hands the
/// host only web addresses, not the launch file, so there too the program window is the front end.
fn in_snap(env: impl Fn(&str) -> Option<String>) -> bool {
    env("SNAP_NAME").is_some_and(|n| n == "dispofold")
}

/// Evidence that WebKitGTK would render in software on this Linux machine, as a reason for the user, or None. Only
/// what is demonstrable counts: Mesa forced to software by the environment, or no render node of a GPU that the
/// user may open (and no NVIDIA device). In doubt the answer is None, which means the window.
fn software_rendering(dev: &Path, env: impl Fn(&str) -> Option<String>) -> Option<String> {
    let value = |k: &str| env(k).map(|v| v.trim().to_ascii_lowercase()).unwrap_or_default();
    if matches!(value("LIBGL_ALWAYS_SOFTWARE").as_str(), "1" | "true" | "y" | "yes") {
        return Some("LIBGL_ALWAYS_SOFTWARE is set".into());
    }
    let driver = value("GALLIUM_DRIVER");
    if matches!(driver.as_str(), "llvmpipe" | "softpipe") {
        return Some(format!("GALLIUM_DRIVER={driver}"));
    }
    if dev.join("nvidiactl").exists() {
        return None;
    }
    let nodes: Vec<PathBuf> = match std::fs::read_dir(dev.join("dri")) {
        Ok(d) => d.flatten().filter(|e| e.file_name().to_string_lossy().starts_with("renderD")).map(|e| e.path()).collect(),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Vec::new(),
        Err(_) => return None,
    };
    if nodes.is_empty() {
        return Some(format!("no GPU render node in {}", dev.join("dri").display()));
    }
    let denied = |n: &PathBuf| {
        std::fs::OpenOptions::new().read(true).write(true).open(n).err().map(|e| e.kind())
            == Some(std::io::ErrorKind::PermissionDenied)
    };
    if nodes.iter().all(denied) {
        return Some(format!("no permission to open the GPU render node in {}", dev.join("dri").display()));
    }
    None
}

#[derive(Debug, PartialEq)]
enum Front {
    Window,
    /// The default browser; `software` holds the reason when the program chose it by itself.
    Browser { software: Option<String> },
}

/// Front end of the interface. Windows, macOS, the Flatpak (whose loopback the host's browser cannot reach), the snap
/// (which cannot start the host's browser) and the self-test always use the window. On Linux `--window` and `--browser` decide, else the browser only when software rendering
/// is demonstrable (`software`, the reason; WebKitGTK is not fluent without a GPU).
fn front_end(linux: bool, sandbox: bool, selftest: bool, args: &Args, software: Option<&str>) -> Front {
    if !linux || sandbox || selftest || args.window {
        return Front::Window;
    }
    if args.browser {
        return Front::Browser { software: None };
    }
    match software {
        Some(why) => Front::Browser { software: Some(why.to_string()) },
        None => Front::Window,
    }
}

/// Whether the program sets `WEBKIT_DISABLE_DMABUF_RENDERER=1`: with software rendering (`software`, the reason) for
/// every window, the program window and the small window "Dispofold läuft" of the browser front end, unless the
/// variable is set already (`set`). There it is the faster renderer (A7 measurement), and without it WebKitGTK's
/// DMA-BUF renderer opens a GLES context, whose library (`libGLESv2.so.2`) a system without a GPU may lack: libepoxy
/// then aborts. Not with a GPU, because it also turns off hardware acceleration (WebKitGTK 2.52: policy "never").
fn dmabuf_off(software: Option<&str>, set: bool) -> bool {
    software.is_some() && !set
}

/// Environment variables that open WebKit's remote inspector (an unauthenticated loopback port).
fn inspector_vars(keys: impl Iterator<Item = std::ffi::OsString>) -> Vec<std::ffi::OsString> {
    keys.filter(|k| k.to_string_lossy().to_ascii_uppercase().starts_with("WEBKIT_INSPECTOR")).collect()
}

const WEBVIEW2_MISSING: &str = "Dispofold braucht die Microsoft Edge WebView2-Laufzeit. Sie fehlt auf diesem \
    Computer oder ist für dieses Benutzerkonto nicht verfügbar.\n\nBitte sie von \
    https://developer.microsoft.com/microsoft-edge/webview2/ installieren (Evergreen Bootstrapper) oder die IT fragen \
    und Dispofold danach neu starten.";

/// Windows: the program window needs the WebView2 runtime; without it a German message instead of the English one of
/// the window library, before the launcher starts. None for the browser front end or with the runtime there. Missing
/// means the same as for Tauri, whose English message this replaces: webview_version() fails
/// (tauri-runtime-wry: webview_runtime_installed = wry::webview_version().is_ok()).
#[cfg_attr(not(windows), allow(dead_code))]
fn webview_missing<E>(window: bool, version: Result<String, E>) -> Option<&'static str> {
    (window && version.is_err()).then_some(WEBVIEW2_MISSING)
}

/// Linux: the libraries of EGL and OpenGL ES that WebKitGTK loads through libepoxy at run time (libepoxy aborts the
/// program without them), each with its package as `[Debian/Ubuntu, Fedora, openSUSE]` and whether only the DMA-BUF
/// renderer needs it. libEGL: WebKitGTK also asks EGL for the render device without that renderer (UI process,
/// WebProcessPoolGLib.cpp, drmMainDevice). libGLESv2: only the GL context of the accelerated drawing (with
/// WEBKIT_DISABLE_DMABUF_RENDERER WebKitGTK 2.48 to 2.50 turns accelerated compositing off, and the web process
/// creates no EGL display for a page without WebGL). A deb or rpm brings both along, the Flatpak and the snap their
/// own; an AppImage takes them from the system.
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
const GL_LIBRARIES: [(&str, [&str; 3], bool); 2] = [
    ("libEGL.so.1", ["libegl1", "libglvnd-egl", "libglvnd"], false),
    ("libGLESv2.so.2", ["libgles2", "libglvnd-gles", "libglvnd"], true),
];

/// The family of the distribution in `os_release` (the content of /etc/os-release, its ID and then ID_LIKE): the
/// index into the packages of [`GL_LIBRARIES`]; None for another one.
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
fn os_family(os_release: &str) -> Option<usize> {
    let value = |key: &str| {
        os_release.lines().find_map(|l| l.trim().strip_prefix(key)?.strip_prefix('=')).map(|v| v.trim().trim_matches(['"', '\'']))
    };
    let ids = value("ID").into_iter().chain(value("ID_LIKE").into_iter().flat_map(str::split_whitespace));
    ids.map(str::to_ascii_lowercase).find_map(|id| match id.as_str() {
        "debian" | "ubuntu" => Some(0),
        "fedora" | "rhel" | "centos" => Some(1),
        "suse" | "opensuse" | "sles" => Some(2),
        _ if id.starts_with("opensuse") => Some(2),
        _ => None,
    })
}

/// The message about the missing libraries `missing` (names from [`GL_LIBRARIES`]), with their packages on the
/// distribution of `os_release` when it is a known one.
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
fn gl_missing_text(missing: &[&str], os_release: &str) -> String {
    let family = os_family(os_release);
    let mut packages: Vec<&str> =
        GL_LIBRARIES.iter().filter(|(l, ..)| missing.contains(l)).filter_map(|(_, p, _)| Some(p[family?])).collect();
    packages.dedup();
    let what = if packages.is_empty() {
        "das Paket mit dieser Bibliothek".to_string()
    } else {
        format!("{} {}", if packages.len() == 1 { "das Paket" } else { "die Pakete" }, packages.join(" und "))
    };
    format!(
        "Dispofold braucht die Grafikbibliothek {}. Sie fehlt auf diesem Computer.\n\nBitte {what} installieren oder die IT \
         fragen und Dispofold danach neu starten. Dispofold versucht trotzdem zu starten.",
        missing.join(" und ")
    )
}

/// Whether WebKitGTK draws with its DMA-BUF renderer, so with EGL and OpenGL ES: `WEBKIT_DISABLE_DMABUF_RENDERER`
/// (`value`) unset or "0", as WebKit reads it.
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
fn dmabuf_renderer(value: Option<&std::ffi::OsStr>) -> bool {
    value.is_none_or(|v| v == "0")
}

/// Whether the program checks the libraries of [`GL_LIBRARIES`]: not with `DISPOFOLD_GL_CHECK=false` (`value`), for a
/// system on which the check is wrong (libraries outside the paths of dlopen, a later WebKitGTK).
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
fn gl_check(value: Option<&std::ffi::OsStr>) -> bool {
    !value.is_some_and(|v| v.eq_ignore_ascii_case("false"))
}

/// The libraries of [`GL_LIBRARIES`] that WebKitGTK needs, with or without its DMA-BUF renderer (`dmabuf`).
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
fn gl_needed(dmabuf: bool) -> Vec<&'static str> {
    GL_LIBRARIES.iter().filter(|(.., only_dmabuf)| dmabuf || !only_dmabuf).map(|(name, ..)| *name).collect()
}

/// Linux: the libraries of `names` that the system cannot load.
#[cfg(target_os = "linux")]
fn missing_gl_libraries(names: Vec<&'static str>) -> Vec<&'static str> {
    names
        .into_iter()
        .filter(|name| {
            let c = std::ffi::CString::new(*name).expect("no NUL in the name");
            // SAFETY: dlopen with a valid C string; the handle is only closed again
            let handle = unsafe { libc::dlopen(c.as_ptr(), libc::RTLD_LAZY | libc::RTLD_LOCAL) };
            if handle.is_null() {
                return true;
            }
            // SAFETY: a handle dlopen returned, closed once
            unsafe { libc::dlclose(handle) };
            false
        })
        .collect()
}

fn main() {
    if !cfg!(debug_assertions) {
        // before WebKit starts; the launcher and the backend inherit the cleaned environment
        for k in inspector_vars(std::env::vars_os().map(|(k, _)| k)) {
            std::env::remove_var(k);
        }
    }
    let args = match parse_args(std::env::args().skip(1)) {
        Ok(a) => a,
        Err(e) => {
            eprintln!("dispofold: {e}\nusage: dispofold [--window | --browser] [--data <folder>] [--keep-backups <n>] [--ready-timeout <s>] [--selftest <result.json> --data <empty folder>]");
            std::process::exit(2);
        }
    };
    let password = selftest_password(&args, |k| std::env::var(k).ok());
    let selftest = match (&args.selftest, &args.data, password) {
        (Some(result), Some(data), Some(password)) => match selftest::SelfTest::prepare(result, data, password, |k| std::env::var_os(k)) {
            Ok(st) => Some(Arc::new(st)),
            Err(e) => {
                eprintln!("dispofold: {e}");
                std::process::exit(2);
            }
        },
        _ => None,
    };
    // the launcher and the app get passwords on stdin only
    std::env::remove_var(SELFTEST_PASSWORD);
    let downloads = selftest
        .as_ref()
        .map(|s| s.downloads.clone())
        .or_else(dirs::download_dir)
        // a Flatpak sees the downloads folder (--filesystem=xdg-download) but not the home folder, whose files do not
        // outlive the sandbox: without a downloads folder the exports go to exporte/ in the app's own data folder
        .or_else(|| dirs::data_dir().filter(|_| in_flatpak()).map(|d| d.join("exporte")))
        .or_else(dirs::home_dir)
        .unwrap_or_else(|| PathBuf::from("."));
    let core = Arc::new(Core::new(protocol::random_bytes::<32>(), downloads, selftest));
    let linux = cfg!(target_os = "linux");
    let software = if linux { software_rendering(Path::new("/dev"), |k| std::env::var(k).ok()) } else { None };
    let front = front_end(linux, in_flatpak() || in_snap(|k| std::env::var(k).ok()), core.selftest.is_some(), &args, software.as_deref());
    if let Front::Browser { software: Some(why) } = &front {
        eprintln!("dispofold: software rendering ({why}), the interface opens in the browser; --window opens the program window");
    }
    let use_browser = front != Front::Window;
    #[cfg(windows)]
    {
        if let Some(text) = webview_missing(!use_browser, tauri::webview_version()) {
            if core.selftest.is_some() {
                eprintln!("dispofold: {text}");
            } else {
                rfd::MessageDialog::new()
                    .set_level(rfd::MessageLevel::Error)
                    .set_title("Dispofold")
                    .set_description(text)
                    .set_buttons(rfd::MessageButtons::Ok)
                    .show();
            }
            std::process::exit(1);
        }
    }
    if dmabuf_off(software.as_deref(), std::env::var_os("WEBKIT_DISABLE_DMABUF_RENDERER").is_some()) {
        std::env::set_var("WEBKIT_DISABLE_DMABUF_RENDERER", "1");
    }
    #[cfg(target_os = "linux")]
    {
        // WebKitGTK without EGL or OpenGL ES (an AppImage on a system without them): libepoxy would abort without a
        // word for someone who started it from the file manager, so first a German message with the package. Then the
        // start goes on: the check follows WebKitGTK's source, a system it is wrong about still works
        let dmabuf = dmabuf_renderer(std::env::var_os("WEBKIT_DISABLE_DMABUF_RENDERER").as_deref());
        let missing = if gl_check(std::env::var_os("DISPOFOLD_GL_CHECK").as_deref()) {
            missing_gl_libraries(gl_needed(dmabuf))
        } else {
            Vec::new()
        };
        if !missing.is_empty() {
            let text = gl_missing_text(&missing, &std::fs::read_to_string("/etc/os-release").unwrap_or_default());
            eprintln!("dispofold: {text}");
            // on the main thread, where the window library then finds GTK set up (a dialog of rfd would set up GTK on
            // a thread of its own, next to the window's)
            if core.selftest.is_none() && gtk::init().is_ok() {
                use gtk::prelude::*;
                let dialog = gtk::MessageDialog::new(None::<&gtk::Window>, gtk::DialogFlags::MODAL, gtk::MessageType::Warning,
                    gtk::ButtonsType::Ok, &text);
                dialog.set_title("Dispofold");
                dialog.run();
                dialog.close();
                while gtk::events_pending() {
                    gtk::main_iteration();
                }
            }
        }
    }

    let mut builder = tauri::Builder::default();
    if core.selftest.is_none() {
        // a second start brings the open window to the front instead
        let c_single = core.clone();
        let mut single = tauri_plugin_single_instance::Builder::new();
        if let Some(id) = std::env::var("FLATPAK_ID").ok().filter(|_| in_flatpak()) {
            single = single.dbus_id(id);
        }
        builder = builder.plugin(single.callback(move |app, _args, _cwd| {
            if let Some(b) = c_single.browser.get() {
                // browser front end: a fresh launch code and the browser again
                if let Err(e) = b.open() {
                    eprintln!("[window] {e}");
                }
                return;
            }
            if let Some(w) = app.get_webview_window("main") {
                let _ = w.unminimize();
                let _ = w.show();
                let _ = w.set_focus();
            }
        }).build());
    }
    #[cfg(target_os = "macos")]
    {
        builder = builder.menu(mac_menu::build);
    }
    let c_scheme = core.clone();
    let c_setup = core.clone();
    let c_run = core.clone();
    let app = builder
        .plugin(tauri_plugin_dialog::init())
        .register_asynchronous_uri_scheme_protocol(SCHEME, move |_ctx, req, responder| {
            let core = c_scheme.clone();
            tauri::async_runtime::spawn(async move {
                let (p, b) = handle(core, Via::Scheme, req).await.into_parts();
                responder.respond(Response::from_parts(p, Cow::<'static, [u8]>::Owned(b)));
            });
        })
        .setup(move |app| {
            let core = c_setup;
            let _ = core.app.set(app.handle().clone());
            #[cfg(target_os = "macos")]
            {
                let core = core.clone();
                quit_request::install(move || core.request_close());
            }
            let program = program_dir(app.handle(), args.program_dir.as_ref());
            if use_browser {
                let state = dirs::state_dir().or_else(dirs::data_local_dir).unwrap_or_else(|| PathBuf::from("."));
                let file = browser::identity_file(&state.join("dispofold"), &program, args.data.as_deref());
                let stored = browser::load_identity(&file);
                let listeners = browser::bind(stored.as_ref().map(|i| i.port))?;
                let id = browser::Identity {
                    name: stored.map(|i| i.name).unwrap_or_else(browser::new_name),
                    port: listeners.v4.local_addr()?.port(),
                };
                browser::save_identity(&file, &id);
                let desktop_id = browser::default_desktop_id();
                let b = Arc::new(browser::Browser::new(&id.name, id.port, browser::launch_dir(desktop_id.as_deref())));
                let _ = core.browser.set(b.clone());
                tauri::async_runtime::spawn(serve_browser(core.clone(), b.clone(), listeners.v4));
                if let Some(v6) = listeners.v6 {
                    tauri::async_runtime::spawn(serve_browser(core.clone(), b, v6));
                }
            }
            let start = if use_browser { format!("{}/__shell/running", OWN.base()) } else { format!("{}/", OWN.base()) };
            let mut b = WebviewWindowBuilder::new(app, "main", WebviewUrl::CustomProtocol(start.parse().unwrap()))
                .title("Dispofold")
                // the window library would swallow every dropped file; without it a file field takes one, and what is
                // dropped elsewhere is a navigation, which on_navigation refuses
                .disable_drag_drop_handler();
            b = if use_browser {
                b.inner_size(420.0, 260.0).resizable(false).center()
            } else {
                // no larger than the work area, so that the title bar stays on a small or scaled screen
                // (1366x768, or 150 % on a projector); the minimum fits such a screen as well
                b.inner_size(1400.0, 900.0).min_inner_size(800.0, 400.0).prevent_overflow().center().zoom_hotkeys_enabled(true)
            };
            b = b
                .on_navigation(|u| {
                    let ok = OWN.navigation_allowed(u);
                    if !ok {
                        eprintln!("[window] navigation blocked");
                    }
                    ok
                });
            if cfg!(not(windows)) {
                // the web view keeps its zoom over a page load, the script of zoom_hotkeys_enabled counts from 100 % again
                b = b.on_page_load(|w, p| {
                    if p.event() == PageLoadEvent::Started {
                        let _ = w.set_zoom(1.0);
                    }
                });
            }
            let dl = core.clone();
            // where each download goes, by its URL: macOS (WKDownload) reports no path when it finishes
            let pending: Arc<Mutex<std::collections::HashMap<String, std::collections::VecDeque<PathBuf>>>> =
                Arc::default();
            b = b.on_download(move |w, ev| {
                match ev {
                    DownloadEvent::Requested { url, destination } => {
                        let name = rules::download_name(Some(destination.as_path()));
                        let _ = std::fs::create_dir_all(&dl.downloads);
                        *destination = rules::unique_path(&dl.downloads, &name, |p| p.exists());
                        pending.lock().unwrap().entry(url.to_string()).or_default().push_back(destination.clone());
                    }
                    DownloadEvent::Finished { url, path, success } => {
                        let chosen = pending.lock().unwrap().get_mut(url.as_str()).and_then(|q| q.pop_front());
                        let file = path.or(chosen);
                        if !success {
                            eprintln!("[window] a download failed");
                        }
                        let _ = w.eval(rules::download_event(success, file.as_deref(), &dl.downloads));
                        if let (true, Some(st), Some(p)) = (success, &dl.selftest, file) {
                            st.downloaded(p);
                        }
                    }
                    _ => {}
                }
                true
            });
            if let Some(st) = &core.selftest {
                b = b.initialization_script(selftest::PAGE_SCRIPT).data_directory(st.webview_dir.clone());
            }
            b.build()?;
            if let Some(st) = &core.selftest {
                st.watchdog(app.handle().clone());
            }
            if let Err(code) = start_launcher(&core, &program, &args) {
                let core = core.clone();
                std::thread::spawn(move || core.fatal(&code));
            } else if let Some(b) = core.browser.get() {
                if let Err(e) = b.open() {
                    eprintln!("[window] {e}");
                }
            }
            Ok(())
        })
        .build(tauri::generate_context!())
        .expect("window start");
    app.run(move |_app, ev| match ev {
        RunEvent::WindowEvent { label, event: WindowEvent::CloseRequested { api, .. }, .. } if label == "main" => {
            api.prevent_close();
            c_run.request_close();
        }
        RunEvent::ExitRequested { code: None, api, .. } => {
            api.prevent_exit();
            c_run.begin_quit();
        }
        RunEvent::Exit => c_run.kill_child(),
        _ => {}
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    fn args(v: &[&str]) -> Result<Args, String> {
        parse_args(v.iter().map(|s| s.to_string()))
    }

    #[test]
    fn the_fixed_password_counts_only_in_the_selftest() {
        let set = |k: &str| (k == "DISPOFOLD_SELFTEST_PASSWORD").then(|| "fixed-password-1".to_string());
        // a normal start, in the window or the browser, with or without a data folder: nothing answers for the user
        for v in [&[][..], &["--data", "d"], &["--window"], &["--browser", "--data", "d"]] {
            assert_eq!(selftest_password(&args(v).unwrap(), set), None, "{v:?}");
        }
        let selftest = args(&["--selftest", "r.json", "--data", "d"]).unwrap();
        assert_eq!(selftest_password(&selftest, set).as_deref(), Some("fixed-password-1"));
        // unset or empty: a random one of 18 bytes (24 characters of base64), another one each time
        for env in [None, Some(String::new())] {
            let random = || selftest_password(&selftest, |_| env.clone()).unwrap();
            assert_eq!(random().len(), 24);
            assert_ne!(random(), random());
        }
    }

    #[test]
    fn selftest_needs_a_data_folder() {
        assert!(args(&[]).is_ok());
        let a = args(&["--selftest", "r.json", "--data", "d"]).unwrap();
        assert_eq!(a.selftest, Some(PathBuf::from("r.json")));
        assert_eq!(a.data, Some(PathBuf::from("d")));
        assert!(args(&["--selftest", "r.json"]).is_err());
        assert!(args(&["--data", "d"]).is_ok());
        assert!(args(&["--window"]).unwrap().window);
        assert!(args(&["--selftest"]).is_err());
        assert!(args(&["--other"]).is_err());
    }

    #[test]
    fn window_and_browser_exclude_each_other() {
        assert!(args(&["--browser"]).unwrap().browser);
        assert!(args(&["--window", "--browser"]).is_err());
        assert!(args(&["--browser", "--window"]).is_err());
    }

    fn front(linux: bool, flatpak: bool, selftest: bool, v: &[&str], software: Option<&str>) -> Front {
        front_end(linux, flatpak, selftest, &args(v).unwrap(), software)
    }

    #[test]
    fn linux_uses_the_window_unless_software_rendering_is_demonstrable() {
        assert_eq!(front(true, false, false, &[], None), Front::Window);
        assert_eq!(front(true, false, false, &[], Some("x")), Front::Browser { software: Some("x".into()) });
        assert_eq!(front(true, false, false, &["--window"], Some("x")), Front::Window);
        assert_eq!(front(true, false, false, &["--browser"], None), Front::Browser { software: None });
        assert_eq!(front(true, false, false, &["--browser"], Some("x")), Front::Browser { software: None });
    }

    #[test]
    fn software_rendering_turns_the_dmabuf_renderer_off_also_for_the_window_of_the_browser_front_end() {
        // no GPU: the program chooses the browser, its small window draws in software like the program window
        assert_eq!(front(true, false, false, &[], Some("no GPU")), Front::Browser { software: Some("no GPU".into()) });
        assert!(dmabuf_off(Some("no GPU"), false));
        // with a GPU, also with --browser, WebKitGTK keeps its accelerated renderer
        assert!(!dmabuf_off(None, false));
        // a value of the user's own stays as it is
        assert!(!dmabuf_off(Some("no GPU"), true));
    }

    #[test]
    fn the_dmabuf_renderer_unless_the_variable_says_otherwise_as_webkit_reads_it() {
        use std::ffi::OsStr;
        assert!(dmabuf_renderer(None));
        assert!(dmabuf_renderer(Some(OsStr::new("0"))));
        assert!(!dmabuf_renderer(Some(OsStr::new("1"))));
        assert!(!dmabuf_renderer(Some(OsStr::new("yes"))));
        // libGLESv2 only for that renderer, libEGL always
        assert_eq!(gl_needed(true), ["libEGL.so.1", "libGLESv2.so.2"]);
        assert_eq!(gl_needed(false), ["libEGL.so.1"]);
    }

    #[test]
    fn the_packages_of_the_gl_libraries_by_the_family_in_os_release() {
        let ubuntu = "NAME=\"Ubuntu\"\nID=ubuntu\nID_LIKE=debian\nVERSION_ID=\"24.04\"\n";
        let mint = "ID=linuxmint\nID_LIKE=\"ubuntu debian\"\n";
        let rocky = "ID=\"rocky\"\nID_LIKE=\"rhel centos fedora\"\n";
        let tumbleweed = "ID=\"opensuse-tumbleweed\"\nID_LIKE=\"opensuse suse\"\n";
        let leap = "ID=\"opensuse-leap\"\nID_LIKE=\"suse opensuse\"\n";
        let families = ["ID=debian\n", ubuntu, mint, "ID=fedora\n", rocky, tumbleweed, leap, "ID=arch\n", ""].map(os_family);
        assert_eq!(families, [Some(0), Some(0), Some(0), Some(1), Some(1), Some(2), Some(2), None, None]);
        // VERSION_ID is no ID
        assert_eq!(os_family("VERSION_ID=fedora\n"), None);
        let text = gl_missing_text(&["libGLESv2.so.2"], ubuntu);
        assert!(text.contains("libGLESv2.so.2") && text.contains("das Paket libgles2 installieren"), "{text}");
        let text = gl_missing_text(&["libEGL.so.1", "libGLESv2.so.2"], "ID=fedora\n");
        assert!(text.contains("die Pakete libglvnd-egl und libglvnd-gles"), "{text}");
        // openSUSE: one package for both
        let text = gl_missing_text(&["libEGL.so.1", "libGLESv2.so.2"], tumbleweed);
        assert!(text.contains("das Paket libglvnd installieren"), "{text}");
        let text = gl_missing_text(&["libGLESv2.so.2"], "ID=arch\n");
        assert!(text.contains("das Paket mit dieser Bibliothek"), "{text}");
        // a hint, not a stop: the check may be wrong on a system that works
        assert!(text.ends_with("Dispofold versucht trotzdem zu starten."), "{text}");
    }

    #[test]
    fn the_check_of_the_gl_libraries_is_off_with_dispofold_gl_check_false() {
        use std::ffi::OsStr;
        assert!(gl_check(None));
        assert!(gl_check(Some(OsStr::new("true"))));
        assert!(!gl_check(Some(OsStr::new("false"))));
        assert!(!gl_check(Some(OsStr::new("FALSE"))));
    }

    #[test]
    fn window_on_other_systems_in_the_flatpak_and_in_the_selftest() {
        for (linux, flatpak, selftest) in [(false, false, false), (true, true, false), (true, false, true)] {
            for v in [&[][..], &["--browser"][..]] {
                assert_eq!(front(linux, flatpak, selftest, v, Some("x")), Front::Window);
            }
        }
    }

    #[test]
    fn the_snap_is_recognized_by_its_name() {
        let env = |name: Option<&'static str>| move |k: &str| (k == "SNAP_NAME").then_some(name).flatten().map(String::from);
        assert!(in_snap(env(Some("dispofold"))));
        assert!(!in_snap(env(Some("firefox"))));
        assert!(!in_snap(env(None)));
    }

    fn dev(tag: &str, entries: &[&str]) -> PathBuf {
        let d = std::env::temp_dir().join(format!("dispofold-dev-{tag}-{}", browser::new_name()));
        std::fs::create_dir_all(&d).unwrap();
        for e in entries {
            let p = d.join(e);
            std::fs::create_dir_all(p.parent().unwrap()).unwrap();
            std::fs::write(p, b"").unwrap();
        }
        d
    }

    fn no_env(_: &str) -> Option<String> {
        None
    }

    #[test]
    fn a_render_node_means_hardware_rendering() {
        let d = dev("gpu", &["dri/card0", "dri/renderD128"]);
        assert_eq!(software_rendering(&d, no_env), None);
        let _ = std::fs::remove_dir_all(d);
    }

    #[test]
    fn without_a_render_node_rendering_is_in_software() {
        // a display-only device such as bochs-drm or simpledrm has a card node but no render node
        for entries in [&["dri/card0"][..], &[][..]] {
            let d = dev("nogpu", entries);
            let why = software_rendering(&d, no_env).unwrap();
            assert!(why.contains("no GPU render node"), "{why}");
            let _ = std::fs::remove_dir_all(d);
        }
        // the NVIDIA driver without its DRM module has no render node
        let d = dev("nvidia", &["nvidiactl"]);
        assert_eq!(software_rendering(&d, no_env), None);
        let _ = std::fs::remove_dir_all(d);
    }

    #[test]
    fn software_rendering_forced_by_the_environment() {
        let d = dev("forced", &["dri/renderD128"]);
        let env = |pairs: &'static [(&'static str, &'static str)]| {
            move |k: &str| pairs.iter().find(|(n, _)| *n == k).map(|(_, v)| v.to_string())
        };
        assert_eq!(software_rendering(&d, env(&[("LIBGL_ALWAYS_SOFTWARE", "1")])).as_deref(), Some("LIBGL_ALWAYS_SOFTWARE is set"));
        assert_eq!(software_rendering(&d, env(&[("LIBGL_ALWAYS_SOFTWARE", "true")])).as_deref(), Some("LIBGL_ALWAYS_SOFTWARE is set"));
        assert_eq!(software_rendering(&d, env(&[("LIBGL_ALWAYS_SOFTWARE", "0")])), None);
        assert_eq!(software_rendering(&d, env(&[("GALLIUM_DRIVER", "llvmpipe")])).as_deref(), Some("GALLIUM_DRIVER=llvmpipe"));
        assert_eq!(software_rendering(&d, env(&[("GALLIUM_DRIVER", "softpipe")])).as_deref(), Some("GALLIUM_DRIVER=softpipe"));
        assert_eq!(software_rendering(&d, env(&[("GALLIUM_DRIVER", "iris")])), None);
        let _ = std::fs::remove_dir_all(d);
    }

    #[cfg(unix)]
    #[test]
    fn a_render_node_the_user_may_not_open_means_software_rendering() {
        use std::os::unix::fs::PermissionsExt;
        let d = dev("denied", &["dri/renderD128"]);
        let node = d.join("dri/renderD128");
        std::fs::set_permissions(&node, std::fs::Permissions::from_mode(0o000)).unwrap();
        // root opens it anyway: then the check cannot show the case
        if std::fs::File::open(&node).is_err() {
            let why = software_rendering(&d, no_env).unwrap();
            assert!(why.contains("no permission"), "{why}");
        }
        let _ = std::fs::remove_dir_all(d);
    }

    /// Minimal HTTP/1.1 backend on a free loopback port: answers each request with the request head it saw as
    /// JSON, plus a Set-Cookie; /redirect-same and /redirect-away answer 302.
    fn echo_backend() -> u16 {
        use std::io::Read;
        let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let port = l.local_addr().unwrap().port();
        std::thread::spawn(move || {
            for s in l.incoming() {
                let mut s = s.unwrap();
                let mut buf = vec![0u8; 65536];
                let n = s.read(&mut buf).unwrap();
                let head = String::from_utf8_lossy(&buf[..n]).to_string();
                let first = head.lines().next().unwrap_or("").to_string();
                let (status, extra) = if first.contains("/redirect-same") {
                    ("302 Found", "Location: /landed\r\n".to_string())
                } else if first.contains("/redirect-away") {
                    ("302 Found", "Location: http://127.0.0.1:9/away\r\n".to_string())
                } else if first.contains("/drop") {
                    // read the request, then close without an answer: a request lost after the connection
                    continue;
                } else if first.contains("/precondition") {
                    ("428 Precondition Required", String::new())
                } else {
                    ("200 OK", String::new())
                };
                let body = serde_json::json!({ "head": head }).to_string();
                let _ = write!(
                    s,
                    "HTTP/1.1 {status}\r\n{extra}Content-Type: application/json\r\nSet-Cookie: k=v\r\nContent-Security-Policy: none\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
                    body.len()
                );
            }
        });
        port
    }

    fn page_request(method: &str, path: &str, headers: &[(&str, &str)]) -> Request<Vec<u8>> {
        let mut b = Request::builder().method(method).uri(format!("dispofold://localhost{path}"));
        for (k, v) in headers {
            b = b.header(*k, *v);
        }
        b.body(Vec::new()).unwrap()
    }

    fn seen_head(r: Response<Vec<u8>>) -> String {
        let v: serde_json::Value = serde_json::from_slice(r.body()).unwrap();
        v["head"].as_str().unwrap().to_lowercase()
    }

    #[test]
    fn proxy_adds_the_session_and_strips_cookies_both_ways() {
        let core = Arc::new(Core::new([9u8; 32], PathBuf::from("."), None));
        let port = echo_backend();
        core.set(Phase::Ready { port, session: "session-of-this-start".into() });
        let r = tauri::async_runtime::block_on(handle(
            core.clone(),
            Via::Scheme,
            page_request("GET", "/api/me?x=1", &[("X-Dispofold-Session", "forged"), ("Cookie", "a=b"), ("Origin", "dispofold://localhost")]),
        ));
        assert_eq!(r.status(), 200);
        assert!(r.headers().get("set-cookie").is_none());
        assert_eq!(r.headers().get("content-security-policy").unwrap(), CSP);
        let head = seen_head(r);
        assert!(head.starts_with("get /api/me?x=1 http/1.1"), "{head}");
        assert!(head.contains("x-dispofold-session: session-of-this-start"));
        assert!(!head.contains("forged"));
        assert!(!head.contains("cookie:"));
        assert!(head.contains(&format!("host: 127.0.0.1:{port}")));
        assert!(head.contains("origin: dispofold://localhost"));
    }

    #[test]
    fn a_428_names_the_headers_that_were_passed_on() {
        let core = Arc::new(Core::new([9u8; 32], PathBuf::from("."), None));
        let port = echo_backend();
        core.set(Phase::Ready { port, session: "session-of-this-start".into() });
        let with = tauri::async_runtime::block_on(handle(
            core.clone(),
            Via::Scheme,
            page_request("POST", "/api/plans/2027-01/precondition", &[("If-Match", "none"), ("Cookie", "a=b")]),
        ));
        assert_eq!(with.status(), 428);
        assert_eq!(with.headers().get("x-dispofold-forwarded").unwrap(), "if-match");
        let without = tauri::async_runtime::block_on(handle(core.clone(), Via::Scheme, page_request("POST", "/api/plans/2027-01/precondition", &[])));
        assert_eq!(without.headers().get("x-dispofold-forwarded").unwrap(), "");
        // no such header on other answers
        let ok = tauri::async_runtime::block_on(handle(core, Via::Scheme, page_request("GET", "/api/me", &[])));
        assert!(ok.headers().get("x-dispofold-forwarded").is_none());
    }

    #[test]
    fn proxy_follows_redirects_only_on_the_same_port() {
        let core = Arc::new(Core::new([9u8; 32], PathBuf::from("."), None));
        let port = echo_backend();
        core.set(Phase::Ready { port, session: "session-of-this-start".into() });
        let same = tauri::async_runtime::block_on(handle(core.clone(), Via::Scheme, page_request("GET", "/redirect-same", &[])));
        assert_eq!(same.status(), 200);
        assert!(seen_head(same).starts_with("get /landed "));
        let away = tauri::async_runtime::block_on(handle(core.clone(), Via::Scheme, page_request("GET", "/redirect-away", &[])));
        assert_eq!(away.status(), 302);
    }

    #[test]
    fn a_failed_send_is_a_restart_only_when_the_connection_failed() {
        let core = Arc::new(Core::new([9u8; 32], PathBuf::from("."), None));
        let port = echo_backend();
        let lost = tauri::async_runtime::block_on(core.proxy.post(format!("http://127.0.0.1:{port}/api/drop")).send()).unwrap_err();
        assert_eq!(send_failed(&lost).status(), 502);
        let closed = std::net::TcpListener::bind("127.0.0.1:0").unwrap().local_addr().unwrap().port();
        let refused = tauri::async_runtime::block_on(core.proxy.post(format!("http://127.0.0.1:{closed}/api/me")).send()).unwrap_err();
        assert_eq!(send_failed(&refused).status(), 503);
    }

    #[test]
    fn a_cut_answer_to_the_picked_folder_is_no_success() {
        let core = Arc::new(Core::new([9u8; 32], PathBuf::from("."), None));
        core.set(Phase::Ready { port: echo_backend(), session: "session-of-this-start".into() });
        let whole = tauri::async_runtime::block_on(allow_folder(&core, Path::new("/folder")));
        assert_eq!(whole.status(), 200);
        assert!(seen_head(whole).starts_with("post /api/files/roots "));
        // a backend whose answer breaks off before its body
        let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        core.set(Phase::Ready { port: l.local_addr().unwrap().port(), session: "session-of-this-start".into() });
        std::thread::spawn(move || {
            use std::io::Read;
            let (mut s, _) = l.accept().unwrap();
            let _ = s.read(&mut [0u8; 65536]).unwrap();
            let _ = write!(s, "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 20\r\n\r\n");
        });
        let cut = tauri::async_runtime::block_on(allow_folder(&core, Path::new("/folder")));
        assert_eq!(cut.status(), 502, "{}", String::from_utf8_lossy(cut.body()));
        let v: serde_json::Value = serde_json::from_slice(cut.body()).unwrap();
        assert_eq!(v["code"], "desktop.requestLost");
    }

    #[test]
    fn a_request_lost_after_the_connection_is_told_from_a_restart() {
        let core = Arc::new(Core::new([9u8; 32], PathBuf::from("."), None));
        let port = echo_backend();
        core.set(Phase::Ready { port, session: "session-of-this-start".into() });
        // connected, then closed without an answer: lost, not a restart
        let lost = tauri::async_runtime::block_on(handle(core.clone(), Via::Scheme, page_request("POST", "/api/drop", &[])));
        // a read is asked again as before
        let read = tauri::async_runtime::block_on(handle(core.clone(), Via::Scheme, page_request("GET", "/api/drop", &[])));
        assert_eq!(read.status(), 503);
        assert_eq!(lost.status(), 502);
        let v: serde_json::Value = serde_json::from_slice(lost.body()).unwrap();
        assert_eq!(v["code"], "desktop.requestLost");
        // nobody listens (the backend is gone): the request never arrived, a restart
        let closed = std::net::TcpListener::bind("127.0.0.1:0").unwrap().local_addr().unwrap().port();
        core.set(Phase::Ready { port: closed, session: "session-of-this-start".into() });
        let gone = tauri::async_runtime::block_on(handle(core, Via::Scheme, page_request("POST", "/api/me", &[])));
        assert_eq!(gone.status(), 503);
        let v: serde_json::Value = serde_json::from_slice(gone.body()).unwrap();
        assert_eq!(v["code"], "desktop.restarting");
    }

    #[test]
    fn api_requests_get_503_restarting_while_the_backend_is_not_ready() {
        let core = Arc::new(Core::new([9u8; 32], PathBuf::from("."), None));
        for p in [Phase::Waiting, Phase::NeedPassword { first_start: false, error: None }] {
            core.set(p);
            let r = tauri::async_runtime::block_on(handle(core.clone(), Via::Scheme, page_request("POST", "/api/plans/2027-01/solve", &[])));
            assert_eq!(r.status(), 503);
            let v: serde_json::Value = serde_json::from_slice(r.body()).unwrap();
            assert_eq!(v["code"], "desktop.restarting");
        }
    }

    fn browser_request(method: &str, path: &str, headers: &[(&str, &str)], body: &str) -> Request<Vec<u8>> {
        let mut b = Request::builder().method(method).uri(path);
        for (k, v) in headers {
            b = b.header(*k, *v);
        }
        b.body(body.as_bytes().to_vec()).unwrap()
    }

    #[test]
    fn browser_listener_checks_host_code_cookie_and_origin() {
        let core = Arc::new(Core::new([9u8; 32], PathBuf::from("."), None));
        let port = echo_backend();
        core.set(Phase::Ready { port, session: "session-of-this-start".into() });
        let b = Arc::new(browser::Browser::new("abcdefghijklmnop", 41234, PathBuf::from(".")));
        let host = "abcdefghijklmnop.localhost:41234";
        let run = |r| tauri::async_runtime::block_on(browser_gate(core.clone(), b.clone(), r));

        // other host names: 421
        assert_eq!(run(browser_request("GET", "/api/me", &[("Host", "127.0.0.1:41234")], "")).status(), 421);
        // no cookie: 401 with the desktop login code
        let r = run(browser_request("GET", "/api/me", &[("Host", host)], ""));
        assert_eq!(r.status(), 401);
        assert!(String::from_utf8_lossy(r.body()).contains("security.desktopLogin"));
        // launch code: once, gives the cookie
        let code = b.mint_code();
        let body = format!(r#"{{"code":"{code}"}}"#);
        let r = run(browser_request("POST", "/__shell/launch", &[("Host", host)], &body));
        assert_eq!(r.status(), 200);
        let cookie = r.headers().get("set-cookie").unwrap().to_str().unwrap().split(';').next().unwrap().to_string();
        assert_eq!(run(browser_request("POST", "/__shell/launch", &[("Host", host)], &body)).status(), 403);
        // with the cookie: forwarded with the session header, without the cookie and the browser origin
        let own = "http://abcdefghijklmnop.localhost:41234";
        let r = run(browser_request("POST", "/api/x", &[("Host", host), ("Cookie", &cookie), ("Origin", own)], "{}"));
        assert_eq!(r.status(), 200);
        let head = seen_head(r);
        assert!(head.contains("x-dispofold-session:"));
        assert!(!head.contains("origin:") && !head.contains("cookie:") && !head.contains("dispofold_s"));
        assert!(head.contains(&format!("host: 127.0.0.1:{port}")));
        // foreign origin: 403 even with the cookie
        let r = run(browser_request("POST", "/api/x", &[("Host", host), ("Cookie", &cookie), ("Origin", "http://evil.example")], "{}"));
        assert_eq!(r.status(), 403);
        // window-only endpoints are not reachable through the listener
        let r = run(browser_request("POST", "/__shell/quit", &[("Host", host), ("Cookie", &cookie)], ""));
        assert_eq!(r.status(), 405);
        let id = core.closing.lock().unwrap().request();
        let r = run(browser_request("POST", &format!("/__shell/close-answer?id={id}&answer=close"), &[("Host", host), ("Cookie", &cookie)], ""));
        assert_eq!(r.status(), 405);
        assert!(!core.quitting.load(Ordering::SeqCst));
    }

    #[test]
    fn the_request_to_end_the_program_is_only_sent_in_the_selftest() {
        let core = Arc::new(Core::new([9u8; 32], PathBuf::from("."), None));
        for name in ["close", "quit-request"] {
            let send = |via| tauri::async_runtime::block_on(handle(core.clone(), via, page_request("POST", &format!("/__shell/selftest/{name}"), &[])));
            assert_eq!(send(Via::Scheme).status(), 404, "{name}");
            assert_eq!(send(Via::Listener).status(), 405, "{name}");
        }
    }

    #[test]
    fn the_page_may_print_on_macos_and_zoom_on_macos_and_linux() {
        let folder = Path::new(env!("CARGO_MANIFEST_DIR")).join("capabilities");
        let mut files: Vec<_> = std::fs::read_dir(&folder).unwrap().map(|f| f.unwrap().file_name()).collect();
        files.sort();
        assert_eq!(files, ["main.json", "zoom.json"]);
        let read = |name: &str| {
            let mut v: serde_json::Value = serde_json::from_slice(&std::fs::read(folder.join(name)).unwrap()).unwrap();
            v.as_object_mut().unwrap().remove("description");
            v
        };
        // no "remote": only the window's own origin
        let print = json!({ "identifier": "main", "platforms": ["macOS"], "windows": ["main"], "permissions": ["core:webview:allow-print"] });
        assert_eq!(read("main.json"), print);
        // not on Windows: the web view there zooms by itself
        let zoom = json!({ "identifier": "zoom", "platforms": ["macOS", "linux"], "windows": ["main"], "permissions": ["core:webview:allow-set-webview-zoom"] });
        assert_eq!(read("zoom.json"), zoom);
        // no capability in the configuration either
        let conf: serde_json::Value = serde_json::from_str(include_str!("../tauri.conf.json")).unwrap();
        assert_eq!(conf["app"]["security"], json!({ "csp": null }));
    }

    #[test]
    fn webview2_message_only_for_the_window_without_the_runtime() {
        assert_eq!(webview_missing(true, Err::<String, ()>(())), Some(WEBVIEW2_MISSING));
        assert_eq!(webview_missing(true, Ok::<String, ()>(String::new())), None);
        assert_eq!(webview_missing(true, Ok::<String, ()>("131.0.2903.70".into())), None);
        assert_eq!(webview_missing(false, Err::<String, ()>(())), None);
    }

    #[cfg(windows)]
    #[test]
    fn program_folder_without_the_verbatim_prefix() {
        assert_eq!(plain_path(PathBuf::from(r"\\?\C:\Users\x\Dispofold")), PathBuf::from(r"C:\Users\x\Dispofold"));
    }

    #[test]
    fn launcher_gets_the_program_folder_data_folder_and_user_options() {
        let a = args(&["--keep-backups", "5", "--data", "/d", "--ready-timeout", "90", "--window"]).unwrap();
        let v: Vec<String> = launcher_args(Path::new("/p/app/l.jar"), Path::new("/p"), &a)
            .into_iter()
            .map(|s| s.to_string_lossy().into_owned())
            .collect();
        assert_eq!(
            v,
            ["-jar", "/p/app/l.jar", "--shell", "--program-dir", "/p", "--data", "/d", "--keep-backups", "5", "--ready-timeout", "90"]
        );
        let plain: Vec<String> = launcher_args(Path::new("/p/app/l.jar"), Path::new("/p"), &args(&[]).unwrap())
            .into_iter()
            .map(|s| s.to_string_lossy().into_owned())
            .collect();
        assert_eq!(plain, ["-jar", "/p/app/l.jar", "--shell", "--program-dir", "/p"]);
        // values are checked; --change-password stays a launcher-only call
        assert!(args(&["--keep-backups", "x"]).is_err());
        assert!(args(&["--keep-backups"]).is_err());
        assert!(args(&["--change-password"]).is_err());
    }

    #[test]
    fn requests_after_starting_are_not_forwarded_to_the_old_port() {
        let core = Arc::new(Core::new([9u8; 32], PathBuf::from("."), None));
        let port = echo_backend();
        core.set(Phase::Ready { port, session: "s1".into() });
        let ok = tauri::async_runtime::block_on(handle(core.clone(), Via::Scheme, page_request("GET", "/api/me", &[])));
        assert_eq!(ok.status(), 200);
        // the launcher reports `starting`: the old port is not used any more, the page gets 503
        core.set(Phase::Waiting);
        let r = tauri::async_runtime::block_on(handle(core.clone(), Via::Scheme, page_request("GET", "/api/me", &[])));
        assert_eq!(r.status(), 503);
    }

    #[test]
    fn webkit_inspector_variables_are_found_for_removal() {
        let keys = ["WEBKIT_INSPECTOR_SERVER", "WEBKIT_INSPECTOR_HTTP_SERVER", "WEBKIT_INSPECTOR_FOO", "webkit_inspector_server",
            "WEBKIT_DISABLE_DMABUF_RENDERER", "PATH", "HOME"];
        let found = inspector_vars(keys.iter().map(std::ffi::OsString::from));
        assert_eq!(found, ["WEBKIT_INSPECTOR_SERVER", "WEBKIT_INSPECTOR_HTTP_SERVER", "WEBKIT_INSPECTOR_FOO", "webkit_inspector_server"]);
    }

    #[test]
    fn page_states_for_the_shell_pages() {
        assert_eq!(state_json(&Phase::Waiting), r#"{"phase":"waiting"}"#);
        let v: serde_json::Value =
            serde_json::from_str(&state_json(&Phase::NeedPassword { first_start: true, error: Some("desktop.password.short".into()) }))
                .unwrap();
        assert_eq!(v["phase"], "needPassword");
        assert_eq!(v["firstStart"], true);
        assert_eq!(v["error"], "desktop.password.short");
        // the port never reaches the page
        assert_eq!(state_json(&Phase::Ready { port: 43210, session: "s".into() }), r#"{"phase":"ready"}"#);
    }
}
