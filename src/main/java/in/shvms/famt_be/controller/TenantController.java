package in.shvms.famt_be.controller;

import in.shvms.famt_be.config.SecurityContextHelper;
import in.shvms.famt_be.dto.TenantDto;
import in.shvms.famt_be.service.TenantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}")
@RequiredArgsConstructor
@Tag(name = "Family", description = "The family (tenant) itself")
@SecurityRequirement(name = "bearerAuth")
public class TenantController {

    private final TenantService tenantService;
    private final SecurityContextHelper securityContext;

    @GetMapping
    @Operation(summary = "Get the family's name")
    @PreAuthorize("@tenantGuard.isMember(#p0)")
    public ResponseEntity<?> getTenant(@PathVariable String tenantId) {
        var tenant = tenantService.findTenant(tenantId);
        return tenant.isPresent()
                ? ResponseEntity.ok(TenantDto.from(tenant.get()))
                : ResponseEntity.status(404).body(Map.of("error", "Family not found"));
    }

    @PutMapping
    @Operation(summary = "Rename the family")
    @PreAuthorize("@tenantGuard.isAdmin(#p0)")
    public ResponseEntity<?> renameTenant(@PathVariable String tenantId, @RequestBody TenantDto request) {
        // IllegalArgumentException becomes a 400 in GlobalControllerAdvise
        return ResponseEntity.ok(TenantDto.from(tenantService.renameTenant(
                tenantId, securityContext.getCurrentUserId(), request.name())));
    }
}
