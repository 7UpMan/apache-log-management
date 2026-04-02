package com.s4apps.leadmanager;

import java.io.IOException;
import java.util.List;

import com.s4apps.SecretsConfig;
import com.s4apps.leadmanager.espo.LinkedInAction;
import com.s4apps.model.ApacheLog;
import com.s4apps.model.ProcessedLog;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ProcessClicks {
    private static final Logger LOGGER = LoggerFactory.getLogger(ProcessClicks.class);

    // Class-wide database handles
    private EntityManagerFactory legacyEmf;
    private EntityManagerFactory modernEmf;
    private EntityManager legacyEm;
    private EntityManager modernEm;
    private Parameters params;
    private EspoCrmConnection espocrm;

    /**
     * Constructor that creates and sets up two database connections
     */
    public ProcessClicks(String[] args) {
        // Parse the command line parameters
        params = new Parameters(args);
        if (params.isHelpRequested()) {
            Parameters.displayHelp();
            System.exit(0);
        }

        // Load secrets/config and create EntityManagerFactory instances for both
        // persistence units
        SecretsConfig secrets = SecretsConfig.load();
        legacyEmf = Persistence.createEntityManagerFactory("legacyPU", secrets.getPersistenceProperties("legacyPU"));
        modernEmf = Persistence.createEntityManagerFactory("modernPU", secrets.getPersistenceProperties("modernPU"));

        // Create EntityManager instances from the factories
        legacyEm = legacyEmf.createEntityManager();
        modernEm = modernEmf.createEntityManager();

        // Create EspoCRM connection
        espocrm = new EspoCrmConnection(secrets);
    }

    /**
     * Close all open database connections and resources
     */
    public void close() {
        if (legacyEm != null && legacyEm.isOpen()) {
            legacyEm.close();
        }
        if (modernEm != null && modernEm.isOpen()) {
            modernEm.close();
        }
        if (legacyEmf != null && legacyEmf.isOpen()) {
            legacyEmf.close();
        }
        if (modernEmf != null && modernEmf.isOpen()) {
            modernEmf.close();
        }

        if (espocrm != null) {
            espocrm.close();
        }
    }

    public static void main(String[] args) {
        ProcessClicks processor = new ProcessClicks(args);

        processor.mainLoop();
    }

    private void mainLoop() {
        // Some counters that we need
        int totalLogsRead = 0;
        int totalLogsProcessed = 0;

        // Iterate over ApacheLog entries based on parameters
        List<ApacheLog> logs = fetchLogs();
        LOGGER.info("Fetched {} ApacheLog entries from the database.", logs.size());

        // We have one log per click
        for (ApacheLog log : logs) {
            totalLogsRead++;
            // Any error causes the entire log to be skipped

            // Begin transaction for inserting ProcessedLogs
            modernEm.getTransaction().begin();

            try {
                // Extract the unique identifier from the query string i.e. from u=XXXX we want
                // XXXX
                String uniqueId = log.getQueryString().split("=")[1];

                String leadId = getLeadIdFromApacheLog(log, uniqueId);

                // If we have a leadId create the new LinkedInAction record for this click
                if (leadId != null) {
                    createNewLinkedInAction(leadId, uniqueId, log);
                    totalLogsProcessed++;
                } else {
                    // Didn't find one, log this as a warning.
                    LOGGER.warn("No valid leadId found for ApacheLog ID: {} with uniqueId: {}", log.getId(), uniqueId);
                    continue; // Skip to the next log entry
                }

                // Now tag the ApacheLog as processed by creating a ProcessedLog entry in the
                // modern database with the apacheLogId and leadId (if we have it)

                // Create a ProcessedLog entry for each ApacheLog
                ProcessedLog processedLog = new ProcessedLog(log.getId(), leadId);
                modernEm.persist(processedLog);

            } catch (IOException | InterruptedException e) {
                LOGGER.error("Error processing ApacheLog ID: {} - {}", log.getId(), e.getMessage());

                // Abort the transaction
                modernEm.getTransaction().rollback();
                continue; // Skip to the next log entry
            }

            // Commit the transaction
            modernEm.getTransaction().commit();

        }

        LOGGER.info("Total ApacheLog entries read: {}", totalLogsRead);
        LOGGER.info("Total ApacheLog entries processed: {}", totalLogsProcessed);

        // Finish things up
        close();

    }

    /**
     * Given an ApacheLog entry, extract the unique identifier and query EspoCRM for
     * any LinkedInAction records matching that unique identifier. If any of those
     * records have a valid leadId then return it (giving presidence to any record
     * with actionType "PastedText"). If no valid leadId is found then return null.
     */
    private String getLeadIdFromApacheLog(ApacheLog log, String uniqueId) throws IOException, InterruptedException {

        List<LinkedInAction> actions = espocrm.getAssociatedLinkedInActions(uniqueId);
        LOGGER.debug("Extracted uniqueId: {}", uniqueId);

        String leadId = null;
        for (LinkedInAction action : actions) {
            if (leadId == null && action.getLeadId() != null) {
                leadId = action.getLeadId();
            }

            // Give presidence to "PastedText" action type
            if ("PastedText".equalsIgnoreCase(action.getActionType()) && action.getLeadId() != null) {
                leadId = action.getLeadId();
                break;
            }
        }

        return leadId;
    }

    private void createNewLinkedInAction(String leadId, String uniqueId, ApacheLog log)
            throws IOException, InterruptedException {
        LOGGER.info("Creating new LinkedInAction for click with leadId: {}", leadId);
        LinkedInAction newAction = new LinkedInAction();
        newAction.setActionType("Click");
        newAction.setUniqueId(uniqueId);
        newAction.setActionDateTime(log.getDate());
        String description = String.format("    %s, %s/?%s, %s",
                log.getIp(), log.getUrl(), log.getQueryString(), log.getBrowser());
        newAction.setDescription(description);
        newAction.setName("Click for " + uniqueId);
        newAction.setLeadId(leadId);
        espocrm.createLinkedInAction(newAction);
    }

    /**
     * Fetch ApacheLog entries from the database based on parameters.
     * Only returns logs where ignoreReason = 0 AND queryString LIKE 'u=%'
     * AND not already in ProcessedLogs.
     */
    @SuppressWarnings("unchecked")
    private List<ApacheLog> fetchLogs() {
        StringBuilder queryBuilder = new StringBuilder(
            "SELECT a.* FROM ApacheLogs a "
                + "WHERE a.ignoreReason = 0 "
                + "AND a.queryString LIKE 'u=%' "
                + "AND NOT EXISTS (SELECT 1 FROM ProcessedLogs p WHERE p.apacheLogId = a.id)");

        if (params.getStartDate() != null && params.getEndDate() != null) {
            queryBuilder.append(" AND a.date >= :startDate AND a.date <= :endDate");
        } else if (params.getStartDate() != null) {
            queryBuilder.append(" AND a.date >= :startDate");
        } else if (params.getEndDate() != null) {
            queryBuilder.append(" AND a.date <= :endDate");
        }

        var query = legacyEm.createNativeQuery(queryBuilder.toString(), ApacheLog.class);

        if (params.getStartDate() != null) {
            query.setParameter("startDate", params.getStartDate());
        }
        if (params.getEndDate() != null) {
            query.setParameter("endDate", params.getEndDate());
        }

        return query.getResultList();
    }
}
