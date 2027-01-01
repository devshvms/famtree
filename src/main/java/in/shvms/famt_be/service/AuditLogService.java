package in.shvms.famt_be.service;

import in.shvms.famt_be.dto.AuditLogPageDto;
import in.shvms.famt_be.entity.AuditLog;
import in.shvms.famt_be.entity.User;
import in.shvms.famt_be.repositories.mongo.UserRepository;
import in.shvms.famt_be.util.Timestamps;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AuditLogService {

    private static final int MAX_PAGE_SIZE = 100;

    private final MongoTemplate mongoTemplate;
    private final UserRepository userRepo;

    public AuditLogPageDto search(String tenantId, String entityType, String action,
                                  LocalDate from, LocalDate to, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);

        Query query = new Query(Criteria.where("tenantId").is(tenantId));
        if (entityType != null && !entityType.isBlank()) {
            query.addCriteria(Criteria.where("entityType").is(entityType));
        }
        if (action != null && !action.isBlank()) {
            query.addCriteria(Criteria.where("action").is(action));
        }
        if (from != null || to != null) {
            Criteria timestamp = Criteria.where("timestamp");
            if (from != null) {
                timestamp = timestamp.gte(from.atStartOfDay());
            }
            if (to != null) {
                timestamp = timestamp.lt(to.plusDays(1).atStartOfDay()); // "to" is inclusive
            }
            query.addCriteria(timestamp);
        }

        long total = mongoTemplate.count(query, AuditLog.class);
        List<AuditLog> logs = mongoTemplate.find(
                query.with(Sort.by(Sort.Direction.DESC, "timestamp"))
                        .skip((long) safePage * safeSize)
                        .limit(safeSize),
                AuditLog.class);

        Map<String, String> usernames = userRepo.findAllByTenantId(tenantId).stream()
                .collect(Collectors.toMap(User::getId, User::getUsername));
        List<AuditLogPageDto.Entry> items = logs.stream()
                .map(log -> new AuditLogPageDto.Entry(
                        log.getId(), Timestamps.withOffset(log.getTimestamp()),
                        usernames.getOrDefault(log.getUserId(), log.getUserId()),
                        log.getAction(), log.getEntityType(), log.getEntityId(), log.getDetails()))
                .toList();
        return new AuditLogPageDto(items, total, safePage, safeSize);
    }
}
