package com.dawnrise.identity.user.policy;

import com.dawnrise.identity.user.enums.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Set;

import static com.dawnrise.identity.user.enums.UserRole.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserManagementScopeTest {
    private final UserManagementScope scope = new UserManagementScope();

    @ParameterizedTest
    @EnumSource(value = UserRole.class, names = {"ADMIN", "PRINCIPAL", "GOVERNING_AUTHORITY"})
    void onlyTheGoverningAuthorityManagesSeniorAccounts(UserRole senior) {
        assertTrue(scope.canManage(Set.of(GOVERNING_AUTHORITY), Set.of(senior)));
        assertFalse(scope.canManage(Set.of(ADMIN), Set.of(senior)));
        assertFalse(scope.canManage(Set.of(HR), Set.of(senior, TEACHER)));
    }

    @Test
    void hrWorksWithStaffAndNotFamiliesOrItself() {
        assertTrue(scope.canManage(Set.of(HR), Set.of(TEACHER)));
        assertTrue(scope.canManage(Set.of(HR), Set.of(TEACHER, PARENT)));
        assertFalse(scope.canManage(Set.of(HR), Set.of(STUDENT)));
        assertFalse(scope.canManage(Set.of(HR), Set.of(PARENT)));
        assertFalse(scope.canManage(Set.of(HR), Set.of(HR)));
        assertFalse(scope.canManage(Set.of(HR), Set.of(VICE_PRINCIPAL)));
        assertFalse(scope.canChangeRoutineRoles(Set.of(HR), Set.of(STUDENT)));
    }

    @Test
    void eachOfficeSeesItsOwnPeople() {
        assertTrue(scope.canView(Set.of(ADMISSIONS_OFFICER), Set.of(STUDENT)));
        assertFalse(scope.canView(Set.of(ADMISSIONS_OFFICER), Set.of(TEACHER, PARENT)));
        assertTrue(scope.canView(Set.of(HR), Set.of(TEACHER, PARENT)));
        assertFalse(scope.canView(Set.of(HR), Set.of(PARENT)));
        assertEquals(UserManagementScope.View.NOBODY, scope.viewFor(Set.of(TEACHER)));
        assertEquals(UserManagementScope.View.EVERYONE, scope.viewFor(Set.of(PRINCIPAL)));
    }
}
