package in.shvms.famt_be.service;

import in.shvms.famt_be.entity.AuditLog;
import in.shvms.famt_be.entity.Tenant;
import in.shvms.famt_be.repositories.mongo.AuditLogRepository;
import in.shvms.famt_be.repositories.mongo.TenantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class TenantService {

    private static final int MAX_NAME_LENGTH = 100;

    private final TenantRepository tenantRepository;
    private final AuditLogRepository auditLogRepository;

    public Tenant createTenant(String name) {
        Tenant tenant = new Tenant();
        tenant.setName(name);
        tenant.setCreatedAt(LocalDateTime.now());
        return tenantRepository.save(tenant);
    }

    public Optional<Tenant> findTenant(String tenantId) {
        return tenantRepository.findById(tenantId);
    }

    public Tenant renameTenant(String tenantId, String userId, String name) {
        if (name == null || name.isBlank() || name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("Family name must be 1 to " + MAX_NAME_LENGTH + " characters");
        }
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new IllegalArgumentException("Family not found"));
        String oldName = tenant.getName();
        tenant.setName(name.trim());
        tenant.setUpdatedAt(LocalDateTime.now());
        Tenant saved = tenantRepository.save(tenant);
        auditLogRepository.save(new AuditLog(null, tenantId, LocalDateTime.now(), userId, "UPDATE", "Tenant",
                tenantId, Map.of("oldName", String.valueOf(oldName), "newName", saved.getName()), null));
        return saved;
    }
}
