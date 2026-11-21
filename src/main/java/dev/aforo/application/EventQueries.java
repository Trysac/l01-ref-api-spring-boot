package dev.aforo.application;

import dev.aforo.application.model.EventEntity;
import dev.aforo.domain.EventStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Event listing with optional filters, ordered by {@code start} then creation order (spec §3.3),
 * paginated by keyset. The wire status filter is translated to stored status and end time.
 */
@Component
public class EventQueries {

    private final EntityManager em;

    EventQueries(EntityManager em) {
        this.em = em;
    }

    /**
     * Filters of {@code GET /events}; null fields are not applied.
     *
     * @param from          {@code start >= from}
     * @param to            {@code start < to}
     * @param venueId       venue
     * @param q             case-insensitive title substring
     * @param status        wire status
     * @param includeDrafts false for members (drafts are invisible to them)
     */
    public record Filter(Instant from, Instant to, UUID venueId, String q, EventStatus status, boolean includeDrafts) {
    }

    /**
     * @param orgId      organization
     * @param filter     filters
     * @param now        business clock (derives {@code finished})
     * @param afterStart start of the previous page's last row, or null for the first page
     * @param afterSeq   sequence of the previous page's last row
     * @param limit      rows to fetch
     * @return events
     */
    public List<EventEntity> page(UUID orgId, Filter filter, Instant now, Instant afterStart, long afterSeq, int limit) {
        StringBuilder jpql = new StringBuilder("select e from EventEntity e where e.orgId = :orgId");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("orgId", orgId);
        if (!filter.includeDrafts()) {
            jpql.append(" and e.status <> :draft");
            params.put("draft", EventStatus.DRAFT);
        }
        if (filter.from() != null) {
            jpql.append(" and e.start >= :from");
            params.put("from", filter.from());
        }
        if (filter.to() != null) {
            jpql.append(" and e.start < :to");
            params.put("to", filter.to());
        }
        if (filter.venueId() != null) {
            jpql.append(" and e.venueId = :venueId");
            params.put("venueId", filter.venueId());
        }
        if (filter.q() != null) {
            jpql.append(" and lower(e.title) like :q escape '\\'");
            params.put("q", "%" + likeEscape(filter.q().toLowerCase(java.util.Locale.ROOT)) + "%");
        }
        if (filter.status() != null) {
            switch (filter.status()) {
                case DRAFT, CANCELLED -> {
                    jpql.append(" and e.status = :status");
                    params.put("status", filter.status());
                }
                case PUBLISHED -> {
                    jpql.append(" and e.status = :status and e.end > :now");
                    params.put("status", EventStatus.PUBLISHED);
                    params.put("now", now);
                }
                case FINISHED -> {
                    jpql.append(" and e.status = :status and e.end <= :now");
                    params.put("status", EventStatus.PUBLISHED);
                    params.put("now", now);
                }
                default -> throw new IllegalStateException();
            }
        }
        if (afterStart != null) {
            jpql.append(" and (e.start > :afterStart or (e.start = :afterStart and e.seq > :afterSeq))");
            params.put("afterStart", afterStart);
            params.put("afterSeq", afterSeq);
        }
        jpql.append(" order by e.start, e.seq");
        TypedQuery<EventEntity> query = em.createQuery(jpql.toString(), EventEntity.class);
        params.forEach(query::setParameter);
        return query.setMaxResults(limit).getResultList();
    }

    private static String likeEscape(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
