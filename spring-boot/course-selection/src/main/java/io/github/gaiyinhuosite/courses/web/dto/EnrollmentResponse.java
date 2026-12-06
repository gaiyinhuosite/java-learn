package io.github.gaiyinhuosite.courses.web.dto;

import io.github.gaiyinhuosite.courses.domain.Enrollment;
import java.time.Instant;

public record EnrollmentResponse(long id, long studentId, long courseId, String courseCode, Instant enrolledAt) {

    public static EnrollmentResponse of(Enrollment enrollment) {
        return new EnrollmentResponse(
                enrollment.getId(),
                enrollment.getStudent().getId(),
                enrollment.getCourse().getId(),
                enrollment.getCourse().getCode(),
                enrollment.getEnrolledAt());
    }
}
