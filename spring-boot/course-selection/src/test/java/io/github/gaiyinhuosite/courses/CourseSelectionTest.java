package io.github.gaiyinhuosite.courses;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.courses.web.dto.CourseResponse;
import io.github.gaiyinhuosite.courses.web.dto.CreateCourseRequest;
import io.github.gaiyinhuosite.courses.web.dto.CreateStudentRequest;
import io.github.gaiyinhuosite.courses.web.dto.EnrollRequest;
import io.github.gaiyinhuosite.courses.web.dto.EnrollmentResponse;
import io.github.gaiyinhuosite.courses.web.dto.StudentResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CourseSelectionTest {

    private static final AtomicInteger STUDENT_SEQ = new AtomicInteger(1000);
    private static final AtomicInteger COURSE_SEQ = new AtomicInteger(200);
    private static final AtomicInteger SLOT_SEQ = new AtomicInteger();

    @Autowired
    TestRestTemplate rest;

    @Test
    void createsAStudentAndTrimsTheName() {
        StudentResponse created = createStudent(nextStudentNo(), "  周航  ", null);
        assertTrue(created.id() > 0);
        assertEquals("周航", created.name());
        assertEquals(20, created.maxCredits());
        assertEquals(0, created.enrolledCredits());

        StudentResponse loaded = rest.getForObject("/api/students/" + created.id(), StudentResponse.class);
        assertEquals(created.studentNo(), loaded.studentNo());
        assertEquals(0, loaded.enrolledCredits());
    }

    @Test
    void enrollsAndListsTheCourse() {
        StudentResponse student = createStudent(nextStudentNo(), "周航", 18);
        CourseResponse course = createCourse("NAV201", "航海学", 3, 40, "MON-1");
        EnrollmentResponse enrollment = enroll(student.id(), course.id());
        assertEquals(student.id(), enrollment.studentId());
        assertEquals(course.id(), enrollment.courseId());
        assertEquals("NAV201", enrollment.courseCode());
        assertNotNull(enrollment.enrolledAt());
        assertTrue(enrollment.enrolledAt().isAfter(Instant.now().minusSeconds(120)));

        StudentResponse loaded = rest.getForObject("/api/students/" + student.id(), StudentResponse.class);
        assertEquals(3, loaded.enrolledCredits());

        ResponseEntity<CourseResponse[]> selected =
                rest.getForEntity("/api/students/" + student.id() + "/courses", CourseResponse[].class);
        assertEquals(200, selected.getStatusCode().value());
        assertEquals(1, selected.getBody().length);
        assertEquals("NAV201", selected.getBody()[0].code());
        assertEquals(1, selected.getBody()[0].enrolled());

        CourseResponse fetched = rest.getForObject("/api/courses/" + course.id(), CourseResponse.class);
        assertEquals(1, fetched.enrolled());
    }

    @Test
    void listsCoursesByCode() {
        createCourse("CS102", "数据结构", 3, 30, "TUE-3");
        createCourse("CS101", "程序设计", 2, 30, "WED-5");
        ResponseEntity<CourseResponse[]> listed = rest.getForEntity("/api/courses", CourseResponse[].class);
        assertEquals(200, listed.getStatusCode().value());
        List<String> codes = new ArrayList<>();
        for (CourseResponse course : listed.getBody()) {
            codes.add(course.code());
        }
        int intro = codes.indexOf("CS101");
        int structures = codes.indexOf("CS102");
        assertTrue(intro >= 0 && structures > intro, codes.toString());
    }

    @Test
    void rejectsInvalidBodies() {
        assertInvalid(
                "/api/students",
                new CreateStudentRequest("12", "周航", 20),
                "studentNo");
        assertInvalid(
                "/api/students",
                new CreateStudentRequest("20248881", "   ", 20),
                "name");
        assertInvalid(
                "/api/courses",
                new CreateCourseRequest("CS10", "坏课号", 2, 10, "MON-1"),
                "code");
        assertInvalid(
                "/api/courses",
                new CreateCourseRequest("CS150", "坏时间", 2, 10, "FUN-1"),
                "timeSlot");
        assertInvalid(
                "/api/courses",
                new CreateCourseRequest("CS151", "零容量", 2, 0, "MON-2"),
                "capacity");
        assertInvalid("/api/enrollments", new EnrollRequest(null, 1L), "studentId");
    }

    @Test
    void duplicateStudentNumberOrCourseCodeConflicts() {
        String number = nextStudentNo();
        createStudent(number, "甲", 20);
        ResponseEntity<String> again = rest.postForEntity(
                "/api/students", new CreateStudentRequest(number, "乙", 20), String.class);
        assertEquals(409, again.getStatusCode().value(), again.getBody());
        assertTrue(again.getBody().contains("DUPLICATE"), again.getBody());

        String code = nextCode();
        createCourse(code, "原课", 2, 10, nextSlot());
        ResponseEntity<String> duplicateCourse = rest.postForEntity(
                "/api/courses", new CreateCourseRequest(code, "另一门", 2, 10, nextSlot()), String.class);
        assertEquals(409, duplicateCourse.getStatusCode().value(), duplicateCourse.getBody());
        assertTrue(duplicateCourse.getBody().contains("DUPLICATE"), duplicateCourse.getBody());
    }

    @Test
    void duplicateEnrollmentConflicts() {
        StudentResponse student = createStudent(nextStudentNo(), "甲", 20);
        CourseResponse course = createCourse(nextCode(), "重复选课", 2, 10, nextSlot());
        enroll(student.id(), course.id());
        ResponseEntity<String> again = enrollRaw(student.id(), course.id());
        assertEquals(409, again.getStatusCode().value(), again.getBody());
        assertTrue(again.getBody().contains("ALREADY_ENROLLED"), again.getBody());
    }

    @Test
    void capacityBlocksTheNextStudent() {
        CourseResponse course = createCourse(nextCode(), "容量课", 1, 1, nextSlot());
        StudentResponse first = createStudent(nextStudentNo(), "甲", 20);
        StudentResponse second = createStudent(nextStudentNo(), "乙", 20);
        enroll(first.id(), course.id());
        ResponseEntity<String> rejected = enrollRaw(second.id(), course.id());
        assertEquals(409, rejected.getStatusCode().value(), rejected.getBody());
        assertTrue(rejected.getBody().contains("COURSE_FULL"), rejected.getBody());
        assertEquals(1, rest.getForObject("/api/courses/" + course.id(), CourseResponse.class).enrolled());
    }

    @Test
    void creditLimitAllowsAnExactFit() {
        StudentResponse student = createStudent(nextStudentNo(), "甲", 4);
        CourseResponse first = createCourse(nextCode(), "学分一", 2, 10, nextSlot());
        CourseResponse second = createCourse(nextCode(), "学分二", 2, 10, nextSlot());
        CourseResponse third = createCourse(nextCode(), "学分三", 1, 10, nextSlot());
        enroll(student.id(), first.id());
        enroll(student.id(), second.id());
        assertEquals(4, rest.getForObject("/api/students/" + student.id(), StudentResponse.class).enrolledCredits());
        ResponseEntity<String> rejected = enrollRaw(student.id(), third.id());
        assertEquals(409, rejected.getStatusCode().value(), rejected.getBody());
        assertTrue(rejected.getBody().contains("CREDIT_LIMIT"), rejected.getBody());
    }

    @Test
    void timeSlotConflictLeavesOtherSlotsOpen() {
        StudentResponse student = createStudent(nextStudentNo(), "甲", 20);
        CourseResponse monday = createCourse(nextCode(), "周一课", 2, 10, "THU-7");
        CourseResponse clash = createCourse(nextCode(), "冲突课", 2, 10, "THU-7");
        CourseResponse friday = createCourse(nextCode(), "周五课", 2, 10, "FRI-9");
        enroll(student.id(), monday.id());
        ResponseEntity<String> rejected = enrollRaw(student.id(), clash.id());
        assertEquals(409, rejected.getStatusCode().value(), rejected.getBody());
        assertTrue(rejected.getBody().contains("TIME_CONFLICT"), rejected.getBody());
        enroll(student.id(), friday.id());
        assertEquals(4, rest.getForObject("/api/students/" + student.id(), StudentResponse.class).enrolledCredits());
    }

    @Test
    void dropFreesTheSeatAndTheCredits() {
        CourseResponse course = createCourse(nextCode(), "可退课", 3, 1, nextSlot());
        StudentResponse first = createStudent(nextStudentNo(), "甲", 6);
        StudentResponse second = createStudent(nextStudentNo(), "乙", 6);
        enroll(first.id(), course.id());
        assertEquals(409, enrollRaw(second.id(), course.id()).getStatusCode().value());

        ResponseEntity<Void> dropped = rest.exchange(
                "/api/students/" + first.id() + "/courses/" + course.id(),
                org.springframework.http.HttpMethod.DELETE,
                null,
                Void.class);
        assertEquals(204, dropped.getStatusCode().value());
        assertEquals(0, rest.getForObject("/api/students/" + first.id(), StudentResponse.class).enrolledCredits());
        assertEquals(0, rest.getForObject("/api/courses/" + course.id(), CourseResponse.class).enrolled());

        enroll(first.id(), course.id());
        assertEquals(409, enrollRaw(second.id(), course.id()).getStatusCode().value());
        ResponseEntity<String> missing = rest.exchange(
                "/api/students/" + first.id() + "/courses/" + 9_999_999L,
                org.springframework.http.HttpMethod.DELETE,
                null,
                String.class);
        assertEquals(404, missing.getStatusCode().value(), missing.getBody());
    }

    @Test
    void missingIdsAreNotFound() {
        ResponseEntity<String> student = rest.getForEntity("/api/students/999999", String.class);
        ResponseEntity<String> course = rest.getForEntity("/api/courses/999999", String.class);
        ResponseEntity<String> enrollment = enrollRaw(999_999L, 999_999L);
        assertEquals(404, student.getStatusCode().value(), student.getBody());
        assertEquals(404, course.getStatusCode().value(), course.getBody());
        assertEquals(404, enrollment.getStatusCode().value(), enrollment.getBody());
        assertTrue(student.getBody().contains("NOT_FOUND"));
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void oneSeatCannotBeTakenTwiceAtOnce() throws Exception {
        CourseResponse course = createCourse(nextCode(), "抢座", 2, 1, nextSlot());
        StudentResponse left = createStudent(nextStudentNo(), "甲", 10);
        StudentResponse right = createStudent(nextStudentNo(), "乙", 10);
        List<ResponseEntity<String>> results = race(left.id(), right.id(), course.id());
        int created = 0;
        int conflict = 0;
        for (ResponseEntity<String> result : results) {
            if (result.getStatusCode().value() == 201) {
                created++;
            } else if (result.getStatusCode().value() == 409) {
                conflict++;
                assertTrue(result.getBody().contains("COURSE_FULL"), result.getBody());
            } else {
                throw new AssertionError(result.getStatusCode() + " " + result.getBody());
            }
        }
        assertEquals(1, created, results.toString());
        assertEquals(1, conflict, results.toString());
        assertEquals(1, rest.getForObject("/api/courses/" + course.id(), CourseResponse.class).enrolled());
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void concurrentEnrollmentsRespectTheCreditLimit() throws Exception {
        StudentResponse student = createStudent(nextStudentNo(), "甲", 3);
        CourseResponse left = createCourse(nextCode(), "并行一", 2, 10, nextSlot());
        CourseResponse right = createCourse(nextCode(), "并行二", 2, 10, nextSlot());
        List<ResponseEntity<String>> results = raceCourses(student.id(), left.id(), right.id());
        int created = 0;
        int limited = 0;
        for (ResponseEntity<String> result : results) {
            if (result.getStatusCode().value() == 201) {
                created++;
            } else if (result.getStatusCode().value() == 409) {
                limited++;
                assertTrue(result.getBody().contains("CREDIT_LIMIT"), result.getBody());
            } else {
                throw new AssertionError(result.getStatusCode() + " " + result.getBody());
            }
        }
        assertEquals(1, created, results.toString());
        assertEquals(1, limited, results.toString());
        assertEquals(2, rest.getForObject("/api/students/" + student.id(), StudentResponse.class).enrolledCredits());
    }

    private List<ResponseEntity<String>> race(long leftStudent, long rightStudent, long courseId) throws Exception {
        return raceCoursesForStudents(new long[] {leftStudent, rightStudent}, new long[] {courseId, courseId});
    }

    private List<ResponseEntity<String>> raceCourses(long studentId, long leftCourse, long rightCourse)
            throws Exception {
        return raceCoursesForStudents(new long[] {studentId, studentId}, new long[] {leftCourse, rightCourse});
    }

    private List<ResponseEntity<String>> raceCoursesForStudents(long[] students, long[] courses) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<ResponseEntity<String>>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                long studentId = students[i];
                long courseId = courses[i];
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    assertTrue(go.await(5, TimeUnit.SECONDS));
                    return enrollRaw(studentId, courseId);
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            List<ResponseEntity<String>> results = new ArrayList<>();
            for (Future<ResponseEntity<String>> future : futures) {
                results.add(future.get(15, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private void assertInvalid(String path, Object body, String field) {
        ResponseEntity<String> response = rest.postForEntity(path, body, String.class);
        assertEquals(400, response.getStatusCode().value(), response.getBody());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().contains("VALIDATION"), response.getBody());
        assertTrue(response.getBody().contains(field), response.getBody());
    }

    private StudentResponse createStudent(String number, String name, Integer maxCredits) {
        ResponseEntity<StudentResponse> response = rest.postForEntity(
                "/api/students", new CreateStudentRequest(number, name, maxCredits), StudentResponse.class);
        assertEquals(201, response.getStatusCode().value(), String.valueOf(response.getBody()));
        return response.getBody();
    }

    private CourseResponse createCourse(String code, String title, int credits, int capacity, String slot) {
        ResponseEntity<CourseResponse> response = rest.postForEntity(
                "/api/courses",
                new CreateCourseRequest(code, title, credits, capacity, slot),
                CourseResponse.class);
        assertEquals(201, response.getStatusCode().value(), String.valueOf(response.getBody()));
        return response.getBody();
    }

    private EnrollmentResponse enroll(long studentId, long courseId) {
        ResponseEntity<EnrollmentResponse> response = rest.postForEntity(
                "/api/enrollments", new EnrollRequest(studentId, courseId), EnrollmentResponse.class);
        assertEquals(201, response.getStatusCode().value(), String.valueOf(response.getBody()));
        return response.getBody();
    }

    private ResponseEntity<String> enrollRaw(long studentId, long courseId) {
        return rest.postForEntity("/api/enrollments", new EnrollRequest(studentId, courseId), String.class);
    }

    private static String nextStudentNo() {
        return String.format("2024%04d", STUDENT_SEQ.incrementAndGet());
    }

    private static String nextCode() {
        int code = COURSE_SEQ.incrementAndGet();
        if (code > 999) {
            throw new IllegalStateException("course code space exhausted");
        }
        return "CS" + code;
    }

    private static String nextSlot() {
        int n = SLOT_SEQ.incrementAndGet();
        String[] days = {"MON", "TUE", "WED", "THU", "FRI"};
        return days[n % 5] + "-" + ((n % 12) + 1);
    }
}
