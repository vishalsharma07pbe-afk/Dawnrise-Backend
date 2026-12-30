package com.dawnrise.identity.user.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/** Finds active students or staff for the school operations modules, and invited ones only when asked for. */
@RestController
@RequestMapping("/internal/v1/organizations/{organizationId}/people-directory")
@PreAuthorize("hasRole('INTERNAL_SERVICE') and authentication.name == 'school-service'")
public class InternalPeopleDirectoryController {
    private final NamedParameterJdbcTemplate jdbc;

    public InternalPeopleDirectoryController(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostMapping("/search")
    public List<PersonView> search(@PathVariable long organizationId, @Valid @RequestBody SearchRequest request) {
        if (request.userIds() != null && request.userIds().isEmpty()) {
            return List.of();
        }
        String query = request.query() == null ? "" : request.query().trim().toLowerCase();
        var parameters = new MapSqlParameterSource("organizationId", organizationId)
                .addValue("query", query)
                .addValue("limit", request.limit())
                .addValue("statuses", Boolean.TRUE.equals(request.includeInvited())
                        ? List.of("ACTIVE", "PENDING_ACTIVATION") : List.of("ACTIVE"));
        String kind = switch (request.kind()) {
            case STUDENT -> "EXISTS (SELECT 1 FROM user_roles r WHERE r.user_id=u.id AND r.role='STUDENT')";
            case TEACHER -> "EXISTS (SELECT 1 FROM user_roles r WHERE r.user_id=u.id AND r.role='TEACHER')";
            case STAFF -> "EXISTS (SELECT 1 FROM user_roles r WHERE r.user_id=u.id AND r.role NOT IN ('STUDENT','PARENT'))";
        };
        String ids = "";
        if (request.userIds() != null) {
            ids = " AND u.id IN (:userIds)";
            parameters.addValue("userIds", request.userIds());
        }
        return jdbc.query("""
                SELECT u.id, u.username, TRIM(CONCAT_WS(' ',u.first_name,NULLIF(u.middle_name,''),NULLIF(u.last_name,''))) display_name
                FROM users u
                WHERE u.organization_id=:organizationId AND u.status IN (:statuses)
                  AND (:query='' OR POSITION(:query IN LOWER(CONCAT_WS(' ',u.first_name,NULLIF(u.middle_name,''),NULLIF(u.last_name,''))))>0
                       OR POSITION(:query IN LOWER(u.username))>0)
                  AND\s""" + kind + ids + " ORDER BY display_name,u.id LIMIT :limit",
                parameters, (rs, row) -> new PersonView(rs.getLong("id"), rs.getString("display_name"),
                        rs.getString("username")));
    }

    public enum Kind { STUDENT, STAFF, TEACHER }

    public record SearchRequest(@NotNull Kind kind, @Size(max = 120) String query,
                                @Size(max = 5000) Set<Long> userIds, @Min(1) @Max(5000) int limit,
                                Boolean includeInvited) {}

    public record PersonView(long userId, String displayName, String username) {}
}
