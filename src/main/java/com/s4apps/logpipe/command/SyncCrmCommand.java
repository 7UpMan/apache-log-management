package com.s4apps.logpipe.command;

import com.s4apps.logpipe.SecretsConfig;
import com.s4apps.logpipe.crm.EspoCrmConnection;
import com.s4apps.logpipe.crm.LinkedInAction;
import com.s4apps.logpipe.model.ApacheLog;
import com.s4apps.logpipe.model.ProcessedLog;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.io.IOException;
import java.net.URL;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.util.List;
import java.util.concurrent.Callable;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.core.joran.spi.JoranException;

@Command(
    name = "sync-crm",
    description = "Push LinkedIn click events from Apache logs to EspoCRM.",
    mixinStandardHelpOptions = true
)
public class SyncCrmCommand implements Callable<Integer> {

    private static final Logger LOGGER = LoggerFactory.getLogger(SyncCrmCommand.class);

    private static final DateTimeFormatter DATE_FORMATTER = new DateTimeFormatterBuilder()
            .appendPattern("yyyy-MM-dd")
            .optionalStart().appendPattern(" HH:mm:ss")
                .optionalStart().appendPattern(".SSS").optionalEnd()
            .optionalEnd()
            .parseDefaulting(ChronoField.HOUR_OF_DAY, 0)
            .parseDefaulting(ChronoField.MINUTE_OF_HOUR, 0)
            .parseDefaulting(ChronoField.SECOND_OF_MINUTE, 0)
            .parseDefaulting(ChronoField.MILLI_OF_SECOND, 0)
            .toFormatter();

    @Option(names = "--start", paramLabel = "DATE",
            description = "Only process logs on or after this date (yyyy-MM-dd [HH:mm:ss[.SSS]])")
    private String startDateStr;

    @Option(names = "--end", paramLabel = "DATE",
            description = "Only process logs on or before this date (yyyy-MM-dd [HH:mm:ss[.SSS]])")
    private String endDateStr;

    @Option(names = "--info",  description = "Show INFO and above on console")
    private boolean info;

    @Option(names = "--debug", description = "Show DEBUG and above on console")
    private boolean debug;

    @Override
    public Integer call() {
        configureLogging();

        LocalDateTime startDate = startDateStr != null ? parseDate(startDateStr, true)  : null;
        LocalDateTime endDate   = endDateStr   != null ? parseDate(endDateStr,   false) : null;

        SecretsConfig secrets = SecretsConfig.load();

        EntityManagerFactory legacyEmf = Persistence.createEntityManagerFactory("legacyPU",  secrets.getPersistenceProperties("legacyPU"));
        EntityManagerFactory modernEmf = Persistence.createEntityManagerFactory("modernPU",  secrets.getPersistenceProperties("modernPU"));
        EntityManager legacyEm = legacyEmf.createEntityManager();
        EntityManager modernEm = modernEmf.createEntityManager();

        try (EspoCrmConnection espocrm = new EspoCrmConnection(secrets)) {
            List<ApacheLog> logs = fetchLogs(legacyEm, startDate, endDate);
            LOGGER.info("Fetched {} ApacheLog entries.", logs.size());

            int read = 0, processed = 0;
            for (ApacheLog log : logs) {
                read++;
                modernEm.getTransaction().begin();
                try {
                    String uniqueId = log.getQueryString().split("=")[1];
                    String leadId   = resolveLeadId(espocrm, uniqueId);

                    if (leadId == null) {
                        LOGGER.warn("No leadId for ApacheLog {}, uniqueId {}", log.getId(), uniqueId);
                        modernEm.getTransaction().rollback();
                        continue;
                    }

                    createAction(espocrm, leadId, uniqueId, log);
                    modernEm.persist(new ProcessedLog(log.getId(), leadId));
                    modernEm.getTransaction().commit();
                    processed++;

                } catch (IOException | InterruptedException e) {
                    LOGGER.error("Error processing ApacheLog {}: {}", log.getId(), e.getMessage());
                    modernEm.getTransaction().rollback();
                }
            }

            LOGGER.info("Read: {}  Processed: {}", read, processed);

        } catch (Exception ex) {
            LOGGER.error("sync-crm failed", ex);
            return 1;
        } finally {
            legacyEm.close();  modernEm.close();
            legacyEmf.close(); modernEmf.close();
        }
        return 0;
    }

    @SuppressWarnings("unchecked")
    private List<ApacheLog> fetchLogs(EntityManager em, LocalDateTime start, LocalDateTime end) {
        StringBuilder q = new StringBuilder(
            "SELECT a.* FROM ApacheLogs a "
            + "WHERE a.ignoreReason = 0 AND a.queryString LIKE 'u=%' "
            + "AND NOT EXISTS (SELECT 1 FROM ProcessedLogs p WHERE p.apacheLogId = a.id)");
        if (start != null && end != null) q.append(" AND a.date >= :start AND a.date <= :end");
        else if (start != null)           q.append(" AND a.date >= :start");
        else if (end   != null)           q.append(" AND a.date <= :end");

        var query = em.createNativeQuery(q.toString(), ApacheLog.class);
        if (start != null) query.setParameter("start", start);
        if (end   != null) query.setParameter("end",   end);
        return query.getResultList();
    }

    private String resolveLeadId(EspoCrmConnection espocrm, String uniqueId)
            throws IOException, InterruptedException {
        String leadId = null;
        for (LinkedInAction action : espocrm.getAssociatedLinkedInActions(uniqueId)) {
            if (leadId == null && action.getLeadId() != null) leadId = action.getLeadId();
            if ("PastedText".equalsIgnoreCase(action.getActionType()) && action.getLeadId() != null) {
                leadId = action.getLeadId();
                break;
            }
        }
        return leadId;
    }

    private void createAction(EspoCrmConnection espocrm, String leadId, String uniqueId, ApacheLog log)
            throws IOException, InterruptedException {
        LOGGER.info("Creating LinkedInAction for leadId: {}", leadId);
        LinkedInAction action = new LinkedInAction();
        action.setActionType("Click");
        action.setUniqueId(uniqueId);
        action.setActionDateTime(log.getDate());
        action.setDescription(String.format("    %s, %s/?%s, %s",
                log.getIp(), log.getUrl(), log.getQueryString(), log.getBrowser()));
        action.setName("Click for " + uniqueId);
        action.setLeadId(leadId);
        espocrm.createLinkedInAction(action);
    }

    private void configureLogging() {
        if (!info && !debug) return;
        if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) {
            LOGGER.warn("LoggerFactory is not a Logback context; log level unchanged.");
            return;
        }
        Level level   = debug ? Level.DEBUG : Level.INFO;
        URL configUrl = SyncCrmCommand.class.getClassLoader().getResource("logback.xml");
        if (configUrl == null) { System.err.println("logback.xml not found; log level unchanged."); return; }

        JoranConfigurator cfg = new JoranConfigurator();
        cfg.setContext(context);
        context.reset();
        context.putProperty("CONSOLE_LEVEL", level.levelStr);
        context.putProperty("APP_LOG_LEVEL",  level.levelStr);
        try { cfg.doConfigure(configUrl); }
        catch (JoranException e) { System.err.println("Failed to reconfigure Logback: " + e.getMessage()); }
    }

    private LocalDateTime parseDate(String dateStr, boolean isStart) {
        LocalDateTime dt = LocalDateTime.parse(dateStr, DATE_FORMATTER);
        if (!dateStr.contains(" ")) {
            dt = isStart ? dt.withHour(0).withMinute(0).withSecond(0).withNano(0)
                         : dt.withHour(23).withMinute(59).withSecond(59).withNano(999_000_000);
        }
        return dt;
    }
}
