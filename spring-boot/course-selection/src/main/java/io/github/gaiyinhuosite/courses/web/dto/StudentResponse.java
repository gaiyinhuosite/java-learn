package io.github.gaiyinhuosite.courses.web.dto;

import io.github.gaiyinhuosite.courses.domain.Student;

public record StudentResponse(long id, String studentNo, String name, int maxCredits, int enrolledCredits) {

    public static StudentResponse of(Student student, int enrolledCredits) {
        return new StudentResponse(
                student.getId(), student.getStudentNo(), student.getName(), student.getMaxCredits(), enrolledCredits);
    }
}
