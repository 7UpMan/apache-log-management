package com.s4apps.logpipe.command;

import com.s4apps.logpipe.LogRepository;
import picocli.CommandLine.Command;

import java.util.concurrent.Callable;

// Runs three categories of sanity check against the database and prints a report.
//
// 1. Delete checks — counts rows that match a delete rule but haven't been deleted.
//    A non-zero result means a rule was added after the last import/rebuild.
//
// 2. Ignore flag checks — for each ignore dimension (IP, URL, server, method)
//    counts how many rows *should* be ignored (match the rule table) versus how
//    many *are* flagged. They should be equal; a mismatch means rebuild is needed.
//
// 3. Bitmask check — verifies that the ignoreReason integer on each row equals
//    the sum of its individual boolean flags. Inconsistency here would indicate
//    a bug or a manual DB edit.
@Command(
    name = "check",
    description = "Validate database integrity: delete rules, ignore flags, and bitmask consistency.",
    mixinStandardHelpOptions = true
)
public class CheckCommand implements Callable<Integer> {

    @Override
    public Integer call() {
        System.out.println("Checking database sanity");

        LogRepository jpa = new LogRepository();
        try {
            runDeleteChecks(jpa);
            runIgnoreChecks(jpa);
        } finally {
            jpa.close();
        }
        return 0;
    }

    private void runDeleteChecks(LogRepository jpa) {
        System.out.println("\nChecking: records that should have been deleted?");
        printDeleteCheck("IPs",     jpa.countDeleteIpMatches());
        printDeleteCheck("URLs",    jpa.countDeleteUrlMatches());
        printDeleteCheck("Servers", jpa.countDeleteServerMatches());
        printDeleteCheck("Methods", jpa.countDeleteMethodMatches());
    }

    private void runIgnoreChecks(LogRepository jpa) {
        System.out.println("\nChecking: ignore flags set correctly?");
        printMatchCheck("IPs",     jpa.countIgnoreIpMatches(),     jpa.countIgnoreIpFlagged());
        printMatchCheck("URLs",    jpa.countIgnoreUrlMatches(),    jpa.countIgnoreUrlFlagged());
        printMatchCheck("Servers", jpa.countIgnoreServerMatches(), jpa.countIgnoreServerFlagged());
        printMatchCheck("Methods", jpa.countIgnoreMethodMatches(), jpa.countIgnoreMethodFlagged());
        System.out.println("- Bot records flagged: " + jpa.countIgnoreBotFlagged());

        // The ignoreReason column stores a bitmask that must equal the sum of the
        // individual boolean flag columns (ignoreIp*2 + ignoreUrl*4 + ...).
        // CheckCommand verifies this is always the case.
        System.out.print("Checking ignoreReason bitmask ... ");
        long mismatch = jpa.countIgnoreReasonMismatch();
        if (mismatch != 0) System.err.println("\n** " + mismatch + " ignoreReasons don't add up");
        else System.out.println("Ok");
    }

    private void printDeleteCheck(String label, long count) {
        System.out.print("- " + label + " ... ");
        if (count != 0) System.err.println("\n** " + count + " " + label + " that should have been deleted.");
        else System.out.println("Ok");
    }

    private void printMatchCheck(String label, long expected, long actual) {
        System.out.print("- " + label + " ... ");
        if (expected != actual)
            System.err.println("\n** " + expected + " matches but " + actual + " flagged — should be equal.");
        else System.out.println("Ok — matched on " + expected + " rows");
    }
}
