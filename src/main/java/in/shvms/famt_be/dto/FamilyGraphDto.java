package in.shvms.famt_be.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A whole family as nodes and edges, for drawing the tree in one request.
 */
public record FamilyGraphDto(
        List<PersonDto> people,
        List<ParentChildLink> parentChildLinks,
        List<SpousalLink> spousalLinks
) {
    public record ParentChildLink(UUID parentId, UUID childId, String relationshipType) {}

    /** One entry per couple, although the database holds an edge in each direction. */
    public record SpousalLink(UUID person1Id, UUID person2Id, String status,
                              LocalDate startDate, LocalDate endDate) {}
}
