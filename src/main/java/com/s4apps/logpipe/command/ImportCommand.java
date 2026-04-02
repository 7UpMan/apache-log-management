package com.s4apps.logpipe.command;

import com.s4apps.logpipe.ConfigData;
import com.s4apps.logpipe.ConfigRepository;
import com.s4apps.logpipe.LogRepository;
import com.s4apps.logpipe.RowStringStorage;
import com.s4apps.logpipe.ToolsAndConstants;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;

@Command(
    name = "import",
    description = "Parse Apache log files and store records in the database.",
    mixinStandardHelpOptions = true
)
public class ImportCommand implements Callable<Integer> {

    @Option(names = {"-v", "--verbose"}, description = "Display verbose output including date ranges")
    private boolean verbose;

    // @Parameters captures positional (non-option) arguments. arity="1..*" means
    // at least one file is required; Picocli rejects the command if none are given.
    @Parameters(paramLabel = "FILE", description = "Input log files", arity = "1..*")
    private List<String> inputFiles;

    @Override
    public Integer call() {
        ConfigData config;
        try {
            config = new ConfigRepository().load(verbose);
        } catch (ConfigRepository.ConfigurationException ex) {
            System.err.println("FATAL: Unable to load configuration: " + ex.getMessage());
            return 1;
        }

        LogRepository repo = new LogRepository();
        try {
            for (String inFile : inputFiles) {
                processFile(repo, config, inFile);
            }
        } finally {
            repo.close();
        }
        return 0;
    }

    private void processFile(LogRepository repo, ConfigData config, String inFile) {
        System.out.print("Processing file: " + inFile + " ");

        String lowDate = null;
        String hiDate = null;
        int inLineCounter = 0;
        int outLineCounter = 0;

        try (BufferedReader reader = new BufferedReader(new FileReader(inFile))) {
            String line;
            while ((line = reader.readLine()) != null) {
                RowStringStorage row = new RowStringStorage(config);
                inLineCounter++;

                process1Line(row, line);

                if (lowDate == null || row.getDate().compareTo(lowDate) < 0) lowDate = row.getDate();
                if (hiDate  == null || row.getDate().compareTo(hiDate)  > 0) hiDate  = row.getDate();

                if (!row.isDeleteRow()) outLineCounter += repo.insertRow(row);

                if (inLineCounter % ToolsAndConstants.PROGRESS_FREQUENCY == 0) System.out.print("*");
            }
        } catch (IOException ex) {
            System.err.format("%nError reading '%s': %s%n", inFile, ex.getMessage());
            return;
        }

        repo.commit();

        System.out.printf("%n%,d records read, %,d written.%n", inLineCounter, outLineCounter);
        if (verbose) System.out.printf("Date range: %s to %s.%n%n", lowDate, hiDate);
        else System.out.println();
    }

    // Package-private (not private) so ImportCommandTest can call it directly.
    // A typical Apache combined log line looks like:
    //
    //   192.168.1.1 - admin [01/Jan/2024:12:00:00 +0000] "GET /page?u=abc HTTP/1.1" 200 1234 "-" "Mozilla/5.0"
    //   ^-field 1-^ ^2^ ^3^  ^-------field 4-----------^  ^-----------field 5-----------^  ^6^  ^7^ ^-f8-^ ^------f9------^
    //
    // Fields are separated by spaces, except when inside [ ] (the date) or " " (quoted strings).
    // The parser walks character by character, tracking bracket/quote context to know
    // when a space is a field separator versus part of a field value.
    // Backslash-escaped characters inside quoted strings are handled too (e.g. \" in a user-agent).
    void process1Line(RowStringStorage row, String line) {
        boolean inBracket = false;
        boolean inQuote   = false;
        boolean escaped   = false;
        int fieldNumber   = 0;
        StringBuilder field = new StringBuilder();

        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (escaped) {
                field.append(ch);
                escaped = false;
            } else if (ch == '\\') {
                escaped = true;
            } else if (ch == ' ' && !inBracket && !inQuote) {
                process1Field(row, field.toString(), ++fieldNumber);
                field = new StringBuilder();
            } else if (ch == '[')  { inBracket = true;
            } else if (ch == ']')  { inBracket = false;
            } else if (ch == '"')  { inQuote = !inQuote;
            } else                 { field.append(ch);
            }
        }
        // Process the final field (no trailing space to trigger it in the loop)
        process1Field(row, field.toString(), ++fieldNumber);
    }

    // Maps a parsed field token to the correct column(s) in the RowStringStorage.
    // Most fields are stored verbatim, but two need special treatment:
    //
    //   Field 4 — the date: Apache format "01/Jan/2024:12:00:00 +0000"
    //             is converted to SQL-friendly "2024-01-01 12:00:00" in UTC.
    //
    //   Field 5 — the HTTP request line: "GET /page?u=abc HTTP/1.1"
    //             is split into four separate columns:
    //               method      = "GET"
    //               url         = "/page"
    //               queryString = "u=abc"
    //               httpVer     = "HTTP/1.1"
    //             This causes the RowStringStorage column index to jump by 3
    //             at this point, so field 6 (response code) lands at index 8.
    private void process1Field(RowStringStorage row, String param, int fieldNumber) {
        if (fieldNumber == 4) {
            DateTimeFormatter in  = DateTimeFormatter.ofPattern("dd/MMM/yyyy:HH:mm:ss Z", Locale.ENGLISH);
            DateTimeFormatter out = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
            param = OffsetDateTime.parse(param, in).withOffsetSameInstant(ZoneOffset.UTC).format(out);
        }

        if (fieldNumber == 5) {
            int sp1 = param.indexOf(' ');
            String method = param.substring(0, sp1);
            String rest   = param.substring(sp1 + 1);
            String httpVer = "";
            int sp2 = rest.indexOf(' ');
            if (sp2 > 0) { httpVer = rest.substring(sp2 + 1); rest = rest.substring(0, sp2); }
            String queryString = "";
            int qmark = rest.indexOf('?');
            if (qmark > 0) { queryString = rest.substring(qmark + 1); rest = rest.substring(0, qmark); }
            row.pushCol(method);
            row.pushCol(rest);
            row.pushCol(queryString);
            row.pushCol(httpVer);
        } else {
            row.pushCol(param);
        }
    }
}
