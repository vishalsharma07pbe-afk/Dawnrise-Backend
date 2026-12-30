package com.dawnrise.identity.user.controller;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Who holds which office at the person's own school ("who is the admin"): role and name only, for everyone who signs in
 * to that school. Contact details, accounts and teachers' classes are not part of it.
 */
@RestController
@RequestMapping("/api/v1/school-office")
@PreAuthorize("@organizationTokenSecurity.isOrganizationUser(authentication)")
public class SchoolOfficeController {
    private final NamedParameterJdbcTemplate jdbc;

    public SchoolOfficeController(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public List<OfficeHolder> list(@AuthenticationPrincipal Jwt jwt) {
        Number organization = jwt.getClaim("organizationId");
        return jdbc.query("""
                SELECT r.role, TRIM(CONCAT_WS(' ',u.first_name,NULLIF(u.middle_name,''),NULLIF(u.last_name,''))) display_name
                FROM users u JOIN user_roles r ON r.user_id=u.id
                WHERE u.organization_id=:organizationId AND u.status='ACTIVE'
                  AND r.role NOT IN ('STUDENT','PARENT','TEACHER')
                ORDER BY r.role,display_name LIMIT 200
                """, new MapSqlParameterSource("organizationId", organization.longValue()),
                (rs, row) -> new OfficeHolder(rs.getString("role"), rs.getString("display_name")));
    }

    public record OfficeHolder(String role, String displayName) {
    }
}
