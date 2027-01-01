package in.shvms.famt_be.service;

import in.shvms.famt_be.dto.FamilyGraphDto;
import in.shvms.famt_be.dto.PersonDto;
import in.shvms.famt_be.entity.Gender;
import lombok.RequiredArgsConstructor;
import org.neo4j.driver.Record;
import org.neo4j.driver.Value;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.UUID;
import java.util.function.Function;
import java.util.Collection;
import java.util.List;

/**
 * Reads a family as a graph.
 *
 * <p>Uses {@link Neo4jClient} rather than the repositories on purpose: loading
 * {@code Person} entities follows every relationship of every relative, while
 * the tree only needs flat nodes and edges.
 */
@Service
@RequiredArgsConstructor
public class FamilyTreeService {

    private static final String PEOPLE = """
            MATCH (p:Person {tenantId: $tenantId})
            RETURN p,
                   head([(p)-[:MEMBER_OF]->(l:Lineage) | l.id]) AS lineageId,
                   head([(p)-[:RESIDES_AT]->(r:Location) | r.id]) AS residenceId,
                   head([(p)-[:BORN_IN_EVENT]->(b:Event) | b.id]) AS birthEventId,
                   head([(p)-[:DEATH_EVENT]->(d:Event) | d.id]) AS deathEventId
            ORDER BY p.dateOfBirth, p.firstName
            """;

    private static final String PARENT_CHILD = """
            MATCH (parent:Person {tenantId: $tenantId})-[r:PARENT_CHILD]->(child:Person {tenantId: $tenantId})
            RETURN DISTINCT parent.id AS parentId, child.id AS childId, r.relationshipType AS type
            """;

    private static final String SPOUSAL = """
            MATCH (a:Person {tenantId: $tenantId})-[r:SPOUSAL]-(b:Person {tenantId: $tenantId})
            WHERE a.id < b.id
            WITH a, b, head(collect(r)) AS r
            RETURN a.id AS person1Id, b.id AS person2Id, r.status AS status,
                   r.startDate AS startDate, r.endDate AS endDate
            """;

    private final Neo4jClient neo4j;

    public FamilyGraphDto getFamilyGraph(String tenantId) {
        return new FamilyGraphDto(
                query(PEOPLE, tenantId, PersonDto.class, FamilyTreeService::toPerson),
                query(PARENT_CHILD, tenantId, FamilyGraphDto.ParentChildLink.class,
                        row -> new FamilyGraphDto.ParentChildLink(
                                uuid(row.get("parentId")), uuid(row.get("childId")), text(row.get("type")))),
                query(SPOUSAL, tenantId, FamilyGraphDto.SpousalLink.class,
                        row -> new FamilyGraphDto.SpousalLink(
                                uuid(row.get("person1Id")), uuid(row.get("person2Id")), text(row.get("status")),
                                date(row.get("startDate")), date(row.get("endDate")))));
    }

    private <T> List<T> query(String cypher, String tenantId, Class<T> type, Function<Record, T> mapper) {
        Collection<T> rows = neo4j.query(cypher)
                .bind(tenantId).to("tenantId")
                .fetchAs(type)
                .mappedBy((typeSystem, row) -> mapper.apply(row))
                .all();
        return List.copyOf(rows);
    }

    private static PersonDto toPerson(Record row) {
        Value p = row.get("p");
        LocalDate dateOfDeath = date(p.get("dateOfDeath"));
        boolean deceased = dateOfDeath != null || p.get("deceased").asBoolean(false);
        return PersonDto.forResponse(
                uuid(p.get("id")), text(p.get("firstName")), text(p.get("lastName")),
                text(p.get("maidenName")), text(p.get("petName")),
                Gender.valueOf(p.get("gender").asString(Gender.UNKNOWN.name())),
                date(p.get("dateOfBirth")), dateOfDeath,
                uuid(row.get("lineageId")), text(row.get("residenceId")),
                uuid(row.get("birthEventId")), uuid(row.get("deathEventId")),
                deceased, text(p.get("biography")));
    }

    private static String text(Value value) {
        return value.isNull() ? null : value.asString();
    }

    private static LocalDate date(Value value) {
        return value.isNull() ? null : value.asLocalDate();
    }

    private static UUID uuid(Value value) {
        return value.isNull() ? null : UUID.fromString(value.asString());
    }
}
