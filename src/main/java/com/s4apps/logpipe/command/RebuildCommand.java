package com.s4apps.logpipe.command;

import com.s4apps.logpipe.ConfigData;
import com.s4apps.logpipe.ConfigRepository;
import com.s4apps.logpipe.LogRepository;
import com.s4apps.logpipe.RowStringStorage;
import com.s4apps.logpipe.ToolsAndConstants;
import picocli.CommandLine.Command;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.Callable;

// Walks every row in the database and re-applies the current ignore/delete rules.
//
// You need to run this after changing the ignore or delete configuration tables.
// New imports automatically pick up the current rules, but existing rows keep the
// flags that were set when they were originally imported. This command corrects them.
//
// Rows that now match a delete rule are physically removed; rows that match an
// ignore rule have their ignoreReason bitmask updated. Progress is printed to
// stdout as '*' markers (one per COMMIT_FREQUENCY rows).
@Command(
    name = "rebuild",
    description = "Re-evaluate ignore/delete rules against all stored records.",
    mixinStandardHelpOptions = true
)
public class RebuildCommand implements Callable<Integer> {

    private static final Logger logger = LoggerFactory.getLogger(RebuildCommand.class);

    @Override
    public Integer call() {
        System.out.println("Rebuilding the database ...\n");

        ConfigData config;
        try {
            config = new ConfigRepository().load();
        } catch (ConfigRepository.ConfigurationException ex) {
            System.err.println("FATAL: Unable to load configuration: " + ex.getMessage());
            return 1;
        }

        LogRepository jpa = new LogRepository();
        LocalDateTime start = LocalDateTime.now();
        try {
            processRows(jpa, config);
        } catch (RuntimeException ex) {
            logger.error("Error processing rows", ex);
            return 1;
        } finally {
            jpa.close();
        }

        long seconds = Duration.between(start, LocalDateTime.now()).getSeconds();
        System.out.printf("Completed in %d minutes and %d seconds.%n", seconds / 60, seconds % 60);
        return 0;
    }

    private void processRows(LogRepository jpa, ConfigData config) {
        int rowCounter = 0;
        RowStringStorage row = jpa.getAllRows(config);

        while (row != null) {
            applyRowChange(jpa, row);
            rowCounter++;

            if (rowCounter % ToolsAndConstants.COMMIT_FREQUENCY == 0) {
                jpa.commit();
                System.out.print("*");
                System.out.flush();
                if (rowCounter % ToolsAndConstants.PROGRESS_FREQUENCY_SLOW == 0) System.out.println();
            }

            row = jpa.getAllRows(config);
        }
        System.out.println();
    }

    private void applyRowChange(LogRepository jpa, RowStringStorage row) {
        if (row.isDeleteRow()) {
            if (jpa.delRow(row) != 1) System.err.println("Error deleting row: " + row);
            return;
        }
        int written = jpa.updateRowFlags(row);
        if (written != 1) System.err.println("Error (" + written + ") with row: " + row);
    }
}
