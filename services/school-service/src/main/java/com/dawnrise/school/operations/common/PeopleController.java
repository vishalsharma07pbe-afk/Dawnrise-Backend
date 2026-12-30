package com.dawnrise.school.operations.common;

import com.dawnrise.school.operations.common.PeopleDirectory.ClassGroup;
import com.dawnrise.school.operations.common.PeopleDirectory.Person;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Name lookups used when assigning a fee, seat, bed, book or salary to someone. */
@RestController
@RequestMapping("/api/v1/operations/people")
@PreAuthorize("@schoolTenantSecurity.hasOrganization(authentication)")
public class PeopleController {
    private final PeopleDirectory people;

    public PeopleController(PeopleDirectory people) {
        this.people = people;
    }

    @GetMapping("/students")
    @PreAuthorize("hasAnyAuthority('FEE_MANAGE','ADMISSION_MANAGE','TRANSPORT_MANAGE','HOSTEL_MANAGE','LIBRARY_MANAGE','PEOPLE_DIRECTORY_VIEW')")
    public List<Person> students(@AuthenticationPrincipal Jwt jwt,
                                 @RequestParam(defaultValue = "") @Size(max = 120) String query) {
        return people.search(OperationsActor.from(jwt).organizationId(), PeopleDirectory.Kind.STUDENT, query);
    }

    @GetMapping("/staff")
    @PreAuthorize("hasAnyAuthority('PAYROLL_MANAGE','LIBRARY_MANAGE')")
    public List<Person> staff(@AuthenticationPrincipal Jwt jwt,
                              @RequestParam(defaultValue = "") @Size(max = 120) String query) {
        return people.search(OperationsActor.from(jwt).organizationId(), PeopleDirectory.Kind.STAFF, query);
    }

    @GetMapping("/class-groups")
    @PreAuthorize("hasAnyAuthority('FEE_MANAGE','PEOPLE_DIRECTORY_VIEW','CLASS_DIRECTORY_VIEW')")
    public List<ClassGroup> classGroups(@AuthenticationPrincipal Jwt jwt) {
        OperationsActor actor = OperationsActor.from(jwt);
        return people.classGroups(actor.organizationId(), actor.userId(), schoolWide(actor));
    }

    @GetMapping("/teachers")
    @PreAuthorize("hasAuthority('PEOPLE_DIRECTORY_VIEW')")
    public List<Person> teachers(@AuthenticationPrincipal Jwt jwt,
                                 @RequestParam(defaultValue = "") @Size(max = 120) String query) {
        return people.search(OperationsActor.from(jwt).organizationId(), PeopleDirectory.Kind.TEACHER, query);
    }

    @GetMapping("/class-students")
    @PreAuthorize("hasAnyAuthority('PEOPLE_DIRECTORY_VIEW','CLASS_DIRECTORY_VIEW')")
    public List<Person> classStudents(@AuthenticationPrincipal Jwt jwt,
                                      @RequestParam @Pattern(regexp = "GRADE|SECTION") String type,
                                      @RequestParam @Positive long id) {
        OperationsActor actor = OperationsActor.from(jwt);
        return people.studentsInGroup(actor.organizationId(), actor.userId(), schoolWide(actor), type, id);
    }

    private static boolean schoolWide(OperationsActor actor) {
        return actor.can("FEE_MANAGE") || actor.can("PEOPLE_DIRECTORY_VIEW");
    }
}
