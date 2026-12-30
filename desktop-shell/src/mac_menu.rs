//! macOS: Tauri's default menu (tauri 2.12.5, menu.rs, Menu::default) with German labels. The items are the predefined
//! ones: what they do and their keys come from their kind and not from the label, so "Dispofold beenden" (Cmd+Q) sends
//! terminate: as before, which quit_request.rs answers.

#[derive(Clone, Copy, Debug, PartialEq)]
enum Item {
    Separator,
    About,
    Services,
    Hide,
    HideOthers,
    Quit,
    CloseWindow,
    Undo,
    Redo,
    Cut,
    Copy,
    Paste,
    SelectAll,
    Fullscreen,
    Minimize,
    Zoom,
}
use Item::*;

/// By these Tauri finds the menu that lists the windows and the one with the search (init_app_menu).
#[derive(Clone, Copy, Debug, PartialEq)]
enum Role {
    Plain,
    Window,
    Help,
}

type Entry = (Item, &'static str);

/// The menus in their order, each with its items and their labels.
const MENUS: &[(Role, &str, &[Entry])] = &[
    (Role::Plain, "Dispofold", &[
        (About, "Über Dispofold"),
        (Separator, ""),
        (Services, "Dienste"),
        (Separator, ""),
        (Hide, "Dispofold ausblenden"),
        (HideOthers, "Andere ausblenden"),
        (Separator, ""),
        (Quit, "Dispofold beenden"),
    ]),
    (Role::Plain, "Ablage", &[(CloseWindow, "Fenster schließen")]),
    (Role::Plain, "Bearbeiten", &[
        (Undo, "Widerrufen"),
        (Redo, "Wiederholen"),
        (Separator, ""),
        (Cut, "Ausschneiden"),
        (Copy, "Kopieren"),
        (Paste, "Einsetzen"),
        (SelectAll, "Alles auswählen"),
    ]),
    (Role::Plain, "Darstellung", &[(Fullscreen, "Vollbild ein/aus")]),
    (Role::Window, "Fenster", &[(Minimize, "Im Dock ablegen"), (Zoom, "Zoomen"), (Separator, ""), (CloseWindow, "Fenster schließen")]),
    (Role::Help, "Hilfe", &[]),
];

#[cfg(target_os = "macos")]
pub fn build(app: &tauri::AppHandle) -> tauri::Result<tauri::menu::Menu<tauri::Wry>> {
    use tauri::menu::{AboutMetadata, Menu, PredefinedMenuItem as P, Submenu, HELP_SUBMENU_ID, WINDOW_SUBMENU_ID};
    let menu = Menu::new(app)?;
    for (role, title, items) in MENUS {
        let submenu = match role {
            Role::Plain => Submenu::new(app, title, true),
            Role::Window => Submenu::with_id(app, WINDOW_SUBMENU_ID, title, true),
            Role::Help => Submenu::with_id(app, HELP_SUBMENU_ID, title, true),
        }?;
        for (item, label) in *items {
            let label = Some(*label);
            submenu.append(&match item {
                Separator => P::separator(app),
                About => {
                    let (info, bundle) = (app.package_info(), &app.config().bundle);
                    P::about(app, label, Some(AboutMetadata {
                        name: Some(info.name.clone()),
                        version: Some(info.version.to_string()),
                        copyright: bundle.copyright.clone(),
                        authors: bundle.publisher.clone().map(|p| vec![p]),
                        ..Default::default()
                    }))
                }
                Services => P::services(app, label),
                Hide => P::hide(app, label),
                HideOthers => P::hide_others(app, label),
                Quit => P::quit(app, label),
                CloseWindow => P::close_window(app, label),
                Undo => P::undo(app, label),
                Redo => P::redo(app, label),
                Cut => P::cut(app, label),
                Copy => P::copy(app, label),
                Paste => P::paste(app, label),
                SelectAll => P::select_all(app, label),
                Fullscreen => P::fullscreen(app, label),
                Minimize => P::minimize(app, label),
                Zoom => P::maximize(app, label),
            }?)?;
        }
        menu.append(&submenu)?;
    }
    Ok(menu)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_labels_are_german() {
        let labels: Vec<(&str, Vec<&str>)> = MENUS.iter()
            .map(|(_, title, items)| (*title, items.iter().filter(|(i, _)| *i != Separator).map(|(_, l)| *l).collect()))
            .collect();
        assert_eq!(labels, [
            ("Dispofold", vec!["Über Dispofold", "Dienste", "Dispofold ausblenden", "Andere ausblenden", "Dispofold beenden"]),
            ("Ablage", vec!["Fenster schließen"]),
            ("Bearbeiten", vec!["Widerrufen", "Wiederholen", "Ausschneiden", "Kopieren", "Einsetzen", "Alles auswählen"]),
            ("Darstellung", vec!["Vollbild ein/aus"]),
            ("Fenster", vec!["Im Dock ablegen", "Zoomen", "Fenster schließen"]),
            ("Hilfe", vec![]),
        ]);
    }

    #[test]
    fn the_items_are_those_of_the_default_menu() {
        let items: Vec<(Role, Vec<Item>)> = MENUS.iter().map(|(role, _, items)| (*role, items.iter().map(|(i, _)| *i).collect())).collect();
        assert_eq!(items, [
            (Role::Plain, vec![About, Separator, Services, Separator, Hide, HideOthers, Separator, Quit]),
            (Role::Plain, vec![CloseWindow]),
            (Role::Plain, vec![Undo, Redo, Separator, Cut, Copy, Paste, SelectAll]),
            (Role::Plain, vec![Fullscreen]),
            (Role::Window, vec![Minimize, Zoom, Separator, CloseWindow]),
            (Role::Help, vec![]),
        ]);
    }
}
