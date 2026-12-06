package io.github.gaiyinhuosite.courses.service;

import io.github.gaiyinhuosite.courses.domain.Course;
import io.github.gaiyinhuosite.courses.domain.Enrollment;
import io.github.gaiyinhuosite.courses.domain.Student;
import io.github.gaiyinhuosite.courses.error.ApiException;
import io.github.gaiyinhuosite.courses.error.ErrorCode;
import io.github.gaiyinhuosite.courses.repo.EnrollmentRepository;
import io.github.gaiyinhuosite.courses.web.dto.EnrollmentResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class EnrollmentService {

    private final EntityManager em;
    private final EnrollmentRepository enrollments;
    private final Clock clock;

    public EnrollmentService(EntityManager em, EnrollmentRepository enrollments, Clock clock) {
        this.em = em;
        this.enrollments = enrollments;
        this.clock = clock;
    }

    public EnrollmentResponse enroll(long studentId, long courseId) {
        Student student = lockStudent(studentId);
        Course course = lockCourse(courseId);
        if (enrollments.countPair(studentId, courseId) > 0) {
            throw new ApiException(ErrorCode.ALREADY_ENROLLED, "already enrolled in " + course.getCode());
        }
        long used = enrollments.sumCredits(studentId);
        if (used + course.getCredits() > student.getMaxCredits()) {
            throw new ApiException(ErrorCode.CREDIT_LIMIT, "credit limit is " + student.getMaxCredits());
        }
        if (enrollments.countTimeSlot(studentId, course.getTimeSlot()) > 0) {
            throw new ApiException(ErrorCode.TIME_CONFLICT, "time slot " + course.getTimeSlot() + " is taken");
        }
        long taken = enrollments.countByCourse(courseId);
        if (taken >= course.getCapacity()) {
            throw new ApiException(ErrorCode.COURSE_FULL, "course " + course.getCode() + " is full");
        }
        Enrollment saved = enrollments.save(new Enrollment(student, course, clock.instant()));
        return EnrollmentResponse.of(saved);
    }

    public void drop(long studentId, long courseId) {
        lockStudent(studentId);
        lockCourse(courseId);
        Enrollment target = enrollments.findPair(studentId, courseId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "enrollment not found"));
        enrollments.delete(target);
    }

    private Student lockStudent(long id) {
        Student student = em.find(Student.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (student == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "student " + id + " not found");
        }
        return student;
    }

    private Course lockCourse(long id) {
        Course course = em.find(Course.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (course == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "course " + id + " not found");
        }
        return course;
    }
}
