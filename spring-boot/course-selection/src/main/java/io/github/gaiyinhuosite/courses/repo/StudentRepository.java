package io.github.gaiyinhuosite.courses.repo;

import io.github.gaiyinhuosite.courses.domain.Student;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StudentRepository extends JpaRepository<Student, Long> {
    boolean existsByStudentNo(String studentNo);
}
