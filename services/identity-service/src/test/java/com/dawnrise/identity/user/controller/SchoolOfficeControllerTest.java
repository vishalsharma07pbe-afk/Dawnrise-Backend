package com.dawnrise.identity.user.controller;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SchoolOfficeControllerTest {
    @Test
    void namesActiveOfficeHoldersOfTheSignedInPersonsSchoolOnly() {
        var jdbc = mock(NamedParameterJdbcTemplate.class);
        var admin = new SchoolOfficeController.OfficeHolder("ADMIN", "Asha Kelkar");
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenReturn(List.of(admin));
        var jwt = Jwt.withTokenValue("t").header("alg", "none").claim("organizationId", 8L).build();

        assertThat(new SchoolOfficeController(jdbc).list(jwt)).containsExactly(admin);
        var sql = ArgumentCaptor.forClass(String.class);
        var parameters = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc).query(sql.capture(), parameters.capture(), any(RowMapper.class));
        assertThat(sql.getValue()).contains("u.organization_id=:organizationId", "u.status='ACTIVE'", "'STUDENT','PARENT','TEACHER'")
                .doesNotContain("email", "phone");
        assertThat(parameters.getValue().getValue("organizationId")).isEqualTo(8L);
    }
}
