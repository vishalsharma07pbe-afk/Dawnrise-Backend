package com.dawnrise.school.operations.common;

import com.dawnrise.school.communication.CommunicationDirectoryGateway;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import com.dawnrise.school.school.provisioning.IdentityProvisioningProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Set;

/** Resolves students, staff and guardians from their owning services. */
@Component
public class PeopleDirectory {
    public static final int MAX_GROUP_SIZE = 5000;

    private final RestClient identity;
    private final IdentityProvisioningProperties properties;
    private final CommunicationDirectoryGateway communication;

    public PeopleDirectory(@Qualifier("identityProvisioningRestClient") RestClient identity,
                           IdentityProvisioningProperties properties,
                           CommunicationDirectoryGateway communication) {
        this.identity = identity;
        this.properties = properties;
        this.communication = communication;
    }

    public enum Kind { STUDENT, STAFF, TEACHER }

    public List<Person> search(long organizationId, Kind kind, String query) {
        return find(organizationId, new SearchRequest(kind, query, null, 50));
    }

    public Person requireStudent(long organizationId, long userId) {
        return require(organizationId, Kind.STUDENT, userId, "Choose an active student from this school");
    }

    /** A new student can be linked to their admission before they have set a password. */
    public Person requireStudentOrInvited(long organizationId, long userId) {
        return find(organizationId, new SearchRequest(Kind.STUDENT, null, Set.of(userId), 1, true)).stream().findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Choose a student from this school"));
    }

    public Person requireStaff(long organizationId, long userId) {
        return require(organizationId, Kind.STAFF, userId, "Choose an active member of staff from this school");
    }

    /** Library borrowers can be students or staff. */
    public Person requireMember(long organizationId, long userId) {
        List<Person> students = find(organizationId, new SearchRequest(Kind.STUDENT, null, Set.of(userId), 1));
        return students.isEmpty() ? requireStaff(organizationId, userId) : students.getFirst();
    }

    public List<ClassGroup> classGroups(long organizationId, long actorUserId, boolean schoolWide) {
        return communication.academicGroups(organizationId, actorUserId, schoolWide).stream()
                .filter(group -> group.type().equals("GRADE") || group.type().equals("SECTION"))
                .map(group -> new ClassGroup(group.type(), group.id(), group.label())).toList();
    }

    public List<Person> studentsInGroup(long organizationId, long actorUserId, String type, long id) {
        return studentsInGroup(organizationId, actorUserId, true, type, id);
    }

    /** Without school-wide access only the groups this person teaches can be read. */
    public List<Person> studentsInGroup(long organizationId, long actorUserId, boolean schoolWide, String type, long id) {
        Set<Long> ids;
        try {
            ids = communication.academicAudience(organizationId, actorUserId, schoolWide, type, id);
        } catch (HttpClientErrorException.BadRequest exception) {
            throw new IllegalArgumentException("This class has no enrolled students in the active academic year");
        }
        if (ids.size() > MAX_GROUP_SIZE) {
            throw new IllegalArgumentException("Choose a smaller class group");
        }
        return ids.isEmpty() ? List.of()
                : find(organizationId, new SearchRequest(Kind.STUDENT, null, ids, MAX_GROUP_SIZE));
    }

    public void requireTaughtStudent(OperationsActor actor, long studentUserId) {
        if (!communication.scopeStudents(actor.organizationId(), actor.userId(), false).contains(studentUserId)) {
            throw new IllegalArgumentException("Choose a student from a class you teach");
        }
    }

    /** Allows the student themselves, or a guardian with an active link. Others see "not found". */
    public void requireSelfOrGuardian(OperationsActor actor, long studentUserId) {
        if (actor.userId() == studentUserId) {
            return;
        }
        if (studentUserId <= 0 || !communication.guardians(actor.organizationId(), Set.of(studentUserId))
                .contains(actor.userId())) {
            throw new ResourceNotFoundException("Student not found");
        }
    }

    private Person require(long organizationId, Kind kind, long userId, String message) {
        List<Person> people = userId <= 0 ? List.of()
                : find(organizationId, new SearchRequest(kind, null, Set.of(userId), 1));
        if (people.isEmpty()) {
            throw new IllegalArgumentException(message);
        }
        return people.getFirst();
    }

    private List<Person> find(long organizationId, SearchRequest request) {
        Person[] people = identity.post()
                .uri("/internal/v1/organizations/{organizationId}/people-directory/search", organizationId)
                .header("X-Internal-Api-Key", properties.getApiKey())
                .header("X-Service-Name", properties.getServiceName())
                .body(request).retrieve().body(Person[].class);
        return people == null ? List.of() : List.of(people);
    }

    record SearchRequest(Kind kind, String query, Set<Long> userIds, int limit, boolean includeInvited) {
        SearchRequest(Kind kind, String query, Set<Long> userIds, int limit) {
            this(kind, query, userIds, limit, false);
        }
    }

    public record Person(long userId, String displayName, String username) {}

    public record ClassGroup(String type, long id, String label) {}
}
