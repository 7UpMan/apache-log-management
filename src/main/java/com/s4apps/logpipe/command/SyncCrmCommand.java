package com.s4apps.logpipe.command;

import com.s4apps.logpipe.LogRepository;
import com.s4apps.logpipe.SecretsConfig;
import com.s4apps.logpipe.crm.EspoCrmConnection;
import com.s4apps.logpipe.crm.LinkedInAction;
import com.s4apps.logpipe.model.ApacheLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.util.List;
import java.util.concurrent.Callable;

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

    @Override
    public Integer call() {

        LocalDateTime startDate = startDateStr != null ? parseDate(startDateStr, true)  : null;
        LocalDateTime endDate   = endDateStr   != null ? parseDate(endDateStr,   false) : null;

        SecretsConfig secrets = SecretsConfig.load();
        LogRepository repo = new LogRepository();

        try (EspoCrmConnection espocrm = new EspoCrmConnection(secrets)) {
            List<ApacheLog> logs = repo.fetchLogsForSync(startDate, endDate);
            LOGGER.info("Fetched {} ApacheLog entries.", logs.size());

            int read = 0, processed = 0;
            for (ApacheLog log : logs) {
                read++;
                try {
                    // The tracking parameter in the URL is "u=<uniqueId>", e.g. queryString = "u=abc123"
                    String uniqueId = log.getQueryString().split("=")[1];
                    String leadId   = resolveLeadId(espocrm, uniqueId);

                    if (leadId == null) {
                        LOGGER.warn("No leadId for ApacheLog {}, uniqueId {}", log.getId(), uniqueId);
                        continue;
                    }

                    createAction(espocrm, leadId, uniqueId, log);
                    repo.insertProcessedLog(log.getId(), leadId);
                    repo.commit();
                    processed++;

                } catch (IOException | InterruptedException e) {
                    LOGGER.error("Error processing ApacheLog {}: {}", log.getId(), e.getMessage());
                    repo.rollback();
                }
            }

            LOGGER.info("Read: {}  Processed: {}", read, processed);

        } catch (Exception ex) {
            LOGGER.error("sync-crm failed", ex);
            return 1;
        } finally {
            repo.close();
        }
        return 0;
    }

    // Looks up EspoCRM for any LinkedInAction records that share the same uniqueId.
    // There may be several (e.g. one from a LinkedIn message paste and another from
    // a previous click). We prefer the one with actionType "PastedText" because that
    // is the most reliable link to a real lead; otherwise we take the first leadId found.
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

    private LocalDateTime parseDate(String dateStr, boolean isStart) {
        LocalDateTime dt = LocalDateTime.parse(dateStr, DATE_FORMATTER);
        if (!dateStr.contains(" ")) {
            dt = isStart ? dt.withHour(0).withMinute(0).withSecond(0).withNano(0)
                         : dt.withHour(23).withMinute(59).withSecond(59).withNano(999_000_000);
        }
        return dt;
    }
}
