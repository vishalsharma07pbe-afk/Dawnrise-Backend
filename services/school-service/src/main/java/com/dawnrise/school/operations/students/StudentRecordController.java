package com.dawnrise.school.operations.students;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.students.StudentRecordDtos.*;
import com.dawnrise.school.common.dto.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@PreAuthorize("@schoolTenantSecurity.hasOrganization(authentication)")
public class StudentRecordController {
    private final StudentRecordService service;

    public StudentRecordController(StudentRecordService service) {
        this.service = service;
    }

    @GetMapping("/student-records/overview")
    @PreAuthorize("hasAuthority('STUDENT_RECORD_MANAGE')")
    public Overview overview(@AuthenticationPrincipal Jwt jwt) {
        return service.overview(OperationsActor.from(jwt).organizationId());
    }

    /** Leaders see every entry; teachers see the entries they made. */
    @GetMapping("/student-records")
    @PreAuthorize("hasAnyAuthority('STUDENT_RECORD_MANAGE','STUDENT_RECORD_CREATE')")
    public PageResponse<RecordView> records(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "") @Pattern(regexp = "|APPRECIATION|ACHIEVEMENT|CONCERN|DISCIPLINE") String kind,
            @RequestParam(defaultValue = "") @Pattern(regexp = "|RECORDED|OPEN|CLOSED|WITHDRAWN") String status,
            @RequestParam(defaultValue = "") @Size(max = 120) String query,
            @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.records(OperationsActor.from(jwt), kind, status, query, page, size);
    }

    @PostMapping("/student-records")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyAuthority('STUDENT_RECORD_MANAGE','STUDENT_RECORD_CREATE')")
    public RecordView record(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RecordInput input) {
        return service.record(OperationsActor.from(jwt), input);
    }

    @PostMapping("/student-records/{id}/outcome")
    @PreAuthorize("hasAnyAuthority('STUDENT_RECORD_MANAGE','STUDENT_RECORD_CREATE')")
    public RecordView outcome(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody OutcomeInput input) {
        return service.outcome(OperationsActor.from(jwt), id, input);
    }

    @GetMapping("/student-records/students/{studentUserId}")
    @PreAuthorize("hasAuthority('STUDENT_RECORD_VIEW_SELF')")
    public List<FamilyRecord> family(@AuthenticationPrincipal Jwt jwt, @PathVariable long studentUserId) {
        return service.familyRecords(OperationsActor.from(jwt), studentUserId);
    }

    @GetMapping("/family-concerns")
    @PreAuthorize("hasAuthority('FAMILY_CONCERN_MANAGE')")
    public List<ConcernView> concerns(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "false") boolean answered) {
        return service.concerns(OperationsActor.from(jwt).organizationId(), answered);
    }

    @GetMapping("/family-concerns/mine")
    @PreAuthorize("hasAuthority('FAMILY_CONCERN_CREATE')")
    public List<ConcernView> myConcerns(@AuthenticationPrincipal Jwt jwt) {
        return service.myConcerns(OperationsActor.from(jwt));
    }

    @PostMapping("/family-concerns")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('FAMILY_CONCERN_CREATE')")
    public ConcernView raise(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ConcernInput input) {
        return service.raise(OperationsActor.from(jwt), jwt.getClaimAsString("username"), input);
    }

    @PostMapping("/family-concerns/{id}/reply")
    @PreAuthorize("hasAuthority('FAMILY_CONCERN_MANAGE')")
    public ConcernView reply(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody ReplyInput input) {
        return service.reply(OperationsActor.from(jwt), id, input);
    }
}
