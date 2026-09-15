package com.smartphonestore.warranty;

import jakarta.validation.constraints.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class WarrantyDtos {
    private WarrantyDtos() {}

    public enum CaseType { WARRANTY, SERVICE }
    public enum CaseStatus { OPEN, DIAGNOSING, WAITING_PARTS, READY, CLOSED, REJECTED }

    public record EligibleUnit(
            UUID saleId, String documentNumber, UUID saleItemId, UUID serialItemId,
            String description, String sku, String tracking, String customerName, String customerPhone,
            String imei1, String imei2, String serialNumber,
            LocalDate warrantyUntil, int remainingQuantity, boolean underWarranty, Instant soldAt
    ) {}

    public record CreateCase(
            @NotNull UUID saleItemId,
            UUID serialItemId,
            @NotNull CaseType type,
            @Min(1) @Max(1000000) int quantity,
            @NotBlank @Size(max=2000) String issue,
            @Size(max=1000) String receivedCondition,
            @Size(max=160) String contactName,
            @Size(max=30) String contactPhone,
            UUID assignedTo
    ) {}

    public record TransitionCase(
            @Min(0) long version,
            @NotNull CaseStatus status,
            @Size(max=2000) String diagnosis,
            @Size(max=2000) String resolution,
            @Size(max=2000) String note,
            UUID assignedTo
    ) {}

    public record CaseSummary(
            UUID id, String caseNumber, String type, String status,
            String documentNumber, String description, String sku, String serialLabel,
            String customerName, String contactName, String contactPhone,
            LocalDate coverageUntil, Instant openedAt, Instant updatedAt, long version
    ) {}

    public record EventView(
            UUID id, String eventType, String fromStatus, String toStatus,
            String note, String createdByName, Instant createdAt
    ) {}

    public record CaseDetail(
            CaseSummary summary, UUID saleId, UUID saleItemId, UUID serialItemId,
            int quantity, String issue, String receivedCondition, String diagnosis,
            String resolution, UUID assignedTo, String assignedToName, Instant closedAt,
            List<EventView> events
    ) {}
}
