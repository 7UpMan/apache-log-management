package com.s4apps.logpipe.command;

import picocli.CommandLine.Command;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import java.util.concurrent.Callable;

@Command(
    name = "version",
    description = "Print the version and build timestamp of this JAR.",
    mixinStandardHelpOptions = true
)
public class VersionCommand implements Callable<Integer> {

    @Override
    public Integer call() {
        Properties props = new Properties();
        try (InputStream in = VersionCommand.class.getResourceAsStream("/version.properties")) {
            if (in == null) {
                System.out.println("Version information not available");
                return 1;
            }
            props.load(in);
            System.out.println("Version: " + props.getProperty("build.version", "unknown"));
            System.out.println("Built:   " + props.getProperty("build.timestamp", "unknown"));
        } catch (IOException e) {
            System.out.println("Error reading version: " + e.getMessage());
            return 1;
        }
        return 0;
    }
}