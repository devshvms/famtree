package in.shvms.famt_be.controller;

import in.shvms.famt_be.dto.AuditLogPageDto;
import in.shvms.famt_be.service.AuditLogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/audit-logs")
@RequiredArgsConstructor
@Tag(name = "Audit log", description = "Who changed what, and when")
@SecurityRequirement(name = "bearerAuth")
public class AuditLogController {

    private final AuditLogService auditLogService;

    @GetMapping
    @Operation(summary = "Search the audit log", description = "Newest first. Pages start at 0.")
    @PreAuthorize("@tenantGuard.isAdmin(#p0)")
    public ResponseEntity<AuditLogPageDto> search(
            @PathVariable String tenantId,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(auditLogService.search(tenantId, entityType, action, from, to, page, size));
    }
}
