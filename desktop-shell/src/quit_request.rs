//! macOS: "Beenden" in the menu (Cmd+Q) and in the Dock send terminate: to the application. Without
//! applicationShouldTerminate: (tao 0.37 has none, so there is no RunEvent::ExitRequested either) it ends at once. That
//! method is added here to tao's delegate: a request of the user goes the way of the window's X, the end of the session
//! (logging out, restarting, shutting down) is never held up.
use crate::close;
use objc2::runtime::{AnyObject, Imp, Sel};
use objc2::{class, ffi, msg_send, rc::Retained, sel};
use std::sync::OnceLock;

/// NSApplicationTerminateReply
const CANCEL: usize = 0;
const NOW: usize = 1;
/// kAEQuitReason (AERegistry.h): "this parameter if present is the reason the quit is being sent", kAEQuitAll,
/// kAEShutDown, kAERestart or kAEReallyLogOut.
const QUIT_REASON: u32 = u32::from_be_bytes(*b"why?");

static ASK: OnceLock<Box<dyn Fn() + Send + Sync>> = OnceLock::new();

/// Adds the method; `ask` is called on its own thread. Main thread only, once the event loop exists.
pub fn install(ask: impl Fn() + Send + Sync + 'static) {
    let _ = ASK.set(Box::new(ask));
    let method: extern "C-unwind" fn(&AnyObject, Sel, *mut AnyObject) -> usize = should_terminate;
    // SAFETY: the types are those of -(NSApplicationTerminateReply)applicationShouldTerminate:(NSApplication *)sender,
    // NSUInteger (Q) with self (@), the selector (:) and one object (@)
    let added = unsafe {
        let app: Retained<AnyObject> = msg_send![class!(NSApplication), sharedApplication];
        let delegate: Option<Retained<AnyObject>> = msg_send![&*app, delegate];
        delegate.is_some_and(|d| {
            let class = std::ptr::from_ref(d.class()).cast_mut();
            let method = std::mem::transmute::<extern "C-unwind" fn(&AnyObject, Sel, *mut AnyObject) -> usize, Imp>(method);
            ffi::class_addMethod(class, sel!(applicationShouldTerminate:), method, c"Q@:@".as_ptr()).as_bool()
        })
    };
    if !added {
        eprintln!("[window] ending the program with Cmd+Q or from the Dock does not ask");
    }
}

extern "C-unwind" fn should_terminate(_: &AnyObject, _: Sel, _: *mut AnyObject) -> usize {
    let Some(ask) = ASK.get().filter(|_| !close::ends_at_once(quit_reasons())) else { return NOW };
    // not from in here: AppKit waits for the answer
    match std::thread::Builder::new().spawn(ask) {
        Ok(_) => CANCEL,
        Err(_) => NOW,
    }
}

/// The reason in the Apple event that is being handled, as its parameter and as its attribute; none without an event.
fn quit_reasons() -> [Option<u32>; 2] {
    // SAFETY: both take an AEKeyword (u32) and give an NSAppleEventDescriptor or nil; typeCodeValue gives an OSType (u32)
    unsafe {
        let manager: Retained<AnyObject> = msg_send![class!(NSAppleEventManager), sharedAppleEventManager];
        let event: Option<Retained<AnyObject>> = msg_send![&*manager, currentAppleEvent];
        let Some(event) = event else { return [None, None] };
        let parameter: Option<Retained<AnyObject>> = msg_send![&*event, paramDescriptorForKeyword: QUIT_REASON];
        let attribute: Option<Retained<AnyObject>> = msg_send![&*event, attributeDescriptorForKeyword: QUIT_REASON];
        [parameter, attribute].map(|d| d.map(|d| msg_send![&*d, typeCodeValue]))
    }
}

/// Self-test: terminate: as the menu and the Dock send it, from the run loop and not from within an event of tao.
/// Main thread only.
pub fn send() {
    // SAFETY: performSelector:withObject:afterDelay: takes a selector, an object or nil and an NSTimeInterval (f64)
    unsafe {
        let app: Retained<AnyObject> = msg_send![class!(NSApplication), sharedApplication];
        let _: () = msg_send![&*app, performSelector: sel!(terminate:), withObject: std::ptr::null::<AnyObject>(), afterDelay: 0.0f64];
    }
}
