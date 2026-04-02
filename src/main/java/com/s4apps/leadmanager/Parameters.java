package com.s4apps.leadmanager;

import java.net.URL;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.core.joran.spi.JoranException;

/**
 * A class that reads the command line options and provides a set of get
 * functions to that the rest of the application can query
 * for configuration parameters.
 *
 * Current parameters are:
 * -? or --help - display help
 *
 * --start <date> - start date for log processing. This should be in the format
 * "yyyy-MM-dd HH:mm:ss.SSS" format as a single argument. The time
 * is optional. If not provided, it defaults to "00:00:00.000".
 *
 * --end <date> - end date for log processing. This should be in the format
 * "yyyy-MM-dd HH:mm:ss.SSS" format as a single argument. The time
 * is optional. If not provided, it defaults to "23:59:59.999".
 *
 * --info - show INFO and above on console
 *
 * --debug - show DEBUG and above on console
 */
public class Parameters {
    private static final Logger logger = LoggerFactory.getLogger(Parameters.class);

    private enum ConsoleLogLevel {
        WARN,
        INFO,
        DEBUG
    }

    private boolean helpRequested = false;
    private LocalDateTime startDate = null;
    private LocalDateTime endDate = null;
    private ConsoleLogLevel consoleLogLevel = ConsoleLogLevel.WARN;

    private static final DateTimeFormatter DATE_TIME_FORMATTER = new DateTimeFormatterBuilder()
            .appendPattern("yyyy-MM-dd")
            .optionalStart()
            .appendPattern(" HH:mm:ss")
            .optionalStart()
            .appendPattern(".SSS")
            .optionalEnd()
            .optionalEnd()
            .parseDefaulting(ChronoField.HOUR_OF_DAY, 0)
            .parseDefaulting(ChronoField.MINUTE_OF_HOUR, 0)
            .parseDefaulting(ChronoField.SECOND_OF_MINUTE, 0)
            .parseDefaulting(ChronoField.MILLI_OF_SECOND, 0)
            .toFormatter();

    /**
     * Constructor that processes command line arguments
     *
     * @param args command line arguments from main
     */
    public Parameters(String[] args) {
        processArgs(args);
        configureConsoleLogging();
    }

    private void processArgs(String[] args) {
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];

            switch (arg) {
                case "-?":
                case "--help":
                    helpRequested = true;
                    break;

                case "-start":
                case "--start":
                    if (i + 1 < args.length) {
                        startDate = parseDate(args[++i], true);
                    } else {
                        logger.error("--start option requires a date argument");
                        helpRequested = true;
                    }
                    break;

                case "-end":
                case "--end":
                    if (i + 1 < args.length) {
                        endDate = parseDate(args[++i], false);
                    } else {
                        logger.error("--end option requires a date argument");
                        helpRequested = true;
                    }
                    break;

                case "--info":
                    consoleLogLevel = ConsoleLogLevel.INFO;
                    break;

                case "--debug":
                    consoleLogLevel = ConsoleLogLevel.DEBUG;
                    break;

                default:
                    logger.error("Unknown argument: {}", arg);
                    helpRequested = true;
            }
        }
    }

    private void configureConsoleLogging() {
        if (consoleLogLevel == ConsoleLogLevel.WARN) {
            return;
        }

        if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext)) {
            logger.warn("LoggerFactory is not a Logback LoggerContext; skipping console log level update.");
            return;
        }

        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        Level consoleLevel = (consoleLogLevel == ConsoleLogLevel.DEBUG) ? Level.DEBUG : Level.INFO;
        String appLevel = (consoleLogLevel == ConsoleLogLevel.DEBUG) ? Level.DEBUG.levelStr : Level.INFO.levelStr;

        URL configUrl = Parameters.class.getClassLoader().getResource("logback.xml");
        if (configUrl == null) {
            System.err.println("logback.xml not found on classpath; console log level update skipped.");
            return;
        }

        JoranConfigurator configurator = new JoranConfigurator();
        configurator.setContext(context);
        context.reset();
        context.putProperty("CONSOLE_LEVEL", consoleLevel.levelStr);
        context.putProperty("APP_LOG_LEVEL", appLevel);
        try {
            configurator.doConfigure(configUrl);
        } catch (JoranException e) {
            System.err.println("Failed to reconfigure Logback: " + e.getMessage());
        }
    }

    private LocalDateTime parseDate(String dateStr, boolean isStart) {
        try {
            LocalDateTime dateTime = LocalDateTime.parse(dateStr, DATE_TIME_FORMATTER);

            if (!dateStr.contains(" ")) {
                if (isStart) {
                    dateTime = dateTime.withHour(0).withMinute(0).withSecond(0).withNano(0);
                } else {
                    dateTime = dateTime.withHour(23).withMinute(59).withSecond(59).withNano(999_000_000);
                }
            }

            return dateTime;
        } catch (Exception e) {
            logger.error("Invalid date format: '{}'. Expected format: yyyy-MM-dd [HH:mm:ss[.SSS]]", dateStr, e);
            throw new IllegalArgumentException(
                    "Invalid date format: " + dateStr + ". Expected format: yyyy-MM-dd [HH:mm:ss[.SSS]]", e);
        }
    }

    public static void displayHelp() {
        System.out.println("Usage: java -jar s4apps.jar com.s4apps.leadmanager.ProcessClicks [options]");
        System.out.println("   or: ./run-lead-manager.sh [options]");
        System.out.println();
        System.out.println("Options:");
        System.out.println("  -? or --help           Display this help message");
        System.out.println("  --start <date>         Start date for log processing");
        System.out.println("                         Format: yyyy-MM-dd [HH:mm:ss[.SSS]]");
        System.out.println("                         Time defaults to 00:00:00.000 if not provided");
        System.out.println("  --end <date>           End date for log processing");
        System.out.println("                         Format: yyyy-MM-dd [HH:mm:ss[.SSS]]");
        System.out.println("                         Time defaults to 23:59:59.999 if not provided");
        System.out.println("  --info                 Show INFO and above on console");
        System.out.println("  --debug                Show DEBUG and above on console");
        System.out.println("Examples:");
        System.out.println("  ./run-lead-manager.sh --start 2026-01-01 --end 2026-01-31");
        System.out.println("  ./run-lead-manager.sh --start \"2026-01-01 08:00:00\"");
    }

    public boolean isHelpRequested() {
        return helpRequested;
    }

    public LocalDateTime getStartDate() {
        return startDate;
    }

    public LocalDateTime getEndDate() {
        return endDate;
    }
}
