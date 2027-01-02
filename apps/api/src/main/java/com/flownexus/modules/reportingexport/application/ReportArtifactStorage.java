package com.flownexus.modules.reportingexport.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Secure, path-traversal-proof artifact storage for generated report exports (P-5).
 * Raw filesystem paths are never exposed in API DTOs.
 */
@Component
public class ReportArtifactStorage {

    private final Path baseDir;

    public ReportArtifactStorage(
            @Value("${flownexus.reports.storage-dir:${java.io.tmpdir}/flownexus-reports}") String storageDir) {
        this.baseDir = Path.of(storageDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.baseDir);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to initialize report artifact directory", ex);
        }
    }

    public String store(UUID tenantId, UUID jobId, String extension, byte[] bytes) {
        String safeExt = extension.replaceAll("[^a-zA-Z0-9]", "").toLowerCase();
        String key = tenantId + "/" + jobId + "." + safeExt;
        Path target = resolveSafe(key);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
            return key;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to write report artifact: " + ex.getMessage(), ex);
        }
    }

    public byte[] load(String storageKey) {
        Path target = resolveSafe(storageKey);
        if (!Files.exists(target)) {
            throw new IllegalStateException("Report artifact no longer exists.");
        }
        try {
            return Files.readAllBytes(target);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read report artifact: " + ex.getMessage(), ex);
        }
    }

    public void deleteQuietly(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) return;
        try {
            Path target = resolveSafe(storageKey);
            Files.deleteIfExists(target);
        } catch (Exception ignored) {
        }
    }

    private Path resolveSafe(String key) {
        if (key == null || key.contains("..") || key.startsWith("/") || key.startsWith("\\")) {
            throw new SecurityException("Invalid storage key.");
        }
        Path resolved = baseDir.resolve(key).normalize();
        if (!resolved.startsWith(baseDir)) {
            throw new SecurityException("Path traversal blocked.");
        }
        return resolved;
    }
}
