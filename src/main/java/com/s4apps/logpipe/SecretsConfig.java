package com.s4apps.logpipe;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// Loads database credentials and API keys from an external properties file.
//
// The file is never bundled in the JAR — it lives outside the project tree so
// credentials are not accidentally committed to source control.
//
// Default location: config/secrets.properties  (relative to the working directory)
// Override:         set the S4APPS_SECRETS environment variable to an absolute path.
//
// Properties are namespaced by persistence unit name, for example:
//   common.jakarta.persistence.jdbc.url      = jdbc:mysql://s4svr/mydb
//   common.jakarta.persistence.jdbc.user     = appuser
//   common.jakarta.persistence.jdbc.password = secret
//   processlog.hibernate.hbm2ddl.auto        = validate
//
// getPersistenceProperties("processlog") merges all "common.*" and "processlog.*"
// properties, stripping the prefix, and returns the result as a Map ready to
// pass to Persistence.createEntityManagerFactory().
//
// See config/secrets.properties.example for the full format.
public final class SecretsConfig {
    public static final String DEFAULT_SECRETS_PATH = "config/secrets.properties";
    public static final String ENV_SECRETS_PATH = "S4APPS_SECRETS";

    private static final Logger LOGGER = LoggerFactory.getLogger(SecretsConfig.class);

    private final Properties properties;

    private SecretsConfig(Properties properties) {
        this.properties = properties;
    }

    public static SecretsConfig load() {
        String envPath = System.getenv(ENV_SECRETS_PATH);
        Path path = envPath == null || envPath.isBlank() ? Path.of(DEFAULT_SECRETS_PATH) : Path.of(envPath);

        if (envPath == null || envPath.isBlank()) {
            LOGGER.info("Using default secrets file path: {}", path.toAbsolutePath());
        } else {
            LOGGER.info("Using secrets file path from {}: {}", ENV_SECRETS_PATH, path.toAbsolutePath());
        }

        if (!Files.exists(path)) {
            LOGGER.error("Secrets file not found at: {}", path.toAbsolutePath());
            throw new IllegalStateException("Secrets file not found at: " + path.toAbsolutePath());
        }

        Properties props = new Properties();
        try (InputStream input = Files.newInputStream(path)) {
            props.load(input);
        } catch (IOException ex) {
            LOGGER.error("Failed to load secrets file: {}", path.toAbsolutePath(), ex);
            throw new IllegalStateException("Failed to load secrets file: " + path.toAbsolutePath(), ex);
        }

        LOGGER.info("Loaded {} secrets entries from {}", props.size(), path.toAbsolutePath());
        return new SecretsConfig(props);
    }

    public Map<String, Object> getPersistenceProperties(String unitName) {
        Map<String, Object> values = new HashMap<>();
        addPrefixed("common.", values);
        addPrefixed(unitName + ".", values);
        return values;
    }

    public String get(String key) {
        return properties.getProperty(key);
    }

    private void addPrefixed(String prefix, Map<String, Object> values) {
        for (String name : properties.stringPropertyNames()) {
            if (name.startsWith(prefix)) {
                values.put(name.substring(prefix.length()), properties.getProperty(name));
            }
        }
    }
}
