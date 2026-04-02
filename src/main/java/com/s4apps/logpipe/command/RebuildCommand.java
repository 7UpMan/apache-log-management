package com.s4apps.logpipe.command;

import com.s4apps.logpipe.ConfigData;
import com.s4apps.logpipe.ConfigRepository;
import com.s4apps.logpipe.JpaAccess;
import com.s4apps.logpipe.RowStringStorage;
import com.s4apps.logpipe.ToolsAndConstants;
import picocli.CommandLine.Command;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.Callable;
import java.util.logging.Level;
import java.util.logging.Logger;

@Command(
    name = "rebuild",
    description = "Re-evaluate ignore/delete rules against all stored records.",
    mixinStandardHelpOptions = true
)
public class RebuildCommand implements Callable<Integer> {

    private static final Logger logger = Logger.getLogger(RebuildCommand.class.getName());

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

        JpaAccess jpa = new JpaAccess();
        LocalDateTime start = LocalDateTime.now();
        try {
            processRows(jpa, config);
        } catch (RuntimeException ex) {
            logger.log(Level.SEVERE, "Error processing rows", ex);
            return 1;
        } finally {
            jpa.close();
        }

        long seconds = Duration.between(start, LocalDateTime.now()).getSeconds();
        System.out.printf("Completed in %d minutes and %d seconds.%n", seconds / 60, seconds % 60);
        return 0;
    }

    private void processRows(JpaAccess jpa, ConfigData config) {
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

    private void applyRowChange(JpaAccess jpa, RowStringStorage row) {
        if (row.isDeleteRow()) {
            if (jpa.delRow(row) != 1) System.err.println("Error deleting row: " + row);
            return;
        }
        int written = jpa.updateRowFlags(row);
        if (written != 1) System.err.println("Error (" + written + ") with row: " + row);
    }
}
