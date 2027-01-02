package com.flownexus;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

@SpringBootApplication
@EnableScheduling
public class FlowNexusApplication {

    public static void main(String[] args) {
        loadDotEnvIfPresent();
        SpringApplication.run(FlowNexusApplication.class, args);
    }

    /**
     * Loads key=value pairs from the root .env file when launched directly from an IDE
     * or bare Maven command without run-api.ps1, without overriding existing env/system vars.
     */
    private static void loadDotEnvIfPresent() {
        List<Path> candidates = List.of(
                Path.of(".env"),
                Path.of("..", ".env"),
                Path.of("..", "..", ".env")
        );
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                try {
                    for (String rawLine : Files.readAllLines(candidate, StandardCharsets.UTF_8)) {
                        String line = rawLine.trim();
                        if (line.isEmpty() || line.startsWith("#")) {
                            continue;
                        }
                        int eqIdx = line.indexOf('=');
                        if (eqIdx < 1) {
                            continue;
                        }
                        String key = line.substring(0, eqIdx).trim();
                        String value = line.substring(eqIdx + 1).trim();
                        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                            value = value.substring(1, value.length() - 1);
                        }
                        if (System.getenv(key) == null && System.getProperty(key) == null && !value.isEmpty()) {
                            System.setProperty(key, value);
                        }
                    }
                } catch (IOException ignored) {
                    // Fall back to OS environment / application.yml defaults
                }
                break;
            }
        }
    }
}
