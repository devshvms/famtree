package in.shvms.famt_be.dto;

import in.shvms.famt_be.entity.Tenant;

public record TenantDto(String id, String name) {
    public static TenantDto from(Tenant tenant) {
        return new TenantDto(tenant.getId(), tenant.getName());
    }
}
