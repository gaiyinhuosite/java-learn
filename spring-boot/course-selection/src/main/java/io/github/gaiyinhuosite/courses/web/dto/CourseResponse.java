package io.github.gaiyinhuosite.courses.web.dto;

import io.github.gaiyinhuosite.courses.domain.Course;

public record CourseResponse(
        long id, String code, String title, int credits, int capacity, int enrolled, String timeSlot) {

    public static CourseResponse of(Course course, int enrolled) {
        return new CourseResponse(
                course.getId(),
                course.getCode(),
                course.getTitle(),
                course.getCredits(),
                course.getCapacity(),
                enrolled,
                course.getTimeSlot());
    }
}
