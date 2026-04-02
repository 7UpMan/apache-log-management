package com.s4apps.logpipe.command;

import com.s4apps.logpipe.JpaAccess;
import picocli.CommandLine.Command;

import java.util.concurrent.Callable;

@Command(
    name = "check",
    description = "Validate database integrity: delete rules, ignore flags, and bitmask consistency.",
    mixinStandardHelpOptions = true
)
public class CheckCommand implements Callable<Integer> {

    @Override
    public Integer call() {
        System.out.println("Checking database sanity");

        JpaAccess jpa = new JpaAccess();
        try {
            runDeleteChecks(jpa);
            runIgnoreChecks(jpa);
        } finally {
            jpa.close();
        }
        return 0;
    }

    private void runDeleteChecks(JpaAccess jpa) {
        System.out.println("\nChecking: records that should have been deleted?");
        printDeleteCheck("IPs",     jpa.countDeleteIpMatches());
        printDeleteCheck("URLs",    jpa.countDeleteUrlMatches());
        printDeleteCheck("Servers", jpa.countDeleteServerMatches());
        printDeleteCheck("Methods", jpa.countDeleteMethodMatches());
    }

    private void runIgnoreChecks(JpaAccess jpa) {
        System.out.println("\nChecking: ignore flags set correctly?");
        printMatchCheck("IPs",     jpa.countIgnoreIpMatches(),     jpa.countIgnoreIpFlagged());
        printMatchCheck("URLs",    jpa.countIgnoreUrlMatches(),    jpa.countIgnoreUrlFlagged());
        printMatchCheck("Servers", jpa.countIgnoreServerMatches(), jpa.countIgnoreServerFlagged());
        printMatchCheck("Methods", jpa.countIgnoreMethodMatches(), jpa.countIgnoreMethodFlagged());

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
