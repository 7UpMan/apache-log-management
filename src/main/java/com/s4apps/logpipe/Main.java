package com.s4apps.logpipe;

import com.s4apps.logpipe.command.CheckCommand;
import com.s4apps.logpipe.command.DeleteOldCommand;
import com.s4apps.logpipe.command.ImportCommand;
import com.s4apps.logpipe.command.RebuildCommand;
import com.s4apps.logpipe.command.SyncCrmCommand;
import com.s4apps.logpipe.command.VersionCommand;
import picocli.CommandLine;
import picocli.CommandLine.Command;

// @Command turns this class into a Picocli command descriptor.
// The annotation is processed at compile time (via the picocli-codegen annotation
// processor in pom.xml) to generate reflection metadata, which means the CLI
// works correctly even in environments where reflection is restricted (e.g. GraalVM
// native images). At runtime Picocli reads those descriptors to parse arguments.
//
// 'name' is the program name shown in --help output.
//
// 'subcommands' lists every sub-command class. Each of those classes carries its
// own @Command annotation that defines its name, options, and logic. Picocli uses
// the first argument on the command line to pick which subcommand to run, so:
//   ./run.sh import ...    → runs ImportCommand
//   ./run.sh sync-crm ...  → runs SyncCrmCommand
//   etc.
//
// 'CommandLine.HelpCommand.class' is a built-in Picocli subcommand that handles
//   ./run.sh help <subcommand>
// and prints detailed help for that subcommand.
//
// 'mixinStandardHelpOptions = true' adds --help and --version to this top-level
// command for free, without us having to declare those options manually.
//
// 'synopsisSubcommandLabel = "COMMAND"' controls how the usage line reads:
//   Usage: logpipe COMMAND
// rather than Picocli's default [COMMAND].
@Command(
    name = "logpipe",
    subcommands = {
        ImportCommand.class,
        RebuildCommand.class,
        CheckCommand.class,
        DeleteOldCommand.class,
        SyncCrmCommand.class,
        VersionCommand.class,
        CommandLine.HelpCommand.class
    },
    mixinStandardHelpOptions = true,
    description = "Apache log pipeline and EspoCRM sync tool.",
    synopsisSubcommandLabel = "COMMAND"
)
public class Main {
    public static void main(String[] args) {
        // CommandLine wraps our Main instance and handles all argument parsing.
        // execute() parses 'args', dispatches to the right subcommand's call()
        // method, and returns an exit code (0 = success, non-zero = error).
        // System.exit() forwards that code to the shell so scripts like
        // get-logs.sh can detect failures with 'set -e'.
        System.exit(new CommandLine(new Main()).execute(args));
    }
}
