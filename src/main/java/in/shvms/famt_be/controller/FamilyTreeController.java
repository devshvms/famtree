package in.shvms.famt_be.controller;

import in.shvms.famt_be.dto.FamilyGraphDto;
import in.shvms.famt_be.service.FamilyTreeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/family-graph")
@RequiredArgsConstructor
@Tag(name = "Family graph", description = "The whole family as nodes and edges")
@SecurityRequirement(name = "bearerAuth")
public class FamilyTreeController {

    private final FamilyTreeService familyTreeService;

    @GetMapping
    @Operation(summary = "Get the family graph", description = "Every person and relationship, for drawing the tree")
    @PreAuthorize("@tenantGuard.isMember(#p0)")
    public ResponseEntity<FamilyGraphDto> getFamilyGraph(@PathVariable String tenantId) {
        return ResponseEntity.ok(familyTreeService.getFamilyGraph(tenantId));
    }
}
