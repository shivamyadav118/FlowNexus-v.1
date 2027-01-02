package com.flownexus.modules.documentintelligence.infrastructure;

import java.util.UUID;

/**
 * Storage abstraction (INFRA-DEC-01: Local FS in dev, S3-compatible object storage in prod).
 */
public interface ObjectStoragePort {

    String store(UUID tenantId, String fileName, byte[] content);

    byte[] load(UUID tenantId, String storageKey);
}
