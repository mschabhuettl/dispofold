package app.dispofold.desktop.launcher;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.io.Console;
import java.util.Arrays;
import java.util.Map;

import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;
import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * For {@code --change-password}: Swing dialogs when a display exists, else stderr and the console. The password with
 * {@code firstStart} false is the current one, with true the new one (typed twice, checked while typing).
 */
final class SystemUi implements Ui {

    /** Same as DatabaseKey.MIN_PASSWORD_LENGTH, which the app enforces for a new database. */
    static final int MIN_LENGTH = 12;
    private static final String TITLE = "Dispofold";
    static final String WARNING = "Dispofold verschlüsselt alle Daten mit diesem Passwort. "
            + "Ohne das Passwort sind die Daten verloren, es gibt keine Wiederherstellung.";

    private final boolean gui = !GraphicsEnvironment.isHeadless();

    @Override
    public void info(String code, String text) {
        System.err.println(text);
        if (gui) {
            onEdt(() -> JOptionPane.showMessageDialog(null, text, TITLE, JOptionPane.INFORMATION_MESSAGE));
        }
    }

    @Override
    public void warn(String code, Map<String, Object> params, String text) {
        System.err.println(text);
        if (gui) {
            onEdt(() -> JOptionPane.showMessageDialog(null, text, TITLE, JOptionPane.WARNING_MESSAGE));
        }
    }

    @Override
    public void fail(String code, Map<String, Object> params, String text) {
        System.err.println(text);
        if (gui) {
            onEdt(() -> JOptionPane.showMessageDialog(null, text, TITLE, JOptionPane.ERROR_MESSAGE));
        }
    }

    @Override
    public String password(boolean firstStart, boolean retry) {
        return gui ? dialog(firstStart, retry) : console(firstStart, retry);
    }

    private String dialog(boolean firstStart, boolean retry) {
        String[] result = new String[1];
        onEdt(() -> {
            String problem = retry ? "Das Passwort ist falsch." : null;
            while (true) {
                JPasswordField first = new JPasswordField(24);
                JPasswordField second = new JPasswordField(24);
                JPanel panel = new JPanel();
                panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
                if (problem != null) {
                    add(panel, new JLabel(problem));
                }
                JLabel live = new JLabel(html(liveCheck(first.getPassword(), second.getPassword())));
                if (firstStart) {
                    add(panel, new JLabel("<html><body style='width:320px'>Neues Passwort festlegen"
                            + " (mindestens " + MIN_LENGTH + " Zeichen).<br><b>" + WARNING + "</b></body></html>"));
                    add(panel, new JLabel("Neues Passwort:"));
                    add(panel, first);
                    add(panel, new JLabel("Neues Passwort wiederholen:"));
                    add(panel, second);
                    add(panel, live);
                    DocumentListener typed = new DocumentListener() {
                        @Override
                        public void insertUpdate(DocumentEvent e) {
                            live.setText(html(liveCheck(first.getPassword(), second.getPassword())));
                        }

                        @Override
                        public void removeUpdate(DocumentEvent e) {
                            insertUpdate(e);
                        }

                        @Override
                        public void changedUpdate(DocumentEvent e) {
                            insertUpdate(e);
                        }
                    };
                    first.getDocument().addDocumentListener(typed);
                    second.getDocument().addDocumentListener(typed);
                } else {
                    add(panel, new JLabel("Bisheriges Passwort:"));
                    add(panel, first);
                }
                char echo = first.getEchoChar();
                JCheckBox show = new JCheckBox("Passwort anzeigen");
                show.addActionListener(e -> {
                    first.setEchoChar(show.isSelected() ? (char) 0 : echo);
                    second.setEchoChar(show.isSelected() ? (char) 0 : echo);
                });
                add(panel, show);
                focusWhenShown(first);
                int choice = JOptionPane.showConfirmDialog(null, panel, TITLE, JOptionPane.OK_CANCEL_OPTION,
                        JOptionPane.PLAIN_MESSAGE);
                if (choice != JOptionPane.OK_OPTION) {
                    return;
                }
                char[] a = first.getPassword();
                problem = check(firstStart, a, second.getPassword());
                if (problem == null) {
                    result[0] = new String(a);
                    return;
                }
            }
        });
        return result[0];
    }

    /** Adds a component to the column, aligned left, with a small gap above. */
    private static void add(JPanel panel, JComponent c) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        c.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 0, 0, 0));
        panel.add(c);
    }

    private static String html(String lines) {
        return "<html>" + lines.replace("\n", "<br>") + "</html>";
    }

    /** The dialog opens with the cursor in the password field, not on its buttons. */
    private static void focusWhenShown(JComponent field) {
        field.addAncestorListener(new AncestorListener() {
            @Override
            public void ancestorAdded(AncestorEvent e) {
                field.requestFocusInWindow();
                field.removeAncestorListener(this);
            }

            @Override
            public void ancestorRemoved(AncestorEvent e) {
            }

            @Override
            public void ancestorMoved(AncestorEvent e) {
            }
        });
    }

    /** While a new password is typed: its length against the minimum, and whether the repeat matches (two lines). */
    static String liveCheck(char[] a, char[] b) {
        String length = a.length >= MIN_LENGTH
                ? "Länge passt: " + a.length + " Zeichen (mindestens " + MIN_LENGTH + ")."
                : "Noch zu kurz: " + a.length + " von mindestens " + MIN_LENGTH + " Zeichen.";
        String repeat = b.length == 0 ? "Wiederholung: noch leer."
                : Arrays.equals(a, b) ? "Wiederholung stimmt überein." : "Wiederholung stimmt noch nicht überein.";
        return length + "\n" + repeat;
    }

    private static String console(boolean firstStart, boolean retry) {
        Console c = System.console();
        if (c == null) {
            System.err.println("Kein Passwort: kein Fenster und keine Konsole. Bitte DISPOFOLD_PASSWORD setzen.");
            return null;
        }
        if (retry) {
            c.printf("Das Passwort ist falsch.%n");
        }
        if (firstStart) {
            c.printf("Neues Passwort festlegen (mindestens %d Zeichen).%n%s%n", MIN_LENGTH, WARNING);
        }
        for (int attempt = 0; attempt < 5; attempt++) {
            char[] a = c.readPassword(firstStart ? "Neues Passwort: " : "Bisheriges Passwort: ");
            if (a == null) {
                return null;
            }
            char[] b = firstStart ? c.readPassword("Neues Passwort wiederholen: ") : a;
            String problem = check(firstStart, a, b == null ? new char[0] : b);
            if (problem == null) {
                return new String(a);
            }
            c.printf("%s%n", problem);
        }
        return null;
    }

    /** Null if acceptable, else the German reason. */
    static String check(boolean firstStart, char[] a, char[] b) {
        String s = new String(a);
        if (s.isEmpty()) {
            return "Bitte ein Passwort eingeben.";
        }
        if (s.contains("\n") || s.contains("\r")) {
            return "Das Passwort darf keinen Zeilenumbruch enthalten.";
        }
        if (firstStart && s.length() < MIN_LENGTH) {
            return "Das Passwort muss mindestens " + MIN_LENGTH + " Zeichen lang sein.";
        }
        if (firstStart && !Arrays.equals(a, b)) {
            return "Die beiden Eingaben stimmen nicht überein.";
        }
        return null;
    }

    private static void onEdt(Runnable r) {
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
            return;
        }
        try {
            SwingUtilities.invokeAndWait(r);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.lang.reflect.InvocationTargetException e) {
            System.err.println("Fenster konnte nicht angezeigt werden ("
                    + (e.getCause() == null ? "?" : e.getCause().getClass().getSimpleName()) + ").");
        }
    }
}
