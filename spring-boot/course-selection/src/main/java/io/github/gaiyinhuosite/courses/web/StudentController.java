package io.github.gaiyinhuosite.courses.web;

import io.github.gaiyinhuosite.courses.service.CatalogService;
import io.github.gaiyinhuosite.courses.service.EnrollmentService;
import io.github.gaiyinhuosite.courses.web.dto.CourseResponse;
import io.github.gaiyinhuosite.courses.web.dto.CreateStudentRequest;
import io.github.gaiyinhuosite.courses.web.dto.StudentResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/students")
public class StudentController {

    private final CatalogService catalog;
    private final EnrollmentService enrollment;

    public StudentController(CatalogService catalog, EnrollmentService enrollment) {
        this.catalog = catalog;
        this.enrollment = enrollment;
    }

    @PostMapping
    public ResponseEntity<StudentResponse> create(@Valid @RequestBody CreateStudentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalog.createStudent(request));
    }

    @GetMapping("/{id}")
    public StudentResponse get(@PathVariable long id) {
        return catalog.student(id);
    }

    @GetMapping("/{id}/courses")
    public List<CourseResponse> courses(@PathVariable long id) {
        return catalog.coursesOf(id);
    }

    @DeleteMapping("/{studentId}/courses/{courseId}")
    public ResponseEntity<Void> drop(@PathVariable long studentId, @PathVariable long courseId) {
        enrollment.drop(studentId, courseId);
        return ResponseEntity.noContent().build();
    }
}
