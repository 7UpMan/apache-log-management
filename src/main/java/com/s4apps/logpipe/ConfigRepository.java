package com.s4apps.logpipe;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Loads ignore and delete rules from the database into a ConfigData record.
 * A short-lived LogRepository is opened and closed within load() so the caller
 * does not need to manage a database connection.
 */
public class ConfigRepository {

    private static final Logger logger = LoggerFactory.getLogger(ConfigRepository.class);

    /**
     * Loads all ignore and delete rules from the database.
     * Pass verbose=true to have each rule list logged at INFO level — useful
     * for diagnosing unexpected ignore/delete behaviour. Because SLF4J only
     * emits INFO when the log level is configured to allow it, this is silent
     * in normal operation.
     */
    public ConfigData load(boolean verbose) {
        logger.info("Loading configuration from database...");

        LogRepository jpa = null;
        try {
            jpa = new LogRepository();

            // Methods are normalised to uppercase so comparisons in
            // RowStringStorage can use a simple equals() check.
            List<String> ipsToIgnore     = jpa.getIgnoreIps();
            List<String> methodsToIgnore = jpa.getIgnoreMethods().stream().map(String::toUpperCase).toList();
            List<String> serversToIgnore = jpa.getIgnoreServers();
            List<String> urlsToIgnore    = jpa.getIgnoreUrls();

            List<String> ipsToDelete     = jpa.getDeleteIps();
            List<String> methodsToDelete = jpa.getDeleteMethods().stream().map(String::toUpperCase).toList();
            List<String> serversToDelete = jpa.getDeleteServers();
            List<String> urlsToDelete    = jpa.getDeleteUrls();

            if (verbose) {
                logger.info("IPs to ignore: {}",     ipsToIgnore);
                logger.info("Methods to ignore: {}", methodsToIgnore);
                logger.info("Servers to ignore: {}", serversToIgnore);
                logger.info("URLs to ignore: {}",    urlsToIgnore);
                logger.info("IPs to delete: {}",     ipsToDelete);
                logger.info("Methods to delete: {}", methodsToDelete);
                logger.info("Servers to delete: {}", serversToDelete);
                logger.info("URLs to delete: {}",    urlsToDelete);
            }

            logger.info("Configuration loaded: {} ignore rules, {} delete rules",
                    ipsToIgnore.size() + methodsToIgnore.size() + serversToIgnore.size() + urlsToIgnore.size(),
                    ipsToDelete.size() + methodsToDelete.size() + serversToDelete.size() + urlsToDelete.size());

            return new ConfigData(
                    ipsToIgnore, methodsToIgnore, serversToIgnore, urlsToIgnore,
                    ipsToDelete, methodsToDelete, serversToDelete, urlsToDelete);

        } catch (Exception ex) {
            logger.error("Failed to load configuration from database", ex);
            throw new ConfigurationException("Unable to load configuration from database", ex);
        } finally {
            if (jpa != null) {
                try { jpa.close(); } catch (Exception ex) {
                    logger.warn("Error closing repository after config load", ex);
                }
            }
        }
    }

    /** Convenience overload — loads without verbose logging. */
    public ConfigData load() {
        return load(false);
    }

    public static class ConfigurationException extends RuntimeException {
        public ConfigurationException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
