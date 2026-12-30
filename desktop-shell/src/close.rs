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

    /// Takes an answer of the page; true: end the program.
    pub fn answer(&mut self, id: u64, answer: &str) -> bool {
        if id != self.id || self.state == State::Idle {
            return false;
        }
        self.state = match answer {
            "asking" => State::Asking,
            "close" | "stay" => State::Idle,
            _ => return false,
        };
        answer == "close"
    }

    /// Whether the page did not react to this request, to be asked after REACTION: then the window closes unasked.
    pub fn unheard(&self, id: u64) -> bool {
        id == self.id && self.state == State::Sent
    }
}

/// Id and answer from the address of POST /__shell/close-answer.
pub fn parse(path: &str) -> Option<(u64, &str)> {
    let (id, answer) = path.split_once("?id=")?.1.split_once("&answer=")?;
    Some((id.parse().ok()?, answer))
}

/// Runs in the page: `window.__dispofoldClose` (frontend/src/main.js) gives true, or the promise of the user's answer. A page
/// without it (the shell's own ones, an older interface) has nothing to lose and closes.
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
        assert!(c.unheard(id));
        assert!(c.answer(id, "close"));
        assert!(!c.unheard(id));
    }

    #[test]
    fn an_open_question_has_no_time_limit_and_decides() {
        let mut c = Closing::default();
        let id = c.request();
        assert!(!c.answer(id, "asking"));
        assert!(!c.unheard(id), "the question is open: the window must not close under it");
        assert!(!c.answer(id, "stay"));
        assert!(!c.unheard(id));
        // asked again, now with OK
        let id = c.request();
        assert!(!c.answer(id, "asking"));
        assert!(c.answer(id, "close"));
    }

    #[test]
    fn a_page_that_does_not_react_is_unheard_only_for_the_newest_request() {
        let mut c = Closing::default();
        let first = c.request();
        let second = c.request();
        assert!(!c.unheard(first), "its time counts anew from the second click");
        assert!(c.unheard(second));
    }

    #[test]
    fn late_unknown_and_unasked_answers_do_nothing() {
        let mut c = Closing::default();
        assert!(!c.answer(0, "close"), "nobody asked");
        let first = c.request();
        assert!(!c.answer(first, "asking"));
        let second = c.request();
        // Abbrechen for the first question arrives after the second request
        assert!(!c.answer(first, "stay"));
        assert!(!c.answer(first, "close"));
        assert!(!c.answer(second, "?"));
        assert!(c.unheard(second));
        assert!(!c.answer(second, "asking"));
        assert!(c.answer(second, "close"));
        assert!(!c.answer(second, "close"), "answered already");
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
