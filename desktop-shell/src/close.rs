//! Closing the window (X, Alt+F4, Cmd+Q): the page is asked first, as it knows whether something would be lost (input not
//! saved, a running backup). It answers through POST /__shell/close-answer?id=<n>&answer=<asking|close|stay>:
//! in the address, as an "asking" whose body got lost (#113) would close the window under its question.
use std::time::Duration;

/// How long the page may take to react to a close request. Once it says that it asks the user, there is no limit.
pub const REACTION: Duration = Duration::from_secs(5);

#[derive(Debug, Default, Clone, Copy, PartialEq)]
enum State {
    #[default]
    Idle,
    /// The page has not reacted yet.
    Sent,
    /// The page shows its question.
    Asking,
}

/// What an answer of the page leads to.
#[derive(Debug, PartialEq)]
pub enum Next {
    Quit,
    /// The page asks: its window must be seen.
    Show,
    Nothing,
}

/// The newest close request. Only its answers count: an answer to an earlier one may arrive after it.
#[derive(Debug, Default)]
pub struct Closing {
    id: u64,
    state: State,
}

impl Closing {
    /// A new close request, also while a question is open (the page then answers both with the one question).
    pub fn request(&mut self) -> u64 {
        self.id += 1;
        self.state = State::Sent;
        self.id
    }

    pub fn answer(&mut self, id: u64, answer: &str) -> Next {
        if id != self.id || self.state == State::Idle {
            return Next::Nothing;
        }
        let (state, next) = match answer {
            "asking" => (State::Asking, Next::Show),
            "close" => (State::Idle, Next::Quit),
            "stay" => (State::Idle, Next::Nothing),
            _ => return Next::Nothing,
        };
        self.state = state;
        next
    }

    /// After REACTION: true when the page did not react to this request. The window then closes unasked, and what the
    /// page still answers is too late.
    pub fn give_up(&mut self, id: u64) -> bool {
        let unheard = id == self.id && self.state == State::Sent;
        if unheard {
            self.state = State::Idle;
        }
        unheard
    }
}

/// Whether a request of the system to end the program (macOS: applicationShouldTerminate:) is followed without asking:
/// `reasons` are those named in its Apple event. Any reason, also an unknown one, means that the session ends: that is
/// never held up. The user's own request (Cmd+Q, the Dock) names none.
#[cfg(any(target_os = "macos", test))]
pub fn ends_at_once(reasons: [Option<u32>; 2]) -> bool {
    reasons.iter().any(Option::is_some)
}

/// Id and answer from the address of POST /__shell/close-answer.
pub fn parse(path: &str) -> Option<(u64, &str)> {
    let (id, answer) = path.split_once("?id=")?.1.split_once("&answer=")?;
    Some((id.parse().ok()?, answer))
}

/// Runs in the page: `window.__dispofoldClose` (frontend/src/main.js) gives true, or the promise of the user's answer. A page
/// without it (the shell's own ones, one still loading, an older interface) closes as it did before.
pub fn script(id: u64) -> String {
    format!(
        "(() => {{
  const say = (answer) => fetch(`/__shell/close-answer?id={id}&answer=${{answer}}`, {{ method: 'POST' }});
  const may = window.__dispofoldClose ? window.__dispofoldClose() : true;
  if (may === true) return say('close');
  say('asking');
  return may.then((yes) => say(yes ? 'close' : 'stay'), () => say('close'));
}})()"
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_page_with_nothing_to_lose_closes_at_once() {
        let mut c = Closing::default();
        let id = c.request();
        assert_eq!(c.answer(id, "close"), Next::Quit);
        assert!(!c.give_up(id));
    }

    #[test]
    fn an_open_question_has_no_time_limit_and_decides() {
        let mut c = Closing::default();
        let id = c.request();
        assert_eq!(c.answer(id, "asking"), Next::Show);
        assert!(!c.give_up(id), "the question is open: the window must not close under it");
        assert_eq!(c.answer(id, "stay"), Next::Nothing);
        assert!(!c.give_up(id));
        // asked again, now with OK
        let id = c.request();
        assert_eq!(c.answer(id, "asking"), Next::Show);
        assert_eq!(c.answer(id, "close"), Next::Quit);
    }

    #[test]
    fn a_page_that_does_not_react_is_unheard_only_for_the_newest_request() {
        let mut c = Closing::default();
        let first = c.request();
        let second = c.request();
        assert!(!c.give_up(first), "its time counts anew from the second click");
        assert!(c.give_up(second));
    }

    #[test]
    fn a_question_after_the_time_limit_does_not_bring_the_window_back() {
        let mut c = Closing::default();
        let id = c.request();
        assert!(c.give_up(id));
        // the page wakes up while the program already ends
        assert_eq!(c.answer(id, "asking"), Next::Nothing);
    }

    #[test]
    fn late_unknown_and_unasked_answers_do_nothing() {
        let mut c = Closing::default();
        assert_eq!(c.answer(0, "close"), Next::Nothing, "nobody asked");
        let first = c.request();
        assert_eq!(c.answer(first, "asking"), Next::Show);
        let second = c.request();
        // Abbrechen for the first question arrives after the second request
        for (id, answer) in [(first, "stay"), (first, "close"), (first, "asking"), (second, "?")] {
            assert_eq!(c.answer(id, answer), Next::Nothing, "{id} {answer}");
        }
        assert_eq!(c.answer(second, "asking"), Next::Show);
        assert_eq!(c.answer(second, "close"), Next::Quit);
        assert_eq!(c.answer(second, "close"), Next::Nothing, "answered already");
    }

    #[test]
    fn a_request_of_the_system_asks_unless_the_session_ends() {
        // Cmd+Q sends no Apple event, the Dock one without a reason: the user ends the program
        assert!(!ends_at_once([None, None]));
        // logging out, restarting, shutting down, "quit all": as a parameter or an attribute of the event
        for reason in [b"rlgo", b"rest", b"shut", b"quia", b"new!"].map(|r| u32::from_be_bytes(*r)) {
            assert!(ends_at_once([Some(reason), None]));
            assert!(ends_at_once([None, Some(reason)]));
        }
    }

    #[test]
    fn the_script_answers_with_the_id_of_its_request() {
        let s = script(7);
        assert!(s.contains("fetch(`/__shell/close-answer?id=7&answer=${answer}`, { method: 'POST' })"), "{s}");
        assert_eq!(parse("/__shell/close-answer?id=7&answer=asking"), Some((7, "asking")));
        for wrong in ["/__shell/close-answer", "/__shell/close-answer?id=x&answer=close", "/__shell/close-answer?id=7"] {
            assert_eq!(parse(wrong), None, "{wrong}");
        }
    }
}
