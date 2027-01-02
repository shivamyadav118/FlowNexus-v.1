package com.flownexus.modules.documentintelligence.infrastructure;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

@Component
public class LocalObjectStorageAdapter implements ObjectStoragePort {

    private final Path rootDir;

    public LocalObjectStorageAdapter(@Value("${flownexus.storage.local-dir:${java.io.tmpdir}/flownexus-docs}") String rootDir) {
        this.rootDir = Path.of(rootDir);
    }

    @Override
    public String store(UUID tenantId, String fileName, byte[] content) {
        String safeName = fileName.replaceAll("[^a-zA-Z0-9._-]", "_");
        String key = tenantId + "/" + UUID.randomUUID() + "-" + safeName;
        Path target = rootDir.resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
            return key;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to store uploaded document", ex);
        }
    }

    @Override
    public byte[] load(UUID tenantId, String storageKey) {
        if (storageKey == null || !storageKey.startsWith(tenantId.toString() + "/")) {
            throw new SecurityException("Cross-tenant storage access denied");
        }
        try {
            return Files.readAllBytes(rootDir.resolve(storageKey));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read stored document", ex);
        }
    }
}
