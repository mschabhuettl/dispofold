package app.dispofold.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;

/**
 * The pool checks every connection before handing it out in every profile (see {@link Store#rollbackOrDiscard}):
 * nobody removed the setting, no profile turns it off.
 */
class PoolCheckConfigTest {

    @ParameterizedTest
    @ValueSource(strings = { "test", "desktop", "prod" })
    void thePoolChecksConnectionsInEveryProfile(String profile) throws IOException {
        SmallRyeConfig config = new SmallRyeConfigBuilder().withProfile(profile)
                .withSources(new PropertiesConfigSource(
                        PoolCheckConfigTest.class.getClassLoader().getResource("application.properties"), 250))
                .build();
        assertThat(config.getOptionalValue("quarkus.datasource.jdbc.validate-on-borrow", Boolean.class))
                .as(profile).contains(true);
    }
}
