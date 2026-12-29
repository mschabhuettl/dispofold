package app.dispofold.store;

import jakarta.inject.Singleton;

import org.flywaydb.core.api.configuration.FluentConfiguration;

import io.quarkus.flyway.FlywayConfigurationCustomizer;

/** Flyway migrates with connections that do not commit after a failed rollback ({@link SafeRollbackDataSource}). */
@Singleton
public class FlywaySafeRollback implements FlywayConfigurationCustomizer {

    @Override
    public void customize(FluentConfiguration configuration) {
        if (configuration.getDataSource() != null) {
            configuration.dataSource(SafeRollbackDataSource.wrap(configuration.getDataSource()));
        }
    }
}
