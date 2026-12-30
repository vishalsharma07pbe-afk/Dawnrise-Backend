package com.dawnrise.school.operations.common;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;

/** The signed-in person, taken only from the verified token. */
public record OperationsActor(long organizationId, long userId, List<String> permissions) {
    public static OperationsActor from(Jwt jwt) {
        List<String> permissions = jwt.getClaimAsStringList("permissions");
        return new OperationsActor(((Number) jwt.getClaim("organizationId")).longValue(),
                Long.parseLong(jwt.getSubject()), permissions == null ? List.of() : List.copyOf(permissions));
    }

    public boolean can(String permission) {
        return permissions.contains(permission);
    }
}
