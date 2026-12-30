package com.dawnrise.identity.user.policy;

import com.dawnrise.identity.user.enums.UserRole;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Decides whose accounts a person may see or manage. Permissions say what they may do;
 * this says to whom, so that each office works only with its own people.
 */
@Component
public class UserManagementScope {

    /** Accounts whose holder outranks the offices that manage everyday staff. */
    public static final Set<UserRole> SENIOR_ROLES = Collections.unmodifiableSet(EnumSet.of(
            UserRole.ADMIN, UserRole.PRINCIPAL, UserRole.GOVERNING_AUTHORITY));

    private static final Set<UserRole> FAMILY_ROLES = Collections.unmodifiableSet(EnumSet.of(
            UserRole.STUDENT, UserRole.PARENT));

    private static final Set<UserRole> SCHOOL_WIDE_VIEWERS = Collections.unmodifiableSet(EnumSet.of(
            UserRole.ADMIN, UserRole.PRINCIPAL, UserRole.VICE_PRINCIPAL, UserRole.GOVERNING_AUTHORITY));

    public enum View { EVERYONE, STAFF, FAMILIES, NOBODY }

    public View viewFor(Collection<UserRole> actorRoles) {
        if (hasAny(actorRoles, SCHOOL_WIDE_VIEWERS)) {
            return View.EVERYONE;
        }
        boolean staff = actorRoles.contains(UserRole.HR);
        boolean families = actorRoles.contains(UserRole.ADMISSIONS_OFFICER);
        if (staff && families) {
            return View.EVERYONE;
        }
        return staff ? View.STAFF : families ? View.FAMILIES : View.NOBODY;
    }

    public boolean canView(Collection<UserRole> actorRoles, Collection<UserRole> targetRoles) {
        return switch (viewFor(actorRoles)) {
            case EVERYONE -> true;
            case STAFF -> !isFamilyOnly(targetRoles);
            case FAMILIES -> isFamilyOnly(targetRoles);
            case NOBODY -> false;
        };
    }

    /** Suspending, reactivating, closing an account, or changing its everyday roles. */
    public boolean canManage(Collection<UserRole> actorRoles, Collection<UserRole> targetRoles) {
        if (hasAny(targetRoles, SENIOR_ROLES)) {
            return actorRoles.contains(UserRole.GOVERNING_AUTHORITY);
        }
        if (actorRoles.contains(UserRole.ADMIN) || actorRoles.contains(UserRole.GOVERNING_AUTHORITY)) {
            return true;
        }
        return actorRoles.contains(UserRole.HR)
                && !isFamilyOnly(targetRoles)
                && !targetRoles.contains(UserRole.VICE_PRINCIPAL)
                && !targetRoles.contains(UserRole.HR);
    }

    /** Correcting details or resending the activation email before an account is first used. */
    public boolean canOnboard(Collection<UserRole> actorRoles, Collection<UserRole> targetRoles) {
        if (actorRoles.contains(UserRole.ADMIN) || actorRoles.contains(UserRole.GOVERNING_AUTHORITY)) {
            return true;
        }
        return canView(actorRoles, targetRoles) && !hasAny(targetRoles, SENIOR_ROLES);
    }

    /** Student and parent roles belong to admissions and administrators, not to HR. */
    public boolean canChangeRoutineRoles(Collection<UserRole> actorRoles, Collection<UserRole> changedRoles) {
        return actorRoles.contains(UserRole.ADMIN) || !hasAny(changedRoles, FAMILY_ROLES);
    }

    private static boolean isFamilyOnly(Collection<UserRole> roles) {
        return !roles.isEmpty() && FAMILY_ROLES.containsAll(roles);
    }

    private static boolean hasAny(Collection<UserRole> roles, Set<UserRole> expected) {
        return roles.stream().anyMatch(expected::contains);
    }
}
