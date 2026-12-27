package app.dispofold.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class AppUsersTest {

    // bcrypt of "geheim" (cost 4) with all three prefixes
    static final String HASH = "$04$WX7g7BYFZQ4/hQ3hPH40QO2EsAIh0b8Px8ZTrJGXAgNAEXtne5Fe.";

    @Test
    void bcryptVariants() {
        for (String prefix : new String[] { "$2a", "$2b", "$2y" }) {
            assertThat(AppUsers.matches(prefix + HASH, "geheim".toCharArray())).as(prefix).isTrue();
            assertThat(AppUsers.matches(prefix + HASH, "Geheim".toCharArray())).as(prefix).isFalse();
        }
    }

    @Test
    void parsesUsers() {
        AppUsers users = new AppUsers(" a:$2y" + HASH + ":planner , b:$2b" + HASH + ":viewer");
        assertThat(users.size()).isEqualTo(2);
        assertThat(users.check("a", "geheim".toCharArray())).contains("planner");
        assertThat(users.check("a", "px".toCharArray())).isEmpty();
        assertThat(users.check("b", "geheim".toCharArray())).contains("viewer");
        assertThat(users.check("c", "geheim".toCharArray())).isEmpty();
        assertThat(users.role("b")).contains("viewer");
    }

    @Test
    void rejectsPlainTextPasswords() {
        for (String bad : new String[] { "a:pw:planner", "a:$2b$04$tooshort:planner", "a:$2x" + HASH + ":planner",
                "a:$2b$99" + HASH.substring(3) + ":planner", "a:" + "$2b" + HASH + "x:planner" }) {
            assertThatThrownBy(() -> new AppUsers(bad)).as(bad).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageNotContaining("pw").hasMessageNotContaining(HASH);
        }
    }

    // bcrypt of "geheim" with cost 10 (about 50 ms per check)
    static final String HASH10 = "$2b$10$vYuC3Ft2JUFIBr.P0JGtfePNA9rGU4bnMf2JJLdlznpV8pKP8THR2";

    @Test
    void anUnknownUserIsCheckedAtTheCostOfTheMostExpensiveHash() {
        List<String> checked = new ArrayList<>();
        AppUsers users = new AppUsers("a:$2b" + HASH + ":viewer,b:" + HASH10 + ":planner",
                (hash, guess) -> {
                    checked.add(hash);
                    return false;
                });
        assertThat(users.check("b", "falsch".toCharArray())).isEmpty();
        assertThat(users.check("nobody", "falsch".toCharArray())).isEmpty();
        // one hash check each; the unknown user pays for the highest cost configured, like the user with it
        assertThat(checked).hasSize(2);
        assertThat(checked.get(1)).isEqualTo(checked.get(0)).startsWith("$2b$10$");
        assertThat(new AppUsers("a:$2b" + HASH + ":viewer,b:" + HASH10 + ":planner").check("nobody", "geheim".toCharArray()))
                .isEmpty();
    }

    @Test
    void aWrongPasswordCostsTheSameWorkForEveryUserWhateverCostHisHashHas() {
        // the work of a bcrypt check is 2^cost: a user with a cheaper hash must not answer faster than the others,
        // however far apart the costs are (a cost 4 hash beside a cost 16 one: 16 checks, not 4096)
        List<Long> work = new ArrayList<>();
        String hash16 = "$2b$16$" + HASH10.substring(7);
        AppUsers users = new AppUsers("a:$2b" + HASH + ":viewer,b:" + hash16 + ":planner", (hash, guess) -> {
            work.add(1L << Integer.parseInt(hash.substring(4, 6)));
            return false;
        });
        for (String name : List.of("a", "b", "nobody")) {
            work.clear();
            assertThat(users.check(name, "falsch".toCharArray())).isEmpty();
            assertThat(work.stream().mapToLong(Long::longValue).sum()).as(name).isEqualTo(1L << 16);
            assertThat(work.size()).as(name).isLessThanOrEqualTo(13);
        }
        // with the real check: the padded checks change nothing about the answer
        AppUsers real = new AppUsers("a:$2b" + HASH + ":viewer,b:" + HASH10 + ":planner");
        assertThat(real.check("a", "falsch".toCharArray())).isEmpty();
        assertThat(real.check("a", "geheim".toCharArray())).contains("viewer");
    }

    @Test
    void rejectsBadEntries() {
        assertThatThrownBy(() -> new AppUsers("a:pw:admin")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppUsers("a:planner")).isInstanceOf(IllegalArgumentException.class);
        // cost 31 does no work in the library (the number of rounds overflows): never accepted
        assertThatThrownBy(() -> new AppUsers("a:$2b$31" + HASH.substring(3) + ":planner"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new AppUsers("a:$2b$30" + HASH.substring(3) + ":planner").size()).isEqualTo(1);
    }
}
