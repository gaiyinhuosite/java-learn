package io.github.gaiyinhuosite.courses.service;

import io.github.gaiyinhuosite.courses.domain.Course;
import io.github.gaiyinhuosite.courses.domain.Enrollment;
import io.github.gaiyinhuosite.courses.domain.Student;
import io.github.gaiyinhuosite.courses.error.ApiException;
import io.github.gaiyinhuosite.courses.error.ErrorCode;
import io.github.gaiyinhuosite.courses.repo.CourseRepository;
import io.github.gaiyinhuosite.courses.repo.EnrollmentRepository;
import io.github.gaiyinhuosite.courses.repo.StudentRepository;
import io.github.gaiyinhuosite.courses.web.dto.CourseResponse;
import io.github.gaiyinhuosite.courses.web.dto.CreateCourseRequest;
import io.github.gaiyinhuosite.courses.web.dto.CreateStudentRequest;
import io.github.gaiyinhuosite.courses.web.dto.StudentResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class CatalogService {

    static final int DEFAULT_MAX_CREDITS = 20;

    private final StudentRepository students;
    private final CourseRepository courses;
    private final EnrollmentRepository enrollments;

    public CatalogService(StudentRepository students, CourseRepository courses, EnrollmentRepository enrollments) {
        this.students = students;
        this.courses = courses;
        this.enrollments = enrollments;
    }

    public StudentResponse createStudent(CreateStudentRequest request) {
        if (students.existsByStudentNo(request.studentNo())) {
            throw new ApiException(ErrorCode.DUPLICATE, "student number already exists");
        }
        int maxCredits = request.maxCredits() == null ? DEFAULT_MAX_CREDITS : request.maxCredits();
        Student saved = students.save(new Student(request.studentNo(), request.name().trim(), maxCredits));
        return StudentResponse.of(saved, 0);
    }

    @Transactional(readOnly = true)
    public StudentResponse student(long id) {
        Student student = students.findById(id).orElseThrow(() -> missingStudent(id));
        int credits = (int) enrollments.sumCredits(id);
        return StudentResponse.of(student, credits);
    }

    public CourseResponse createCourse(CreateCourseRequest request) {
        if (courses.existsByCode(request.code())) {
            throw new ApiException(ErrorCode.DUPLICATE, "course code already exists");
        }
        Course saved = courses.save(new Course(
                request.code(),
                request.title().trim(),
                request.credits(),
                request.capacity(),
                request.timeSlot()));
        return CourseResponse.of(saved, 0);
    }

    @Transactional(readOnly = true)
    public CourseResponse course(long id) {
        Course course = courses.findById(id).orElseThrow(() -> missingCourse(id));
        return CourseResponse.of(course, (int) enrollments.countByCourse(id));
    }

    @Transactional(readOnly = true)
    public List<CourseResponse> courses() {
        Map<Long, Integer> counts = enrollmentCounts();
        List<CourseResponse> result = new ArrayList<>();
        for (Course course : courses.findAllByOrderByCodeAsc()) {
            result.add(CourseResponse.of(course, counts.getOrDefault(course.getId(), 0)));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<CourseResponse> coursesOf(long studentId) {
        if (!students.existsById(studentId)) {
            throw missingStudent(studentId);
        }
        Map<Long, Integer> counts = enrollmentCounts();
        List<CourseResponse> result = new ArrayList<>();
        for (Enrollment enrollment : enrollments.findByStudent(studentId)) {
            Course course = enrollment.getCourse();
            result.add(CourseResponse.of(course, counts.getOrDefault(course.getId(), 0)));
        }
        return result;
    }

    private Map<Long, Integer> enrollmentCounts() {
        Map<Long, Integer> counts = new HashMap<>();
        for (Object[] row : enrollments.countGroupedByCourse()) {
            counts.put((Long) row[0], ((Number) row[1]).intValue());
        }
        return counts;
    }

    private static ApiException missingStudent(long id) {
        return new ApiException(ErrorCode.NOT_FOUND, "student " + id + " not found");
    }

    private static ApiException missingCourse(long id) {
        return new ApiException(ErrorCode.NOT_FOUND, "course " + id + " not found");
    }
}
