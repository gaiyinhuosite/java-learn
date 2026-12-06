package io.github.gaiyinhuosite.courses.repo;

import io.github.gaiyinhuosite.courses.domain.Course;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CourseRepository extends JpaRepository<Course, Long> {
    boolean existsByCode(String code);

    List<Course> findAllByOrderByCodeAsc();
}
