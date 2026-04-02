package com.s4apps.logpipe.command;

import com.s4apps.logpipe.ConfigData;
import com.s4apps.logpipe.ConfigRepository;
import com.s4apps.logpipe.JpaAccess;
import com.s4apps.logpipe.RowStringStorage;
import com.s4apps.logpipe.ToolsAndConstants;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.logging.Level;
import java.util.logging.Logger;

@Command(
    name = "import",
    description = "Parse Apache log files and store records in the database.",
    mixinStandardHelpOptions = true
)
public class ImportCommand implements Callable<Integer> {

    private static final Logger logger = Logger.getLogger(ImportCommand.class.getName());

    @Option(names = {"-v", "--verbose"}, description = "Display verbose output including date ranges")
    private boolean verbose;

    @ArgGroup(exclusive = true, multiplicity = "1",
              heading = "Output destination (exactly one required):%n")
    private OutputOptions output;

    static class OutputOptions {
        @Option(names = {"-d", "--database"}, description = "Write records to the database") boolean database;
        @Option(names = {"-o", "--stdout"},   description = "Write CSV to stdout")           boolean stdout;
        @Option(names = {"-e", "--stderr"},   description = "Write CSV to stderr")           boolean stderr;
        @Option(names = {"-n", "--null"},     description = "Discard output (dry run)")      boolean nullOutput;
        @Option(names = {"-f", "--file"}, paramLabel = "FILE",
                description = "Write CSV to specified file")                                 String file;
    }

    @Parameters(paramLabel = "FILE", description = "Input log files", arity = "1..*")
    private List<String> inputFiles;

    // Runtime state
    private ConfigData config;
    private JpaAccess jpaAccess;
    private BufferedWriter outFile;

    @Override
    public Integer call() {
        try {
            config = new ConfigRepository().load(verbose);
        } catch (ConfigRepository.ConfigurationException ex) {
            System.err.println("FATAL: Unable to load configuration: " + ex.getMessage());
            return 1;
        }

        try {
            openOutput();
            for (String inFile : inputFiles) {
                processFile(inFile);
            }
        } finally {
            closeOutput();
        }
        return 0;
    }

    private void processFile(String inFile) {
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

                outLineCounter += writeRow(row);

                if (inLineCounter % ToolsAndConstants.PROGRESS_FREQUENCY == 0) System.out.print("*");
            }
        } catch (IOException ex) {
            System.err.format("%nError reading '%s': %s%n", inFile, ex.getMessage());
            return;
        }

        if (output.database && jpaAccess != null) jpaAccess.commit();

        System.out.printf("%n%,d records read, %,d written.%n", inLineCounter, outLineCounter);
        if (verbose) System.out.printf("Date range: %s to %s.%n%n", lowDate, hiDate);
        else System.out.println();
    }

    private int writeRow(RowStringStorage row) {
        if (row.isDeleteRow()) return 0;
        try {
            if (output.database) return jpaAccess.insertRow(row);
            if (output.nullOutput) return 0;
            outFile.write(row.toString());
            outFile.newLine();
            return 1;
        } catch (IOException | RuntimeException ex) {
            logger.log(Level.SEVERE, "Error writing row", ex);
            closeOutput();
            throw new RuntimeException("Failed to write row", ex);
        }
    }

    private void openOutput() {
        if (output.database) {
            jpaAccess = new JpaAccess();
        }
        try {
            if (output.stderr) {
                outFile = new BufferedWriter(new OutputStreamWriter(System.err));
            } else if (output.stdout) {
                outFile = new BufferedWriter(new OutputStreamWriter(System.out));
            } else if (output.file != null) {
                File f = new File(output.file);
                if (!f.exists()) f.createNewFile();
                outFile = new BufferedWriter(new FileWriter(f));
            }
        } catch (IOException ex) {
            logger.log(Level.SEVERE, "Failed to open output", ex);
            throw new RuntimeException("Failed to open output", ex);
        }
    }

    private void closeOutput() {
        if (jpaAccess != null) {
            try { jpaAccess.close(); } catch (Exception ex) {
                logger.log(Level.WARNING, "Error closing database connection", ex);
            }
        }
        if (outFile != null) {
            try { outFile.flush(); outFile.close(); } catch (IOException ex) {
                logger.log(Level.WARNING, "Error closing output", ex);
            }
        }
    }

    // Package-private for testing via ImportCommandTest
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
        process1Field(row, field.toString(), ++fieldNumber);
    }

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
