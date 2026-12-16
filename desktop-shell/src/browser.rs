//! Linux browser front end: the same proxy behind a loopback HTTP listener on `<name>.localhost:<port>`, entered
//! with a one-time launch code from a mode-600 launch file, then held by a host-only session cookie that is
//! separate from the backend secret.
use base64::engine::general_purpose::URL_SAFE_NO_PAD as B64URL;
use base64::Engine;
use hmac::{Hmac, Mac};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::ffi::OsString;
use std::path::{Path, PathBuf};
use std::process::Command;
use std::sync::Mutex;
use std::time::{Duration, Instant};

pub const COOKIE: &str = "dispofold_s";
const CODE_LIFETIME: Duration = Duration::from_secs(60);

/// Host name and port of one installation and data folder, kept so that the origin (and localStorage) survives.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct Identity {
    pub name: String,
    pub port: u16,
}

pub struct Browser {
    pub host: String,
    session: String,
    code: Mutex<Option<(String, Instant)>>,
    launch_dir: PathBuf,
}

/// File in the state folder that holds the identity for this program and data folder.
pub fn identity_file(state_dir: &Path, program: &Path, data: Option<&Path>) -> PathBuf {
    let mut h = Sha256::new();
    h.update(program.to_string_lossy().as_bytes());
    h.update(b"|");
    h.update(data.map(|d| d.to_string_lossy().into_owned()).unwrap_or_default().as_bytes());
    let key: String = h.finalize().iter().take(8).map(|b| format!("{b:02x}")).collect();
    state_dir.join(format!("browser-{key}.json"))
}

/// Random 16-character lowercase name for the host `<name>.localhost`.
pub fn new_name() -> String {
    crate::protocol::random_bytes::<16>().iter().map(|b| (b'a' + b % 26) as char).collect()
}

pub fn load_identity(file: &Path) -> Option<Identity> {
    let id: Identity = serde_json::from_slice(&std::fs::read(file).ok()?).ok()?;
    let valid = id.name.len() == 16 && id.name.bytes().all(|b| b.is_ascii_lowercase());
    valid.then_some(id)
}

/// Name and port are what keeps other local users off the session's host: folder 700 and file 600, also where an
/// older version left them readable.
pub fn save_identity(file: &Path, id: &Identity) {
    if let Some(dir) = file.parent() {
        let _ = std::fs::create_dir_all(dir);
        set_mode(dir, 0o700);
    }
    let _ = std::fs::write(file, serde_json::to_vec(id).unwrap());
    set_mode(file, 0o600);
}

#[cfg(unix)]
fn set_mode(path: &Path, mode: u32) {
    use std::os::unix::fs::PermissionsExt;
    let _ = std::fs::set_permissions(path, std::fs::Permissions::from_mode(mode));
}

#[cfg(not(unix))]
fn set_mode(_: &Path, _: u32) {}

/// Listeners of the browser front end: 127.0.0.1 and [::1] on the same port. Browsers try `<name>.localhost` on
/// ::1 first, so the shell must hold that address too, or another local user could listen there and catch the
/// launch code and the cookie. The stored port is used if both are free, else a new port.
pub struct Listeners {
    pub v4: std::net::TcpListener,
    pub v6: Option<std::net::TcpListener>,
}

pub fn bind(preferred: Option<u16>) -> std::io::Result<Listeners> {
    let mut candidates: Vec<u16> = preferred.filter(|p| *p != 0).into_iter().collect();
    candidates.extend(std::iter::repeat_n(0, 20));
    let mut last = std::io::Error::other("no free port");
    for c in candidates {
        let v4 = match std::net::TcpListener::bind(("127.0.0.1", c)) {
            Ok(l) => l,
            Err(e) => {
                last = e;
                continue;
            }
        };
        let port = v4.local_addr()?.port();
        match std::net::TcpListener::bind(("::1", port)) {
            Ok(v6) => return Ok(Listeners { v4, v6: Some(v6) }),
            // no IPv6 loopback on this machine: nobody can listen there either
            Err(e) if matches!(e.kind(), std::io::ErrorKind::AddrNotAvailable | std::io::ErrorKind::Unsupported) => {
                return Ok(Listeners { v4, v6: None })
            }
            Err(e) => last = e, // [::1]:port taken by someone else: try another port
        }
    }
    Err(last)
}

fn equal(a: &str, b: &str) -> bool {
    // constant time through the HMAC comparison
    let mut m = Hmac::<Sha256>::new_from_slice(b"compare").unwrap();
    m.update(a.as_bytes());
    let mut n = Hmac::<Sha256>::new_from_slice(b"compare").unwrap();
    n.update(b.as_bytes());
    n.verify_slice(&m.finalize().into_bytes()).is_ok()
}

impl Browser {
    pub fn new(name: &str, port: u16, launch_dir: PathBuf) -> Browser {
        Browser {
            host: format!("{name}.localhost:{port}"),
            session: B64URL.encode(crate::protocol::random_bytes::<32>()),
            code: Mutex::new(None),
            launch_dir,
        }
    }

    pub fn origin(&self) -> String {
        format!("http://{}", self.host)
    }

    /// Requests for any other host name (DNS rebinding, other local names) are refused with 421.
    pub fn host_ok(&self, host: Option<&str>) -> bool {
        host == Some(self.host.as_str())
    }

    /// A present Origin must be our own; the proxy drops it afterwards (the backend knows only the window origins).
    pub fn origin_ok(&self, origin: Option<&str>) -> bool {
        origin.is_none_or(|o| o == self.origin())
    }

    pub fn cookie_ok(&self, cookie_header: Option<&str>) -> bool {
        cookie_header
            .into_iter()
            .flat_map(|h| h.split(';'))
            .filter_map(|c| c.trim().split_once('='))
            .any(|(k, v)| k == COOKIE && equal(v, &self.session))
    }

    pub fn set_cookie(&self) -> String {
        format!("{COOKIE}={}; HttpOnly; SameSite=Strict; Path=/", self.session)
    }

    /// New one-time code; an older one is no longer valid.
    pub fn mint_code(&self) -> String {
        let c = B64URL.encode(crate::protocol::random_bytes::<24>());
        *self.code.lock().unwrap() = Some((c.clone(), Instant::now()));
        c
    }

    /// True once for the current code within its lifetime.
    pub fn take_code(&self, given: &str) -> bool {
        self.take_code_at(given, Instant::now())
    }

    fn take_code_at(&self, given: &str, now: Instant) -> bool {
        let mut slot = self.code.lock().unwrap();
        match slot.as_ref() {
            Some((c, at)) if equal(c, given) => {
                let fresh = now.duration_since(*at) <= CODE_LIFETIME;
                *slot = None;
                fresh
            }
            _ => false,
        }
    }

    /// Writes the launch file (readable only by the user) that sends the browser to the launch page with the code
    /// in the fragment; the code never appears in a command line.
    pub fn write_launch_file(&self, dir: &Path) -> std::io::Result<PathBuf> {
        let code = self.mint_code();
        let url = format!("{}/__shell/launch#{code}", self.origin());
        let html = format!(
            "<!doctype html><html lang=\"de\"><head><meta charset=\"utf-8\"><title>Dispofold</title>\
             <meta http-equiv=\"refresh\" content=\"0;url={url}\"></head>\
             <body><a href=\"{url}\">Dispofold öffnen</a></body></html>"
        );
        std::fs::create_dir_all(dir)?;
        let file = dir.join("dispofold-start.html");
        let _ = std::fs::remove_file(&file);
        write_private(&file, html.as_bytes())?;
        Ok(file)
    }

    /// Mints a code, writes the launch file and opens the browser with it.
    pub fn open(&self) -> Result<(), String> {
        let file = self.write_launch_file(&self.launch_dir).map_err(|e| format!("launch file: {}", e.kind()))?;
        open_browser(&file)
    }
}

#[cfg(unix)]
fn write_private(file: &Path, bytes: &[u8]) -> std::io::Result<()> {
    use std::io::Write;
    use std::os::unix::fs::OpenOptionsExt;
    let mut f = std::fs::OpenOptions::new().write(true).create_new(true).mode(0o600).open(file)?;
    f.write_all(bytes)
}

#[cfg(not(unix))]
fn write_private(file: &Path, bytes: &[u8]) -> std::io::Result<()> {
    std::fs::write(file, bytes)
}

/// Folder for the launch file that the default browser can read: snap and flatpak browsers see neither /run/user
/// nor hidden folders in home, but they read their own per-user folder.
pub fn launch_dir(desktop_id: Option<&str>) -> PathBuf {
    let home = dirs::home_dir().unwrap_or_else(|| PathBuf::from("."));
    if let Some(id) = desktop_id {
        // snap desktop ids look like firefox_firefox.desktop, chromium_chromium.desktop
        if let Some((snap, _)) = id.split_once('_') {
            // the snap's own common folder (created by snapd on first use; creating it earlier is harmless)
            if Path::new("/snap/bin").join(snap).exists() {
                return home.join("snap").join(snap).join("common").join("dispofold");
            }
        }
        let app = id.trim_end_matches(".desktop");
        let flatpak = home.join(".var").join("app").join(app);
        if flatpak.is_dir() {
            return flatpak.join("cache").join("dispofold");
        }
    }
    dirs::runtime_dir().or_else(dirs::cache_dir).unwrap_or(home).join("dispofold")
}

/// Variables that an AppImage's AppRun and its GTK hook point into the image.
const APPIMAGE_VARS: [&str; 6] = [
    "GTK_PATH",
    "GTK_EXE_PREFIX",
    "GTK_IM_MODULE_FILE",
    "GIO_MODULE_DIR",
    "GSETTINGS_SCHEMA_DIR",
    "GDK_PIXBUF_MODULE_FILE",
];

/// Environment for a program of the system started from an AppImage (`APPIMAGE` set), so that the system's browser
/// loads no GTK or GIO modules and libraries of the image: without the variables above and any other variable that
/// points into `$APPDIR`, and without the `$APPDIR` entries of `PATH`, `XDG_DATA_DIRS` and `LD_LIBRARY_PATH` (the
/// user's own entries stay; a list left empty goes). Without `GTK_THEME` when the GTK hook set it: it sets
/// `$APPIMAGE_GTK_THEME` or else `Adwaita:dark` or `Adwaita:light` over what the user had, so such a value is taken
/// as the hook's (another value stays). None outside an AppImage.
pub fn appimage_free_env(env: Vec<(OsString, OsString)>) -> Option<Vec<(OsString, OsString)>> {
    if !env.iter().any(|(k, _)| k == "APPIMAGE") {
        return None;
    }
    let appdir = env.iter().find(|(k, v)| k == "APPDIR" && !v.is_empty()).map(|(_, v)| PathBuf::from(v));
    let inside = |p: &Path| appdir.as_deref().is_some_and(|d| p.starts_with(d));
    let hook_theme = |v: &OsString| {
        v == "Adwaita:dark" || v == "Adwaita:light" || env.iter().any(|(k, t)| k == "APPIMAGE_GTK_THEME" && t == v)
    };
    Some(
        env.iter()
            .filter_map(|(k, v)| {
                if APPIMAGE_VARS.iter().any(|n| k == n) || (k == "GTK_THEME" && hook_theme(v)) {
                    return None;
                }
                if k == "PATH" || k == "XDG_DATA_DIRS" || k == "LD_LIBRARY_PATH" {
                    let kept: Vec<_> =
                        std::env::split_paths(v).filter(|p| !p.as_os_str().is_empty() && !inside(p)).collect();
                    if kept.is_empty() {
                        return None;
                    }
                    return Some((k.clone(), std::env::join_paths(kept).ok()?));
                }
                (!inside(Path::new(v))).then(|| (k.clone(), v.clone()))
            })
            .collect(),
    )
}

/// Working folders for a program of the system started from an AppImage, the first that exists: the folder the
/// AppImage was started from (`OWD`, which its runtime sets only when it mounts the image with FUSE), else the
/// program's own working folder `cwd` (the start folder when the image was extracted, APPIMAGE_EXTRACT_AND_RUN), else
/// the home folder; never one in `$APPDIR` (the image's mount, which a browser working there would keep busy, and which
/// is gone when the program ends), nor a relative one. Empty outside an AppImage: the working folder stays as it is.
pub fn appimage_work_dirs(env: &[(OsString, OsString)], cwd: Option<&Path>) -> Vec<PathBuf> {
    if !env.iter().any(|(k, _)| k == "APPIMAGE") {
        return Vec::new();
    }
    let get = |name: &str| env.iter().find(|(k, v)| k == name && !v.is_empty()).map(|(_, v)| PathBuf::from(v));
    let appdir = get("APPDIR");
    [get("OWD"), cwd.map(Path::to_path_buf), get("HOME")]
        .into_iter()
        .flatten()
        .filter(|d| d.is_absolute() && !appdir.as_deref().is_some_and(|a| d.starts_with(a)))
        .collect()
}

/// A program of the system, in an AppImage with [`appimage_free_env`] and in a folder of [`appimage_work_dirs`].
fn system_command(program: &str) -> Command {
    let mut cmd = Command::new(program);
    let vars: Vec<_> = std::env::vars_os().collect();
    let cwd = std::env::current_dir().ok();
    if let Some(dir) = appimage_work_dirs(&vars, cwd.as_deref()).into_iter().find(|d| d.is_dir()) {
        cmd.current_dir(dir);
    }
    if let Some(env) = appimage_free_env(vars) {
        cmd.env_clear().envs(env);
    }
    cmd
}

pub fn default_desktop_id() -> Option<String> {
    let out = system_command("xdg-settings").args(["get", "default-web-browser"]).output().ok()?;
    let id = String::from_utf8_lossy(&out.stdout).trim().to_string();
    (!id.is_empty()).then_some(id)
}

/// Exec line of a desktop entry, split into words (field codes removed).
fn desktop_exec(id: &str) -> Option<Vec<String>> {
    let mut dirs_list = vec![dirs::data_dir()?];
    let sys = std::env::var("XDG_DATA_DIRS").unwrap_or_else(|_| "/usr/local/share:/usr/share".into());
    dirs_list.extend(sys.split(':').map(PathBuf::from));
    dirs_list.push(PathBuf::from("/var/lib/snapd/desktop"));
    for d in dirs_list {
        let Ok(text) = std::fs::read_to_string(d.join("applications").join(id)) else { continue };
        let exec = text
            .lines()
            .skip_while(|l| l.trim() != "[Desktop Entry]")
            .find_map(|l| l.strip_prefix("Exec="))?;
        let words: Vec<String> = exec
            .split_whitespace()
            .filter(|w| !w.starts_with('%'))
            .map(|w| w.trim_matches('"').to_string())
            .collect();
        return (!words.is_empty()).then_some(words);
    }
    None
}

pub fn is_chromium_family(id_or_cmd: &str) -> bool {
    let s = id_or_cmd.to_ascii_lowercase();
    ["chromium", "chrome", "brave", "microsoft-edge", "msedge", "vivaldi"].iter().any(|n| s.contains(n))
}

/// Command that opens the launch file: $BROWSER if set, else the default browser's own command (Chromium family
/// in app mode), else xdg-open.
pub fn browser_command(file: &Path, env_browser: Option<String>, desktop_id: Option<&str>) -> Vec<String> {
    let url = format!("file://{}", file.display());
    if let Some(b) = env_browser.filter(|b| !b.trim().is_empty()) {
        let mut words: Vec<String> = b.split(':').next().unwrap_or("").split_whitespace().map(String::from).collect();
        words.push(file.display().to_string());
        return words;
    }
    if let Some(mut exec) = desktop_id.and_then(desktop_exec) {
        if desktop_id.is_some_and(is_chromium_family) || is_chromium_family(&exec[0]) {
            exec.push(format!("--app={url}"));
        } else {
            exec.push(url);
        }
        return exec;
    }
    vec!["xdg-open".into(), file.display().to_string()]
}

pub fn open_browser(file: &Path) -> Result<(), String> {
    let id = default_desktop_id();
    let cmd = browser_command(file, std::env::var("BROWSER").ok(), id.as_deref());
    eprintln!("[window] opening the browser: {}", cmd[0]);
    // the child's PATH also finds the program: in an AppImage the system's xdg-open, not the image's
    system_command(&cmd[0])
        .args(&cmd[1..])
        .stdin(std::process::Stdio::null())
        .spawn()
        .map(|mut child| {
            // reap it when it ends (a browser that hands over to a running instance ends at once)
            std::thread::spawn(move || child.wait());
        })
        .map_err(|e| format!("browser: {}", e.kind()))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tmp(tag: &str) -> PathBuf {
        let d = std::env::temp_dir().join(format!("dispofold-{tag}-{}", new_name()));
        std::fs::create_dir_all(&d).unwrap();
        d
    }

    #[test]
    fn host_must_match_exactly() {
        let b = Browser::new("abcdefghijklmnop", 41234, PathBuf::from("."));
        assert!(b.host_ok(Some("abcdefghijklmnop.localhost:41234")));
        assert!(!b.host_ok(Some("abcdefghijklmnop.localhost")));
        assert!(!b.host_ok(Some("127.0.0.1:41234")));
        assert!(!b.host_ok(Some("localhost:41234")));
        assert!(!b.host_ok(Some("evil.example:41234")));
        assert!(!b.host_ok(Some("ABCDEFGHIJKLMNOP.localhost:41234")));
        assert!(!b.host_ok(None));
    }

    #[test]
    fn origin_must_be_own_when_present() {
        let b = Browser::new("abcdefghijklmnop", 41234, PathBuf::from("."));
        assert!(b.origin_ok(None));
        assert!(b.origin_ok(Some("http://abcdefghijklmnop.localhost:41234")));
        assert!(!b.origin_ok(Some("http://evil.localhost:41234")));
        assert!(!b.origin_ok(Some("null")));
    }

    #[test]
    fn session_cookie_is_checked_and_host_only() {
        let b = Browser::new("abcdefghijklmnop", 41234, PathBuf::from("."));
        let set = b.set_cookie();
        assert!(set.contains("HttpOnly") && set.contains("SameSite=Strict") && set.contains("Path=/"));
        assert!(!set.to_ascii_lowercase().contains("domain="));
        let value = set.split(';').next().unwrap();
        assert!(b.cookie_ok(Some(value)));
        assert!(b.cookie_ok(Some(&format!("theme=dark; {value}; x=1"))));
        assert!(!b.cookie_ok(None));
        assert!(!b.cookie_ok(Some("dispofold_s=wrong")));
        assert!(!b.cookie_ok(Some(&value.replace(COOKIE, "other"))));
        // a new start has another session value
        let other = Browser::new("abcdefghijklmnop", 41234, PathBuf::from("."));
        assert!(!other.cookie_ok(Some(value)));
    }

    #[test]
    fn launch_code_works_once_and_expires() {
        let b = Browser::new("abcdefghijklmnop", 41234, PathBuf::from("."));
        let c = b.mint_code();
        assert!(!b.take_code("wrong"));
        assert!(b.take_code(&c), "first use");
        assert!(!b.take_code(&c), "reuse");
        let old = b.mint_code();
        let new = b.mint_code();
        assert!(!b.take_code(&old), "replaced by a newer code");
        assert!(b.take_code(&new));
        let late = b.mint_code();
        let at = b.code.lock().unwrap().as_ref().unwrap().1;
        assert!(!b.take_code_at(&late, at + Duration::from_secs(61)), "expired");
        assert!(!b.take_code(&late), "expired code is gone");
    }

    #[cfg(unix)]
    #[test]
    fn launch_file_is_private_and_carries_the_code_only_in_the_fragment() {
        use std::os::unix::fs::PermissionsExt;
        let dir = tmp("launch");
        let b = Browser::new("abcdefghijklmnop", 41234, dir.clone());
        let f = b.write_launch_file(&dir).unwrap();
        assert_eq!(std::fs::metadata(&f).unwrap().permissions().mode() & 0o777, 0o600);
        let html = std::fs::read_to_string(&f).unwrap();
        let code = b.code.lock().unwrap().as_ref().unwrap().0.clone();
        assert!(html.contains(&format!("http://abcdefghijklmnop.localhost:41234/__shell/launch#{code}")));
        // written again (second start): still private, old code invalid
        let f2 = b.write_launch_file(&dir).unwrap();
        assert_eq!(std::fs::metadata(&f2).unwrap().permissions().mode() & 0o777, 0o600);
        assert!(!b.take_code(&code));
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn identity_is_kept_per_program_and_data_folder() {
        let dir = tmp("state");
        let a = identity_file(&dir, Path::new("/usr/lib/Dispofold"), None);
        let b = identity_file(&dir, Path::new("/usr/lib/Dispofold"), Some(Path::new("/srv/daten")));
        assert_ne!(a, b);
        assert_eq!(a, identity_file(&dir, Path::new("/usr/lib/Dispofold"), None));
        assert_eq!(load_identity(&a), None);
        let id = Identity { name: new_name(), port: 41234 };
        assert!(id.name.len() == 16 && id.name.bytes().all(|c| c.is_ascii_lowercase()));
        save_identity(&a, &id);
        assert_eq!(load_identity(&a), Some(id));
        std::fs::write(&b, r#"{"name":"Bad.Name","port":1}"#).unwrap();
        assert_eq!(load_identity(&b), None);
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[cfg(unix)]
    #[test]
    fn identity_file_and_folder_are_private() {
        use std::os::unix::fs::PermissionsExt;
        let mode = |p: &Path| std::fs::metadata(p).unwrap().permissions().mode() & 0o777;
        let top = tmp("private");
        let dir = top.join("dispofold");
        let file = identity_file(&dir, Path::new("/usr/lib/Dispofold"), None);
        save_identity(&file, &Identity { name: new_name(), port: 41234 });
        assert_eq!(mode(&dir), 0o700);
        assert_eq!(mode(&file), 0o600);
        // written by an older version under the usual umask: tightened on the next save
        std::fs::set_permissions(&dir, std::fs::Permissions::from_mode(0o755)).unwrap();
        std::fs::set_permissions(&file, std::fs::Permissions::from_mode(0o644)).unwrap();
        let id = Identity { name: new_name(), port: 41235 };
        save_identity(&file, &id);
        assert_eq!(mode(&dir), 0o700);
        assert_eq!(mode(&file), 0o600);
        assert_eq!(load_identity(&file), Some(id));
        std::fs::remove_dir_all(&top).unwrap();
    }

    #[test]
    fn bind_takes_the_stored_port_if_free_on_both_loopbacks() {
        let first = bind(None).unwrap();
        let port = first.v4.local_addr().unwrap().port();
        if let Some(v6) = &first.v6 {
            assert_eq!(v6.local_addr().unwrap().port(), port);
            assert!(v6.local_addr().unwrap().ip().is_loopback());
        }
        // taken: a new port
        let other = bind(Some(port)).unwrap();
        assert_ne!(other.v4.local_addr().unwrap().port(), port);
        drop(first);
        let again = bind(Some(port)).unwrap();
        assert_eq!(again.v4.local_addr().unwrap().port(), port);
        assert!(again.v4.local_addr().unwrap().ip().is_loopback());
    }

    #[test]
    fn a_squatter_on_ipv6_loopback_moves_the_port() {
        // someone else listens on [::1]:port; the shell must not use that port
        let Ok(squat) = std::net::TcpListener::bind(("::1", 0)) else { return }; // no IPv6 here
        let port = squat.local_addr().unwrap().port();
        let l = bind(Some(port)).unwrap();
        assert_ne!(l.v4.local_addr().unwrap().port(), port);
        assert!(l.v6.is_some());
    }

    #[test]
    fn browser_command_never_carries_the_code() {
        let f = Path::new("/run/user/1000/dispofold/dispofold-start.html");
        assert_eq!(browser_command(f, Some("my-browser --new".into()), None), vec!["my-browser", "--new", f.to_str().unwrap()]);
        assert_eq!(browser_command(f, None, Some("does-not-exist.desktop")), vec!["xdg-open", f.to_str().unwrap()]);
        assert!(is_chromium_family("google-chrome.desktop"));
        assert!(is_chromium_family("chromium_chromium.desktop"));
        assert!(is_chromium_family("/usr/bin/brave-browser-stable"));
        assert!(!is_chromium_family("firefox_firefox.desktop"));
        assert!(!is_chromium_family("org.kde.falkon.desktop"));
    }

    #[test]
    fn launch_dir_for_snap_and_flatpak_browsers() {
        // without such folders the user's runtime folder is used
        let d = launch_dir(Some("nonexistent_nonexistent.desktop"));
        assert!(d.ends_with("dispofold"));
        assert!(!d.to_string_lossy().contains("/snap/nonexistent"));
    }

    fn env(pairs: &[(&str, &str)]) -> Vec<(OsString, OsString)> {
        pairs.iter().map(|(k, v)| (OsString::from(k), OsString::from(v))).collect()
    }

    #[test]
    fn outside_an_appimage_the_environment_is_left_alone() {
        assert_eq!(appimage_free_env(env(&[("PATH", "/usr/bin"), ("GTK_PATH", "/opt/gtk")])), None);
    }

    #[test]
    fn a_child_of_an_appimage_gets_no_gtk_gio_or_library_paths_of_the_image() {
        let d = "/tmp/.mount_DispoXy";
        let got = appimage_free_env(env(&[
            ("APPIMAGE", "/home/u/Dispofold.AppImage"),
            ("APPDIR", d),
            ("HOME", "/home/u"),
            ("PATH", &format!("{d}/usr/bin:/usr/local/bin:/usr/bin")),
            ("XDG_DATA_DIRS", &format!("{d}/usr/share:/usr/share:/usr/local/share")),
            ("LD_LIBRARY_PATH", &format!("{d}/usr/lib:/opt/mine/lib")),
            ("GTK_PATH", &format!("{d}//usr/lib/x86_64-linux-gnu/gtk-3.0")),
            ("GTK_EXE_PREFIX", &format!("{d}//usr")),
            ("GTK_IM_MODULE_FILE", &format!("{d}//usr/lib/gtk-3.0/3.0.0/immodules.cache")),
            ("GIO_MODULE_DIR", &format!("{d}/usr/lib/gio/modules")),
            ("GSETTINGS_SCHEMA_DIR", &format!("{d}//usr/share/glib-2.0/schemas")),
            ("GDK_PIXBUF_MODULE_FILE", &format!("{d}//usr/lib/gdk-pixbuf-2.0/2.10.0/loaders.cache")),
            // not named, but pointing into the image (also from the GTK hook)
            ("GTK_DATA_PREFIX", d),
            ("GI_TYPELIB_PATH", &format!("{d}/usr/lib/girepository-1.0")),
            ("LANG", "de_AT.UTF-8"),
        ]))
        .unwrap();
        assert_eq!(
            got,
            env(&[
                ("APPIMAGE", "/home/u/Dispofold.AppImage"),
                ("HOME", "/home/u"),
                ("PATH", "/usr/local/bin:/usr/bin"),
                ("XDG_DATA_DIRS", "/usr/share:/usr/local/share"),
                // the user's own library folder stays
                ("LD_LIBRARY_PATH", "/opt/mine/lib"),
                ("LANG", "de_AT.UTF-8"),
            ])
        );
    }

    #[test]
    fn a_path_list_only_inside_the_image_is_dropped_and_a_neighbour_folder_is_kept() {
        let got = appimage_free_env(env(&[
            ("APPIMAGE", "/a/D.AppImage"),
            ("APPDIR", "/tmp/.mount_D"),
            ("XDG_DATA_DIRS", "/tmp/.mount_D/usr/share"),
            ("LD_LIBRARY_PATH", "/tmp/.mount_D/usr/lib:/tmp/.mount_D/usr/lib64"),
            ("PATH", "/tmp/.mount_Dother/bin:/usr/bin"),
        ]))
        .unwrap();
        assert_eq!(got, env(&[("APPIMAGE", "/a/D.AppImage"), ("PATH", "/tmp/.mount_Dother/bin:/usr/bin")]));
    }

    #[test]
    fn without_appdir_the_named_variables_still_go() {
        let got = appimage_free_env(env(&[("APPIMAGE", "/a/D.AppImage"), ("GIO_MODULE_DIR", "/x"), ("PATH", "/usr/bin")]));
        assert_eq!(got.unwrap(), env(&[("APPIMAGE", "/a/D.AppImage"), ("PATH", "/usr/bin")]));
    }

    #[test]
    fn the_theme_the_gtk_hook_set_goes_a_theme_of_the_user_stays() {
        let base = [("APPIMAGE", "/a/D.AppImage"), ("APPDIR", "/tmp/.mount_D")];
        let with = |more: &[(&str, &str)]| appimage_free_env(env(&[&base[..], more].concat())).unwrap();
        // the hook sets Adwaita with the variant of the desktop, or what APPIMAGE_GTK_THEME says
        assert_eq!(with(&[("GTK_THEME", "Adwaita:dark")]), env(&base[..1]));
        assert_eq!(with(&[("GTK_THEME", "Adwaita:light")]), env(&base[..1]));
        assert_eq!(
            with(&[("APPIMAGE_GTK_THEME", "Mint-Y"), ("GTK_THEME", "Mint-Y")]),
            env(&[base[0], ("APPIMAGE_GTK_THEME", "Mint-Y")])
        );
        // without the hook the user's own theme stays
        assert_eq!(with(&[("GTK_THEME", "Mint-Y")]), env(&[base[0], ("GTK_THEME", "Mint-Y")]));
        // outside an AppImage nothing changes
        assert_eq!(appimage_free_env(env(&[("GTK_THEME", "Adwaita:dark")])), None);
    }

    #[test]
    fn a_child_of_an_appimage_starts_in_the_folder_the_appimage_was_started_from_else_at_home() {
        let paths = |v: &[&str]| v.iter().map(PathBuf::from).collect::<Vec<_>>();
        let base = [("APPIMAGE", "/a/D.AppImage"), ("APPDIR", "/tmp/.mount_D"), ("HOME", "/home/u")];
        let owd = env(&[&base[..], &[("OWD", "/home/u/Dienstplan")]].concat());
        let here = Some(Path::new("/home/u/Dienstplan"));
        // mounted with FUSE: the runtime names the start folder in OWD
        assert_eq!(appimage_work_dirs(&owd, None), paths(&["/home/u/Dienstplan", "/home/u"]));
        // extracted (APPIMAGE_EXTRACT_AND_RUN, no FUSE): no OWD, the program's own working folder
        assert_eq!(appimage_work_dirs(&env(&base), here), paths(&["/home/u/Dienstplan", "/home/u"]));
        // a working folder in the image falls back to home
        assert_eq!(appimage_work_dirs(&env(&base), Some(Path::new("/tmp/.mount_D/usr"))), paths(&["/home/u"]));
        assert_eq!(appimage_work_dirs(&env(&base), None), paths(&["/home/u"]));
        // never a folder in the image (its mount ends with the program), nor a relative or empty one
        let inside = env(&[&base[..], &[("OWD", "/tmp/.mount_D/usr")]].concat());
        assert_eq!(appimage_work_dirs(&inside, None), paths(&["/home/u"]));
        let relative = env(&[base[0], ("OWD", "rel"), ("HOME", "")]);
        assert_eq!(appimage_work_dirs(&relative, Some(Path::new("rel"))), paths(&[]));
        // outside an AppImage: the working folder as it is
        assert_eq!(appimage_work_dirs(&env(&[("OWD", "/x"), ("HOME", "/home/u")]), here), paths(&[]));
    }
}
