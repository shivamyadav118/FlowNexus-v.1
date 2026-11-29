package com.flownexus.modules.attachments.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "attachments")
public class Attachment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "uploaded_by", nullable = false)
    private UUID uploadedBy;

    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Column(name = "content_type", nullable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "storage_key", nullable = false)
    private String storageKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "scan_status", nullable = false)
    private ScanStatus scanStatus = ScanStatus.PENDING;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected Attachment() {}

    public Attachment(UUID tenantId, UUID organizationId, UUID instanceId, UUID uploadedBy,
                      String fileName, String contentType, long sizeBytes, String storageKey) {
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.instanceId = instanceId;
        this.uploadedBy = uploadedBy;
        this.fileName = fileName;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.storageKey = storageKey;
        this.scanStatus = ScanStatus.PENDING;
    }

    public void updateScanStatus(ScanStatus status) {
        this.scanStatus = status;
    }

    public UUID getId()             { return id; }
    public UUID getTenantId()       { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getInstanceId()     { return instanceId; }
    public UUID getUploadedBy()     { return uploadedBy; }
    public String getFileName()     { return fileName; }
    public String getContentType()  { return contentType; }
    public long getSizeBytes()      { return sizeBytes; }
    public String getStorageKey()   { return storageKey; }
    public ScanStatus getScanStatus(){ return scanStatus; }
    public Instant getCreatedAt()   { return createdAt; }
}
