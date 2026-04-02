package com.s4apps.logpipe;

import com.s4apps.logpipe.command.CheckCommand;
import com.s4apps.logpipe.command.DeleteOldCommand;
import com.s4apps.logpipe.command.ImportCommand;
import com.s4apps.logpipe.command.RebuildCommand;
import com.s4apps.logpipe.command.SyncCrmCommand;
import picocli.CommandLine;
import picocli.CommandLine.Command;

@Command(
    name = "logpipe",
    subcommands = {
        ImportCommand.class,
        RebuildCommand.class,
        CheckCommand.class,
        DeleteOldCommand.class,
        SyncCrmCommand.class,
        CommandLine.HelpCommand.class
    },
    mixinStandardHelpOptions = true,
    description = "Apache log pipeline and EspoCRM sync tool.",
    synopsisSubcommandLabel = "COMMAND"
)
public class Main {
    public static void main(String[] args) {
        System.exit(new CommandLine(new Main()).execute(args));
    }
}
