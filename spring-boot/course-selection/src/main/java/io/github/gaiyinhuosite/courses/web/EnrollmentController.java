package io.github.gaiyinhuosite.courses.web;

import io.github.gaiyinhuosite.courses.service.EnrollmentService;
import io.github.gaiyinhuosite.courses.web.dto.EnrollRequest;
import io.github.gaiyinhuosite.courses.web.dto.EnrollmentResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/enrollments")
public class EnrollmentController {

    private final EnrollmentService enrollment;

    public EnrollmentController(EnrollmentService enrollment) {
        this.enrollment = enrollment;
    }

    @PostMapping
    public ResponseEntity<EnrollmentResponse> enroll(@Valid @RequestBody EnrollRequest request) {
        EnrollmentResponse body = enrollment.enroll(request.studentId(), request.courseId());
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }
}
