package com.s4apps.logpipe.command;

import com.s4apps.logpipe.LogRepository;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.time.LocalDateTime;
import java.util.concurrent.Callable;

@Command(
    name = "delete-old",
    description = "Delete records older than the specified number of days (default: 180).",
    mixinStandardHelpOptions = true
)
public class DeleteOldCommand implements Callable<Integer> {

    @Option(names = {"--days"}, description = "Retention period in days (default: ${DEFAULT-VALUE})",
            defaultValue = "180")
    private int days;

    @Override
    public Integer call() {
        System.out.printf("Deleting records older than %d days ...%n%n", days);

        LogRepository jpa = new LogRepository();
        try {
            int deleted = jpa.delOld(LocalDateTime.now().minusDays(days));
            jpa.commit();
            System.out.println("Deleted " + deleted + " rows.");
        } catch (RuntimeException ex) {
            System.err.println("Unable to run delete: " + ex.getMessage());
            return 1;
        } finally {
            jpa.close();
        }
        return 0;
    }
}
