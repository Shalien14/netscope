package com.netscope.collector;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

/** Executes a fixed command argument list without a shell. */
@FunctionalInterface
public interface CommandExecutor {
    CommandResult execute(List<String> command, Duration timeout) throws IOException, InterruptedException;
}
