package com.dawnrise.identity.permission.migration;

import com.dawnrise.identity.permission.enums.PermissionCode;
import com.dawnrise.identity.user.enums.UserRole;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class SchoolOperationsPermissionMigrationTest {
    private static final Path V73 = Path.of(
            "src/main/resources/db/migration/V73__add_school_operations_permissions.sql");
    private static final Path V74 = Path.of(
            "src/main/resources/db/migration/V74__add_department_student_record_and_visitor_permissions.sql");

    @Test
    void everySeededCodeAndRoleExistsInTheApplication() throws Exception {
        String sql = Files.readString(V73) + Files.readString(V74);
        Set<String> codes = Arrays.stream(PermissionCode.values()).map(Enum::name).collect(Collectors.toSet());
        Set<String> roles = Arrays.stream(UserRole.values()).map(Enum::name).collect(Collectors.toSet());

        var grants = Pattern.compile("\\('([A-Z_]+)','([A-Z_]+)'\\)").matcher(sql).results().toList();
        assertThat(grants).isNotEmpty().allSatisfy(grant -> {
            assertThat(roles).contains(grant.group(1));
            assertThat(codes).contains(grant.group(2));
        });
        assertThat(Pattern.compile("(?m)^\\('([A-Z_]+)', '").matcher(sql).results().map(match -> match.group(1)))
                .hasSize(37).allSatisfy(code -> assertThat(codes).contains(code));
    }

    @Test
    void familiesReceiveOnlySelfServicePermissions() throws Exception {
        assertThat(Pattern.compile("\\('(?:STUDENT|PARENT)','([A-Z_]+)'\\)").matcher(Files.readString(V73) + Files.readString(V74))
                .results().map(match -> match.group(1)))
                .isNotEmpty().allSatisfy(code -> assertThat(code).matches(".+_VIEW_SELF|FAMILY_CONCERN_CREATE"));
    }
}
