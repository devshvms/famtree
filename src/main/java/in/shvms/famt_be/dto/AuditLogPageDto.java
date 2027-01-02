package in.shvms.famt_be.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public record AuditLogPageDto(List<Entry> items, long total, int page, int size) {

    /** {@code actor} is the username, or the raw ID once that user has been removed. */
    public record Entry(String id, OffsetDateTime timestamp, String actor, String action,
                        String entityType, String entityId, Map<String, Object> details) {}
}
