package com.netscope.collector;

/** Captured result of an allow-listed, read-only command invocation. */
public record CommandResult(int exitCode, String stdout, String stderr) {
    public boolean succeeded() {
        return exitCode == 0;
    }
}
