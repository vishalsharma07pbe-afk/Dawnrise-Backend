package com.dawnrise.academic.studentattendance.offlinesync.dto;

import com.dawnrise.academic.studentattendance.policy.enums.AttendanceStatus;

public record StudentAttendanceOfflineDraftRosterEntry(
        Long studentEnrollmentId,
        Long studentUserId,
        String rollNumber,
        Long existingRecordVersion,
        AttendanceStatus approvedLeaveStatus,
        String studentName
) {
    public StudentAttendanceOfflineDraftRosterEntry(Long studentEnrollmentId, Long studentUserId,
                                                    String rollNumber, Long existingRecordVersion) {
        this(studentEnrollmentId, studentUserId, rollNumber, existingRecordVersion, null, null);
    }

    public StudentAttendanceOfflineDraftRosterEntry(Long studentEnrollmentId, Long studentUserId,
                                                    String rollNumber, Long existingRecordVersion,
                                                    AttendanceStatus approvedLeaveStatus) {
        this(studentEnrollmentId, studentUserId, rollNumber, existingRecordVersion, approvedLeaveStatus, null);
    }
}
