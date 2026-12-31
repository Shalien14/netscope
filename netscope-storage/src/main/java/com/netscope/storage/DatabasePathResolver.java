package com.netscope.storage;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Function;

/** Resolves the SQLite database path from runtime configuration. */
public final class DatabasePathResolver {

    public static final String SYSTEM_PROPERTY = "netscope.database.path";
    public static final String ENVIRONMENT_VARIABLE = "NETSCOPE_DATABASE_PATH";

    private DatabasePathResolver() {}

    /**
     * Resolves the database path in precedence order: system property, environment variable,
     * then the default {@code data/netscope.db}. Blank values are treated as unset.
     */
    public static Path resolve() {
        return resolve(System::getProperty, System::getenv);
    }

    static Path resolve(
            Function<String, String> systemProperties,
            Function<String, String> environment) {
        Objects.requireNonNull(systemProperties, "systemProperties");
        Objects.requireNonNull(environment, "environment");
        String configured = firstNonBlank(
                systemProperties.apply(SYSTEM_PROPERTY),
                environment.apply(ENVIRONMENT_VARIABLE));
        return configured == null
                ? DatabaseInitializer.DEFAULT_DATABASE_PATH
                : Path.of(configured);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
