package com.netscope.collector;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Runs a command directly with ProcessBuilder (no shell), capturing stdout/stderr and a timeout. */
public final class SystemCommandExecutor implements CommandExecutor {

    @Override
    public CommandResult execute(List<String> command, Duration timeout)
            throws IOException, InterruptedException {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(timeout, "timeout");
        if (command.isEmpty()) throw new IllegalArgumentException("command must not be empty");
        Process process = new ProcessBuilder(command).start();
        try (ExecutorService readers = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<String> stdout = readers.submit(
                    () -> new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            Future<String> stderr = readers.submit(
                    () -> new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8));
            boolean finished;
            try {
                finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException exception) {
                process.destroyForcibly();
                throw exception;
            }
            if (!finished) {
                process.destroyForcibly();
                process.waitFor();
                throw new IOException("Command timed out after " + timeout.toMillis() + " ms: " + command.getFirst());
            }
            try {
                return new CommandResult(process.exitValue(), stdout.get(), stderr.get());
            } catch (ExecutionException exception) {
                Throwable cause = exception.getCause();
                if (cause instanceof IOException io) throw io;
                throw new IOException("Unable to read command output", cause);
            }
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }
}
