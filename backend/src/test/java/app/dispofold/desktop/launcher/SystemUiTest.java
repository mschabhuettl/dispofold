package app.dispofold.desktop.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import app.dispofold.desktop.DatabaseKey;

class SystemUiTest {

    @Test
    void theMinimumIsTheOneOfTheDatabase() {
        assertThat(SystemUi.MIN_LENGTH).isEqualTo(DatabaseKey.MIN_PASSWORD_LENGTH);
    }

    @Test
    void theNewPasswordIsCheckedWhileTyping() {
        assertThat(SystemUi.liveCheck("kurz".toCharArray(), new char[0]))
                .isEqualTo("Noch zu kurz: 4 von mindestens 12 Zeichen.\nWiederholung: noch leer.");
        assertThat(SystemUi.liveCheck("lang-genug-123".toCharArray(), "lang".toCharArray()))
                .isEqualTo("Länge passt: 14 Zeichen (mindestens 12).\nWiederholung stimmt noch nicht überein.");
        assertThat(SystemUi.liveCheck("lang-genug-123".toCharArray(), "lang-genug-123".toCharArray()))
                .endsWith("Wiederholung stimmt überein.");
        // what OK still refuses
        assertThat(SystemUi.check(true, "kurz".toCharArray(), "kurz".toCharArray())).contains("mindestens 12");
        assertThat(SystemUi.check(true, "lang-genug-123".toCharArray(), "lang".toCharArray())).contains("überein");
        assertThat(SystemUi.check(true, "lang-genug-123".toCharArray(), "lang-genug-123".toCharArray())).isNull();
    }
}
