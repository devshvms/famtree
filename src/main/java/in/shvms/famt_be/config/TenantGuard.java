package in.shvms.famt_be.config;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Tenant check usable from {@code @PreAuthorize("@tenantGuard.isMember(#tenantId)")},
 * so a request for another family is refused before the controller runs.
 */
@Component("tenantGuard")
@RequiredArgsConstructor
public class TenantGuard {

    private final SecurityContextHelper securityContext;

    public boolean isMember(String tenantId) {
        return tenantId != null && tenantId.equals(securityContext.getCurrentTenantId());
    }

    public boolean isAdmin(String tenantId) {
        return isMember(tenantId) && securityContext.isTenantAdmin();
    }
}
