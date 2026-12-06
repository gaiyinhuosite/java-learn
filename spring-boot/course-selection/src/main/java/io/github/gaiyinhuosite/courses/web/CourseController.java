package io.github.gaiyinhuosite.courses.web;

import io.github.gaiyinhuosite.courses.service.CatalogService;
import io.github.gaiyinhuosite.courses.web.dto.CourseResponse;
import io.github.gaiyinhuosite.courses.web.dto.CreateCourseRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/courses")
public class CourseController {

    private final CatalogService catalog;

    public CourseController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @PostMapping
    public ResponseEntity<CourseResponse> create(@Valid @RequestBody CreateCourseRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalog.createCourse(request));
    }

    @GetMapping
    public List<CourseResponse> list() {
        return catalog.courses();
    }

    @GetMapping("/{id}")
    public CourseResponse get(@PathVariable long id) {
        return catalog.course(id);
    }
}
