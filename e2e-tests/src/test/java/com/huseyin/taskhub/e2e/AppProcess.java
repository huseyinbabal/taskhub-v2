package com.huseyin.taskhub.e2e;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * One app started with {@code java -jar}, the way it runs for real. Its output goes to {@code target/e2e-logs/}, and
 * {@link #logTail()} shows the end of it when a test fails.
 */
final class AppProcess {

    private final String name;
    private final Path jar;
    private final Map<String, String> environment;
    private final List<String> arguments;
    private final Path log;
    private Process process;

    AppProcess(String name, String jarProperty, Map<String, String> environment, List<String> arguments) {
        this.name = name;
        this.jar = Path.of(required(jarProperty));
        this.environment = environment;
        this.arguments = arguments;
        this.log = Path.of(required("e2e.logs")).resolve(name + ".log");
        try {
            Files.deleteIfExists(log); // left over from an earlier run
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    synchronized void start() {
        if (isRunning()) {
            return;
        }
        List<String> command = new ArrayList<>();
        command.add(ProcessHandle.current().info().command().orElse("java"));
        command.add("--enable-native-access=ALL-UNNAMED"); // as in the Dockerfiles
        command.add("-jar");
        command.add(jar.toString());
        command.addAll(arguments);
        try {
            Files.createDirectories(log.getParent());
            ProcessBuilder builder = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()));
            builder.environment().putAll(environment);
            process = builder.start();
        } catch (IOException e) {
            throw new UncheckedIOException("could not start " + name, e);
        }
    }

    /** SIGTERM, i.e. a graceful shutdown, and waits for the process to exit. */
    synchronized void stop() {
        if (process == null) {
            return;
        }
        process.destroy();
        try {
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        process = null;
    }

    synchronized boolean isRunning() {
        return process != null && process.isAlive();
    }

    List<String> logLines() throws IOException {
        return Files.readAllLines(log);
    }

    String logTail() {
        try {
            List<String> lines = Files.readAllLines(log);
            return name + " log (last 40 lines):\n"
                    + String.join("\n", lines.subList(Math.max(0, lines.size() - 40), lines.size()));
        } catch (IOException e) {
            return name + " log unavailable: " + e.getMessage();
        }
    }

    @Override
    public String toString() {
        return name;
    }

    static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String required(String property) {
        String value = System.getProperty(property);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(property + " is not set; run through Maven (./mvnw verify)");
        }
        return value;
    }
}
