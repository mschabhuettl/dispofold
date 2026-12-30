//! `--selftest <result.json> --data <empty folder>`: runs the real chain (launcher, backend, window) and drives the
//! page through the scheme: open the app, answer the update question with "Nein", see that Beenden asks first, load demo data, plan 2027-01,
//! export JSON through the download path, quit through the interface. Writes `{ok, steps, plan}` and ends with 0 only if every step passed.
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;
use std::time::{Duration, Instant};
use tauri::http::{Response, StatusCode};
use tauri::AppHandle;

/// Steps that must all be present and passed.
const REQUIRED: [&str; 12] =
    ["password requested", "backend verified", "open app", "update question", "edition", "question", "demo data", "solve",
        "export", "backup and restore", "quit", "launcher exit"];
/// The run into a fresh data folder (DISPOFOLD_SELFTEST_RESTORE names the backup of an earlier run): no demo data,
/// no planning, the backup is restored instead.
const REQUIRED_RESTORE: [&str; 9] = ["password requested", "backend verified", "open app", "update question", "edition", "question",
    "restore into a fresh folder", "quit", "launcher exit"];
/// How long the window may take to start the page script (its first request) once the backend is verified.
const PAGE_START: Duration = Duration::from_secs(180);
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
    /// The backup of an earlier run to restore into this fresh folder.
    restore: Option<Vec<u8>>,
}

impl SelfTest {
    /// Refuses a data folder that exists and is not empty; work files go next to the result file.
    pub fn prepare(result: &Path, data: &Path) -> Result<SelfTest, String> {
        if data.exists() && std::fs::read_dir(data).map(|mut d| d.next().is_some()).unwrap_or(true) {
            return Err("--data must be a new or empty folder".into());
        }
        let restore = match std::env::var_os("DISPOFOLD_SELFTEST_RESTORE") {
            Some(p) => Some(std::fs::read(&p).map_err(|e| format!("DISPOFOLD_SELFTEST_RESTORE cannot be read: {e}"))?),
            None => None,
        };
        let parent = result.parent().filter(|p| !p.as_os_str().is_empty()).unwrap_or(Path::new("."));
        std::fs::create_dir_all(parent).map_err(|_| "cannot create the result folder".to_string())?;
        let work = parent.join("selftest-work");
        if work.exists() {
            return Err("selftest-work next to the result file exists already".into());
        }
        Ok(SelfTest {
            result: result.to_path_buf(),
            downloads: work.join("downloads"),
            webview_dir: work.join("webview"),
            password: crate::protocol::random_b64::<18>(),
            started: Instant::now(),
            steps: Mutex::new(Vec::new()),
            plan: Mutex::new(None),
            download: Mutex::new(None),
            begun: AtomicBool::new(false),
            finished: AtomicBool::new(false),
            restore,
        })
    }

    pub fn elapsed_ms(&self) -> u64 {
        self.started.elapsed().as_millis() as u64
    }

    pub fn step(&self, name: &str, ok: bool, ms: u64, detail: &str) {
        eprintln!("[selftest] {} {name} ({ms} ms) {detail}", if ok { "PASS" } else { "FAIL" });
        self.steps.lock().unwrap().push(Step { name: name.into(), ms, ok, detail: detail.into() });
    }

    pub fn downloaded(&self, p: PathBuf) {
        *self.download.lock().unwrap() = Some(p);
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
            "selftest/begin" => ok(json!({ "run": !self.begun.swap(true, Ordering::SeqCst), "restore": self.restore.is_some() }).to_string()),
            "selftest/keep-backup" => {
                // the backup of this run for the run into a fresh folder: through the shell, not a second download
                // (a Chromium window refuses a second automatic one)
                let saved = std::fs::create_dir_all(&self.downloads)
                    .and_then(|_| std::fs::write(self.downloads.join("selftest.dfsicherung"), body));
                ok(json!({ "kept": saved.is_ok() }).to_string())
            }
            "selftest/restore-file" => match &self.restore {
                Some(b) => Response::builder().status(StatusCode::OK).header("content-type", "application/octet-stream").body(b.clone()).unwrap(),
                None => Response::builder().status(StatusCode::NOT_FOUND).body(Vec::new()).unwrap(),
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
        let ok = verdict(&steps, self.restore.is_some());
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

fn verdict(steps: &[Step], restore_run: bool) -> bool {
    let required: &[&str] = if restore_run { &REQUIRED_RESTORE } else { &REQUIRED };
    steps.iter().all(|s| s.ok) && required.iter().all(|r| steps.iter().any(|s| s.name == *r))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_wait_for_the_page_counts_from_the_verified_backend() {
        assert!(!page_wait_over(None, 10_000_000), "no verified backend: the wait has not begun");
        assert!(!page_wait_over(Some(200_000), 200_000 + 179_000));
        assert!(page_wait_over(Some(200_000), 200_000 + 180_000));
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
        assert!(verdict(&all, false));
        let mut failed = all.clone();
        failed[3].ok = false;
        assert!(!verdict(&failed, false));
        assert!(!verdict(&all[..7], false));
        // a step whose report got lost (#113: the edition) is no pass
        let without_edition: Vec<Step> = all.iter().filter(|x| x.name != "edition").cloned().collect();
        assert!(!verdict(&without_edition, false));
        // that the page asks before something is lost, in the real window
        for (required, restore) in [(&REQUIRED[..], false), (&REQUIRED_RESTORE[..], true)] {
            let silent: Vec<Step> = required.iter().filter(|n| **n != "question").map(|n| s(n, true)).collect();
            assert_eq!(silent.len(), required.len() - 1);
            assert!(!verdict(&silent, restore));
        }
        // the backup and restore on the finished package (#87) is a required step as well
        let without_backup: Vec<Step> = all.iter().filter(|x| x.name != "backup and restore").cloned().collect();
        assert!(!verdict(&without_backup, false));
        // the run into a fresh folder needs its own step, and not the steps of the first run
        let fresh: Vec<Step> = REQUIRED_RESTORE.iter().map(|n| s(n, true)).collect();
        assert!(verdict(&fresh, true));
        assert!(!verdict(&all, true));
        assert!(!verdict(&fresh, false));
        let without_restore: Vec<Step> = fresh.iter().filter(|x| x.name != "restore into a fresh folder").cloned().collect();
        assert!(!verdict(&without_restore, true));
        let mut extra = all.clone();
        extra.push(s("timeout", false));
        assert!(!verdict(&extra, false));
    }

    #[test]
    fn a_report_without_a_name_is_named_as_such() {
        assert!(unreadable_report(&serde_json::from_slice::<Value>(b"").unwrap_or_default(), 0).unwrap().contains("0 bytes"));
        assert!(unreadable_report(&json!({ "name": "edition", "ok": true }), 30).is_none());
    }

    #[test]
    fn refuses_a_data_folder_with_content() {
        let base = std::env::temp_dir().join(format!("dispofold-st-{}", crate::protocol::random_b64::<6>().replace(['/', '+'], "_")));
        let data = base.join("data");
        std::fs::create_dir_all(&data).unwrap();
        assert!(SelfTest::prepare(&base.join("r.json"), &data).is_ok());
        std::fs::write(data.join("x"), "1").unwrap();
        assert!(SelfTest::prepare(&base.join("r.json"), &data).is_err());
        std::fs::remove_dir_all(&base).unwrap();
    }
}
