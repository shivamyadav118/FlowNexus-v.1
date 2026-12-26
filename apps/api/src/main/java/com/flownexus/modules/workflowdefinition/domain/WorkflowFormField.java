package com.flownexus.modules.workflowdefinition.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workflow_form_fields")
public class WorkflowFormField {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "workflow_version_id", nullable = false)
    private UUID workflowVersionId;

    @Column(name = "phase_id", nullable = false)
    private UUID phaseId;

    @Column(name = "field_key", nullable = false)
    private String fieldKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "field_type", nullable = false)
    private FieldType fieldType;

    @Column(nullable = false)
    private String label;

    @Column(name = "help_text")
    private String helpText;

    @Column(nullable = false)
    private boolean required = false;

    @Column(name = "validation_json", columnDefinition = "TEXT")
    private String validationJson;

    @Column(name = "options_json", columnDefinition = "TEXT")
    private String optionsJson;

    @Column(name = "default_value")
    private String defaultValue;

    @Column(name = "field_order")
    private int fieldOrder;

    @Column(name = "visibility_json", columnDefinition = "TEXT")
    private String visibilityJson;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected WorkflowFormField() {}

    public WorkflowFormField(UUID tenantId, UUID workflowVersionId, UUID phaseId,
                              String fieldKey, FieldType fieldType, String label,
                              String helpText, boolean required, String validationJson,
                              String optionsJson, String defaultValue, int fieldOrder) {
        this.tenantId = tenantId;
        this.workflowVersionId = workflowVersionId;
        this.phaseId = phaseId;
        this.fieldKey = fieldKey;
        this.fieldType = fieldType;
        this.label = label;
        this.helpText = helpText;
        this.required = required;
        this.validationJson = validationJson;
        this.optionsJson = optionsJson;
        this.defaultValue = defaultValue;
        this.fieldOrder = fieldOrder;
    }

    public void update(UUID phaseId, String fieldKey, FieldType fieldType, String label,
                       String helpText, boolean required, String validationJson,
                       String optionsJson, String visibilityJson, String defaultValue, int fieldOrder) {
        this.phaseId = phaseId;
        this.fieldKey = fieldKey;
        this.fieldType = fieldType;
        this.label = label;
        this.helpText = helpText;
        this.required = required;
        this.validationJson = validationJson;
        this.optionsJson = optionsJson;
        this.visibilityJson = visibilityJson;
        this.defaultValue = defaultValue;
        this.fieldOrder = fieldOrder;
    }

    public void setFieldOrder(int fieldOrder) {
        this.fieldOrder = fieldOrder;
    }

    public void setVisibilityJson(String visibilityJson) {
        this.visibilityJson = visibilityJson;
    }

    public UUID getId()                   { return id; }
    public UUID getTenantId()             { return tenantId; }
    public UUID getWorkflowVersionId()    { return workflowVersionId; }
    public UUID getPhaseId()              { return phaseId; }
    public String getFieldKey()           { return fieldKey; }
    public FieldType getFieldType()       { return fieldType; }
    public String getVisibilityJson()     { return visibilityJson; }
    public String getLabel()              { return label; }
    public String getHelpText()           { return helpText; }
    public boolean isRequired()           { return required; }
    public String getValidationJson()     { return validationJson; }
    public String getOptionsJson()        { return optionsJson; }
    public String getDefaultValue()       { return defaultValue; }
    public int getFieldOrder()            { return fieldOrder; }
    public Instant getCreatedAt()         { return createdAt; }
}
