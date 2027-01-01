//! `--selftest <result.json> --data <empty folder>`: runs the real chain (launcher, backend, window) and drives the
//! page through the scheme: open the app, answer the update question with "Nein", see that Beenden asks first and
//! closing the window or ending the program asks while input is not saved, load demo data, plan 2027-01, export JSON through the download path, quit through the interface. Writes `{ok, steps, plan}` and ends with 0 only if every step passed.
//! With DISPOFOLD_SELFTEST_OPEN_EXISTING the data folder is the one an earlier run left: the update path of old data.
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::ffi::OsString;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;
use std::time::{Duration, Instant};
use tauri::http::{Response, StatusCode};
use tauri::{AppHandle, Manager};

/// Steps that must all be present and passed.
const REQUIRED: [&str; 16] =
    ["password requested", "backend verified", "open app", "update question", "edition", "question", "native functions", "window close", "quit request", "keyboard in the question", "demo data", "solve",
        "export", "backup and restore", "quit", "launcher exit"];
/// The run into a fresh data folder (DISPOFOLD_SELFTEST_RESTORE names the backup of an earlier run): no demo data,
/// no planning, the backup is restored instead.
const REQUIRED_RESTORE: [&str; 13] = ["password requested", "backend verified", "open app", "update question", "edition",
    "question", "native functions", "window close", "quit request", "keyboard in the question", "restore into a fresh folder", "quit", "launcher exit"];
/// The run on the data folder of an earlier run (OPEN_EXISTING): its plan instead of the demo data.
const REQUIRED_EXISTING: [&str; 17] = ["password requested", "backend verified", "copy before the update", "open app",
    "update question", "edition", "question", "native functions", "window close", "quit request", "keyboard in the question", "data of the older version", "solve", "export", "backup and restore", "quit", "launcher exit"];
/// Names the backup of an earlier run, restored into a fresh data folder.
const RESTORE: &str = "DISPOFOLD_SELFTEST_RESTORE";
/// Names the result.json of an earlier run, whose data folder is opened (by a newer build, as after an update).
const OPEN_EXISTING: &str = "DISPOFOLD_SELFTEST_OPEN_EXISTING";
/// How long the window may take to start the page script (its first request) once the backend is verified: 6 minutes.
const PAGE_START: Duration = Duration::from_secs(6 * 60);
const TIMEOUT: Duration = Duration::from_secs(20 * 60);

/// Injected only in self-test mode; runs on every page of the own origin and drives the app once.
pub const PAGE_SCRIPT: &str = include_str!("selftest.js");

#[derive(Serialize, Deserialize, Clone)]
pub struct Step {
    pub name: String,
    pub ms: u64,
    pub ok: bool,
    pub detail: String,
}

/// What a run starts from.
enum Start {
    Empty,
    /// The backup of an earlier run to restore into this fresh folder.
    Restore(Vec<u8>),
    Existing(Existing),
}

impl Start {
    fn required(&self) -> &'static [&'static str] {
        match self {
            Start::Empty => &REQUIRED,
            Start::Restore(_) => &REQUIRED_RESTORE,
            Start::Existing(_) => &REQUIRED_EXISTING,
        }
    }
}

/// The data folder of an earlier run as it was before this start.
struct Existing {
    /// The score of the plan the earlier run left (hard, medium, soft).
    plan: Value,
    /// The version the data were last started with (versionen/state.json); none when the file names none.
    written_by: Option<String>,
    /// Whether the answer to the update question is saved (daten/einstellungen.json).
    answered: bool,
    /// The automatic copies there already.
    copies: Vec<String>,
}

impl Existing {
    /// Refuses an earlier result that is not ok or a folder without its data.
    fn read(earlier: &Path, data: &Path) -> Result<Existing, String> {
        let bytes = std::fs::read(earlier).map_err(|e| format!("{OPEN_EXISTING} cannot be read: {e}"))?;
        let v: Value = serde_json::from_slice(&bytes).map_err(|_| format!("{OPEN_EXISTING} is no result of a self-test"))?;
        if v["ok"] != true {
            return Err(format!("{OPEN_EXISTING}: the earlier run is not ok"));
        }
        if !["hard", "medium", "soft"].iter().all(|k| v["plan"][k].is_i64()) {
            return Err(format!("{OPEN_EXISTING}: the earlier run names no plan"));
        }
        if !data.join("daten/db/dispofold.mv.db").is_file() {
            return Err(format!("{OPEN_EXISTING}: --data holds no data of an earlier run"));
        }
        let json = |file: &str| -> Value { std::fs::read(data.join(file)).ok().and_then(|b| serde_json::from_slice(&b).ok()).unwrap_or_default() };
        Ok(Existing {
            plan: v["plan"].clone(),
            written_by: json("versionen/state.json")["lastStarted"].as_str().map(Into::into),
            answered: json("daten/einstellungen.json")["update"]["source"].is_string(),
            copies: automatic_copies(data),
        })
    }
}

/// The automatic copies of the database below daten/sicherungen/ (vor-<version>-<time>), only those that hold one.
fn automatic_copies(data: &Path) -> Vec<String> {
    let Ok(dir) = std::fs::read_dir(data.join("daten/sicherungen")) else { return Vec::new() };
    dir.flatten()
        .filter(|e| e.path().join("dispofold.mv.db").is_file())
        .map(|e| e.file_name().to_string_lossy().into_owned())
        .filter(|n| n.starts_with("vor-"))
        .collect()
}

pub struct SelfTest {
    result: PathBuf,
    pub downloads: PathBuf,
    pub webview_dir: PathBuf,
    pub password: String,
    started: Instant,
    steps: Mutex<Vec<Step>>,
    plan: Mutex<Option<Value>>,
    download: Mutex<Option<PathBuf>>,
    begun: AtomicBool,
    finished: AtomicBool,
    data: PathBuf,
    start: Start,
}

impl SelfTest {
    /// Refuses a data folder that exists and is not empty, with OPEN_EXISTING one without the data of an earlier run;
    /// work files go next to the result file.
    pub fn prepare(result: &Path, data: &Path, password: String, env: impl Fn(&str) -> Option<OsString>) -> Result<SelfTest, String> {
        let existing = match env(OPEN_EXISTING).map(PathBuf::from) {
            Some(_) if env(RESTORE).is_some() => return Err(format!("{OPEN_EXISTING} and {RESTORE} exclude each other")),
            Some(_) if env(crate::SELFTEST_PASSWORD).is_none_or(|p| p.is_empty()) => {
                return Err(format!("{OPEN_EXISTING} needs {}, the password of the earlier run", crate::SELFTEST_PASSWORD))
            }
            Some(earlier) => Some((Existing::read(&earlier, data)?, earlier)),
            None => None,
        };
        if existing.is_none() && data.exists() && std::fs::read_dir(data).map(|mut d| d.next().is_some()).unwrap_or(true) {
            return Err("--data must be a new or empty folder".into());
        }
        let restore = match env(RESTORE) {
            Some(p) => Some(std::fs::read(&p).map_err(|e| format!("{RESTORE} cannot be read: {e}"))?),
            None => None,
        };
        let parent = result.parent().filter(|p| !p.as_os_str().is_empty()).unwrap_or(Path::new("."));
        std::fs::create_dir_all(parent).map_err(|_| "cannot create the result folder".to_string())?;
        if let Some((_, earlier)) = &existing {
            // the earlier result stays what the new one is compared with
            let folder = |p: &Path| std::fs::canonicalize(p).ok();
            if earlier.canonicalize().ok().and_then(|p| folder(p.parent()?)) == folder(parent) {
                return Err("the result file must go into another folder than that of the earlier run".into());
            }
        }
        let work = parent.join("selftest-work");
        if work.exists() {
            return Err("selftest-work next to the result file exists already".into());
        }
        let start = match (existing, restore) {
            (Some((existing, _)), _) => Start::Existing(existing),
            (None, Some(backup)) => Start::Restore(backup),
            (None, None) => Start::Empty,
        };
        Ok(SelfTest {
            result: result.to_path_buf(),
            downloads: work.join("downloads"),
            webview_dir: work.join("webview"),
            password,
            started: Instant::now(),
            steps: Mutex::new(Vec::new()),
            plan: Mutex::new(None),
            download: Mutex::new(None),
            begun: AtomicBool::new(false),
            finished: AtomicBool::new(false),
            data: data.to_path_buf(),
            start,
        })
    }

    pub fn elapsed_ms(&self) -> u64 {
        self.started.elapsed().as_millis() as u64
    }

    pub fn step(&self, name: &str, ok: bool, ms: u64, detail: &str) {
        eprintln!("[selftest] {} {name} ({ms} ms) {detail}", if ok { "PASS" } else { "FAIL" });
        self.steps.lock().unwrap().push(Step { name: name.into(), ms, ok, detail: detail.into() });
    }

    /// The step "launcher" of a start that failed: the code and the text the window would show.
    pub fn start_failed(&self, code: &str, params: &serde_json::Map<String, Value>) {
        self.step("launcher", false, 0, &format!("{code}: {}", crate::rules::message(code, params)));
    }

    pub fn downloaded(&self, p: PathBuf) {
        *self.download.lock().unwrap() = Some(p);
    }

    /// The step "password requested"; false when the run cannot go on.
    pub fn password_requested(&self, first_start: bool) -> bool {
        let (ok, detail) = match (&self.start, first_start) {
            (Start::Existing(_), true) => (false, "first start: the launcher did not find the data of the earlier run"),
            (Start::Existing(_), false) => (true, "data of the earlier run found"),
            (_, true) => (true, "first start"),
            (_, false) => (true, ""),
        };
        self.step("password requested", ok, self.elapsed_ms(), detail);
        ok
    }

    /// The step "copy before the update" on the data of an earlier run, once the backend is ready; `started`: the
    /// version the launcher named.
    pub fn check_copy(&self, started: Option<&str>) {
        if let Start::Existing(x) = &self.start {
            let made: Vec<String> = automatic_copies(&self.data).into_iter().filter(|n| !x.copies.contains(n)).collect();
            let (ok, detail) = copy_check(x.written_by.as_deref(), started, &made);
            self.step("copy before the update", ok, self.elapsed_ms(), &detail);
        }
    }

    /// Ends a run that hangs.
    pub fn watchdog(self: &std::sync::Arc<Self>, app: AppHandle) {
        let st = self.clone();
        let early = self.clone();
        let early_app = app.clone();
        std::thread::spawn(move || loop {
            std::thread::sleep(Duration::from_secs(2));
            if early.finished.load(Ordering::SeqCst) {
                return;
            }
            let verified = early.steps.lock().unwrap().iter().find(|x| x.name == "backend verified").map(|x| x.ms);
            if page_wait_over(verified, early.elapsed_ms()) {
                if let Some(why) = page_not_started(early.begun.load(Ordering::SeqCst)) {
                    early.step("page start", false, early.elapsed_ms(), &why);
                    early.finish(&early_app);
                }
                return;
            }
        });
        std::thread::spawn(move || {
            std::thread::sleep(TIMEOUT);
            st.step("timeout", false, st.elapsed_ms(), "self-test did not finish in time");
            st.finish(&app);
        });
    }

    /// Requests of the page script below /__shell/selftest/.
    pub fn handle(&self, app: &AppHandle, name: &str, body: &[u8]) -> Response<Vec<u8>> {
        let ok = |b: String| Response::builder().status(StatusCode::OK).header("content-type", "application/json").body(b.into_bytes()).unwrap();
        match name {
            "selftest/begin" => {
                let (existing, answered) = match &self.start {
                    Start::Existing(x) => (Some(&x.plan), x.answered),
                    _ => (None, false),
                };
                ok(json!({
                    "run": !self.begun.swap(true, Ordering::SeqCst),
                    "restore": matches!(self.start, Start::Restore(_)),
                    "existing": existing,
                    "answered": answered,
                    "os": std::env::consts::OS,
                })
                .to_string())
            }
            "selftest/keep-backup" => {
                // the backup of this run for the run into a fresh folder: through the shell, not a second download
                // (a Chromium window refuses a second automatic one)
                let saved = std::fs::create_dir_all(&self.downloads)
                    .and_then(|_| std::fs::write(self.downloads.join("selftest.dfsicherung"), body));
                ok(json!({ "kept": saved.is_ok() }).to_string())
            }
            "selftest/close" => {
                // as the user's X does: the window's own close request
                let sent = app.get_webview_window("main").is_some_and(|w| w.close().is_ok());
                ok(json!({ "sent": sent }).to_string())
            }
            "selftest/restore-file" => match &self.start {
                Start::Restore(b) => Response::builder().status(StatusCode::OK).header("content-type", "application/octet-stream").body(b.clone()).unwrap(),
                _ => Response::builder().status(StatusCode::NOT_FOUND).body(Vec::new()).unwrap(),
            },
            "selftest/report" => {
                let v: Value = serde_json::from_slice(body).unwrap_or_default();
                if let Some(why) = unreadable_report(&v, body.len()) {
                    // a report that arrives without its body would otherwise only be missing later (#113)
                    self.step("report not readable", false, self.elapsed_ms(), &why);
                    return ok("{}".into());
                }
                let name = v["name"].as_str().unwrap_or("?");
                let mut passed = v["ok"].as_bool().unwrap_or(false);
                let mut detail = v["detail"].as_str().unwrap_or("").to_string();
                if name == "export" && passed {
                    // the file must have arrived in the download folder and be the exported plan
                    passed = self.check_download(&mut detail);
                }
                if (name == "solve" || name == "restore into a fresh folder") && v["plan"].is_object() {
                    *self.plan.lock().unwrap() = Some(v["plan"].clone());
                }
                self.step(name, passed, v["ms"].as_u64().unwrap_or(0), &detail);
                ok("{}".into())
            }
            _ => {
                // abort: a page step failed, nothing more will come
                self.finish(app);
                ok("{}".into())
            }
        }
    }

    fn check_download(&self, detail: &mut String) -> bool {
        let Some(p) = self.download.lock().unwrap().clone() else {
            *detail = "no file in the download folder".into();
            return false;
        };
        let parsed: Option<Value> = std::fs::read(&p).ok().and_then(|b| serde_json::from_slice(&b).ok());
        match parsed {
            Some(v) if v.is_object() => {
                *detail = format!("{} saved", p.file_name().unwrap_or_default().to_string_lossy());
                true
            }
            _ => {
                *detail = "downloaded file is no JSON object".into();
                false
            }
        }
    }

    /// Writes the result once and ends the program: 0 only if every required step passed.
    pub fn finish(&self, app: &AppHandle) {
        if self.finished.swap(true, Ordering::SeqCst) {
            return;
        }
        let steps = self.steps.lock().unwrap().clone();
        let ok = verdict(&steps, self.start.required());
        let plan = self.plan.lock().unwrap().clone().unwrap_or(Value::Null);
        let out = json!({ "ok": ok, "steps": steps, "plan": plan });
        let written = std::fs::write(&self.result, serde_json::to_string_pretty(&out).unwrap()).is_ok();
        eprintln!("[selftest] {}", if ok && written { "OK" } else { "FAILED" });
        app.exit(if ok && written { 0 } else { 1 });
    }
}

/// Why a report of the page cannot be taken (no name), for the step that says so; none for a readable one.
fn unreadable_report(v: &Value, body_len: usize) -> Option<String> {
    v["name"].as_str().is_none().then(|| format!("report without a name, body of {body_len} bytes"))
}

/// Whether PAGE_START has passed since the backend was verified (at `verified` ms of the run), at `now` ms.
fn page_wait_over(verified: Option<u64>, now: u64) -> bool {
    verified.is_some_and(|v| now.saturating_sub(v) >= PAGE_START.as_millis() as u64)
}

/// Why a window that has not started the page script after PAGE_START is blank, for the step that says so.
fn page_not_started(begun: bool) -> Option<String> {
    (!begun).then(|| {
        "the window did not start the page (blank window). On Linux this is often a desktop portal that does not answer: \
         every call to org.freedesktop.portal.Desktop times out (see the journal of the user session, xdg-desktop-portal). \
         To tell: run again with GIO_USE_NETWORK_MONITOR=base GTK_USE_PORTAL=0; if that passes, the machine's session is the cause, not the package"
            .into()
    })
}

/// The step "copy before the update": the launcher copies the database to daten/sicherungen/vor-<version>-<time> before the
/// first start of a version on data another one was last started with (Supervisor.run), and only then. `made`: the new copies.
fn copy_check(written_by: Option<&str>, started: Option<&str>, made: &[String]) -> (bool, String) {
    let Some(started) = started else { return (false, "the launcher named no version".into()) };
    if written_by == Some(started) {
        return match made {
            [] => (true, format!("data of the same version {started}: no copy needed, none made")),
            _ => (false, format!("data of the same version {started}, yet a copy was made: {}", made.join(", "))),
        };
    }
    let from = written_by.map_or("data that name no version".into(), |v| format!("data of {v}"));
    match made.iter().find(|n| n.starts_with(&format!("vor-{started}-"))) {
        Some(copy) => (true, format!("{from}, first start of {started}: {copy}")),
        None => (false, format!("{from}, first start of {started}: no copy in daten/sicherungen")),
    }
}

fn verdict(steps: &[Step], required: &[&str]) -> bool {
    steps.iter().all(|s| s.ok) && required.iter().all(|r| steps.iter().any(|s| s.name == *r))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_wait_for_the_page_counts_from_the_verified_backend() {
        assert!(!page_wait_over(None, 10_000_000), "no verified backend: the wait has not begun");
        assert!(!page_wait_over(Some(200_000), 200_000 + 359_000));
        assert!(page_wait_over(Some(200_000), 200_000 + 360_000));
    }

    #[test]
    fn a_window_that_never_starts_the_page_is_told_with_its_likely_cause() {
        assert!(page_not_started(true).is_none());
        let why = page_not_started(false).expect("a diagnosis");
        assert!(why.contains("org.freedesktop.portal.Desktop") && why.contains("GTK_USE_PORTAL=0"), "{why}");
    }

    fn s(name: &str, ok: bool) -> Step {
        Step { name: name.into(), ms: 1, ok, detail: String::new() }
    }

    #[test]
    fn passes_only_with_every_required_step_passed() {
        let all: Vec<Step> = REQUIRED.iter().map(|n| s(n, true)).collect();
        assert!(verdict(&all, &REQUIRED));
        let mut failed = all.clone();
        failed[3].ok = false;
        assert!(!verdict(&failed, &REQUIRED));
        assert!(!verdict(&all[..7], &REQUIRED));
        // a step whose report got lost (#113: the edition) is no pass
        let without_edition: Vec<Step> = all.iter().filter(|x| x.name != "edition").cloned().collect();
        assert!(!verdict(&without_edition, &REQUIRED));
        // that the page asks before something is lost, in the real window
        for required in [&REQUIRED[..], &REQUIRED_RESTORE, &REQUIRED_EXISTING] {
            for asked in ["question", "native functions", "window close", "quit request", "keyboard in the question"] {
                let silent: Vec<Step> = required.iter().filter(|n| **n != asked).map(|n| s(n, true)).collect();
                assert_eq!(silent.len(), required.len() - 1);
                assert!(!verdict(&silent, required), "{asked}");
            }
        }
        // the backup and restore on the finished package (#87) is a required step as well
        let without_backup: Vec<Step> = all.iter().filter(|x| x.name != "backup and restore").cloned().collect();
        assert!(!verdict(&without_backup, &REQUIRED));
        // the run into a fresh folder needs its own step, and not the steps of the first run
        let fresh: Vec<Step> = REQUIRED_RESTORE.iter().map(|n| s(n, true)).collect();
        assert!(verdict(&fresh, &REQUIRED_RESTORE));
        assert!(!verdict(&all, &REQUIRED_RESTORE));
        assert!(!verdict(&fresh, &REQUIRED));
        let without_restore: Vec<Step> = fresh.iter().filter(|x| x.name != "restore into a fresh folder").cloned().collect();
        assert!(!verdict(&without_restore, &REQUIRED_RESTORE));
        // the run on the data of an earlier one needs its own steps, not the demo data
        let existing: Vec<Step> = REQUIRED_EXISTING.iter().map(|n| s(n, true)).collect();
        assert!(verdict(&existing, &REQUIRED_EXISTING));
        assert!(!verdict(&all, &REQUIRED_EXISTING));
        assert!(!verdict(&existing, &REQUIRED));
        for lost in ["copy before the update", "data of the older version"] {
            let without: Vec<Step> = existing.iter().filter(|x| x.name != lost).cloned().collect();
            assert!(!verdict(&without, &REQUIRED_EXISTING), "{lost}");
        }
        let mut extra = all.clone();
        extra.push(s("timeout", false));
        assert!(!verdict(&extra, &REQUIRED));
    }

    #[test]
    fn a_report_without_a_name_is_named_as_such() {
        assert!(unreadable_report(&serde_json::from_slice::<Value>(b"").unwrap_or_default(), 0).unwrap().contains("0 bytes"));
        assert!(unreadable_report(&json!({ "name": "edition", "ok": true }), 30).is_none());
    }

    fn folder() -> PathBuf {
        std::env::temp_dir().join(format!("dispofold-st-{}", crate::protocol::random_b64::<6>().replace(['/', '+'], "_")))
    }

    #[test]
    fn a_refused_start_is_reported_with_the_text_of_the_window() {
        let base = folder();
        let st = SelfTest::prepare(&base.join("r.json"), &base.join("data"), String::new(), |_| None).unwrap_or_else(|e| panic!("{e}"));
        let params = serde_json::from_str(r#"{"version":"1.0.0","found":"Stammdaten im Format 5 (bekannt bis 4)"}"#).unwrap();
        st.start_failed("desktop.version.formatNewer", &params);
        let steps = st.steps.lock().unwrap().clone();
        assert!(steps.len() == 1 && steps[0].name == "launcher" && !steps[0].ok);
        let detail = &steps[0].detail;
        assert!(detail.starts_with("desktop.version.formatNewer: ") && detail.contains("Stammdaten im Format 5 (bekannt bis 4)"), "{detail}");
        std::fs::remove_dir_all(&base).unwrap();
    }

    #[test]
    fn refuses_a_data_folder_with_content() {
        let base = folder();
        let data = base.join("data");
        std::fs::create_dir_all(&data).unwrap();
        assert!(SelfTest::prepare(&base.join("r.json"), &data, String::new(), |_| None).is_ok());
        std::fs::write(data.join("x"), "1").unwrap();
        assert!(SelfTest::prepare(&base.join("r.json"), &data, String::new(), |_| None).is_err());
        std::fs::remove_dir_all(&base).unwrap();
    }

    /// What an earlier run leaves: the result in old/result.json and the data in data/.
    fn earlier_run() -> PathBuf {
        let base = folder();
        std::fs::create_dir_all(base.join("old/selftest-work")).unwrap();
        std::fs::create_dir_all(base.join("data/daten/db")).unwrap();
        std::fs::create_dir_all(base.join("data/versionen")).unwrap();
        std::fs::write(base.join("data/daten/db/dispofold.mv.db"), "db").unwrap();
        std::fs::write(base.join("data/versionen/state.json"), r#"{"lastStarted":"0.76.0"}"#).unwrap();
        std::fs::write(base.join("data/daten/einstellungen.json"), r#"{"update":{"source":"","checkOnStart":false}}"#).unwrap();
        std::fs::write(base.join("old/result.json"), r#"{"ok":true,"steps":[],"plan":{"hard":0,"medium":-3,"soft":-120}}"#).unwrap();
        base
    }

    /// A run on the data of `earlier_run`, its result in `result`, with the environment `more` on top.
    fn open_existing(base: &Path, result: &str, more: &[(&str, &str)]) -> Result<SelfTest, String> {
        let old = base.join("old/result.json").into_os_string();
        let env = |k: &str| match more.iter().find(|(name, _)| *name == k) {
            Some((_, v)) => Some(OsString::from(v)).filter(|v| !v.is_empty()),
            None if k == "DISPOFOLD_SELFTEST_OPEN_EXISTING" => Some(old.clone()),
            None if k == "DISPOFOLD_SELFTEST_PASSWORD" => Some("fixed-password-1".into()),
            None => None,
        };
        SelfTest::prepare(&base.join(result), &base.join("data"), String::new(), env)
    }

    #[test]
    fn opens_the_data_of_an_earlier_run() {
        let base = earlier_run();
        let st = open_existing(&base, "new/result.json", &[]).unwrap_or_else(|e| panic!("{e}"));
        assert_eq!(st.start.required(), REQUIRED_EXISTING);
        let Start::Existing(x) = &st.start else { panic!("not the mode of existing data") };
        assert_eq!(x.plan, json!({ "hard": 0, "medium": -3, "soft": -120 }));
        assert_eq!(x.written_by.as_deref(), Some("0.76.0"));
        assert!(x.answered && x.copies.is_empty());
        // the launcher must find the data
        assert!(st.password_requested(false));
        assert!(!st.password_requested(true));
        assert_eq!(st.steps.lock().unwrap().iter().map(|s| s.ok).collect::<Vec<_>>(), [true, false]);

        // the answer never saved, the last version not named (the CI takes it out for a build older than the data)
        std::fs::remove_file(base.join("data/daten/einstellungen.json")).unwrap();
        std::fs::write(base.join("data/versionen/state.json"), "{}").unwrap();
        let st = open_existing(&base, "new/result.json", &[]).unwrap_or_else(|e| panic!("{e}"));
        assert!(matches!(&st.start, Start::Existing(x) if !x.answered && x.written_by.is_none()));
        std::fs::remove_dir_all(&base).unwrap();
    }

    #[test]
    fn refuses_existing_data_it_cannot_judge() {
        let base = earlier_run();
        let refused = |result: &str, more: &[(&str, &str)], why: &str| {
            let e = open_existing(&base, result, more).err().unwrap_or_else(|| panic!("not refused: {why}"));
            assert!(e.contains(why), "{e} instead of {why}");
        };
        refused("new/result.json", &[("DISPOFOLD_SELFTEST_PASSWORD", "")], "DISPOFOLD_SELFTEST_PASSWORD");
        refused("new/result.json", &[("DISPOFOLD_SELFTEST_RESTORE", "b.dfsicherung")], "exclude each other");
        refused("new/result.json", &[("DISPOFOLD_SELFTEST_OPEN_EXISTING", "/nowhere/result.json")], "cannot be read");
        refused("old/result2.json", &[], "another folder");
        for (content, why) in [("no json", "no result"), (r#"{"ok":false,"plan":{"hard":0,"medium":0,"soft":0}}"#, "not ok"),
            (r#"{"ok":true,"plan":null}"#, "no plan"), (r#"{"ok":true,"plan":{"hard":0,"medium":0}}"#, "no plan")] {
            std::fs::write(base.join("old/result.json"), content).unwrap();
            refused("new/result.json", &[], why);
        }
        std::fs::write(base.join("old/result.json"), r#"{"ok":true,"plan":{"hard":0,"medium":0,"soft":0}}"#).unwrap();
        std::fs::remove_file(base.join("data/daten/db/dispofold.mv.db")).unwrap();
        refused("new/result.json", &[], "holds no data");
        std::fs::remove_dir_all(&base).unwrap();
    }

    #[test]
    fn the_copy_before_the_update_is_made_only_by_another_version() {
        let copy = |v: &str| vec![format!("vor-{v}-20270101-120000")];
        assert!(copy_check(Some("0.76.0"), Some("0.77.0"), &copy("0.77.0")).0);
        assert!(copy_check(Some("0.76.0"), Some("0.76.0"), &[]).0);
        assert!(copy_check(None, Some("0.0.0"), &copy("0.0.0")).0, "no version named: a first start as well");
        for (by, started, made) in [(Some("0.76.0"), Some("0.77.0"), vec![]), (Some("0.76.0"), Some("0.77.0"), copy("0.76.0")),
            (Some("0.76.0"), Some("0.76.0"), copy("0.76.0")), (None, Some("0.0.0"), vec![]), (Some("0.76.0"), None, vec![])] {
            assert!(!copy_check(by, started, &made).0, "{by:?} {started:?} {made:?}");
        }
        // the detail names both versions
        let (_, detail) = copy_check(Some("0.76.0"), Some("0.77.0"), &copy("0.77.0"));
        assert!(detail.contains("0.76.0") && detail.contains("vor-0.77.0-20270101-120000"), "{detail}");
    }
}
