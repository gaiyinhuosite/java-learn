package io.github.gaiyinhuosite.courses.repo;

import io.github.gaiyinhuosite.courses.domain.Enrollment;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EnrollmentRepository extends JpaRepository<Enrollment, Long> {

    @Query("select count(e) from Enrollment e where e.student.id = :studentId and e.course.id = :courseId")
    long countPair(@Param("studentId") long studentId, @Param("courseId") long courseId);

    @Query("select coalesce(sum(e.course.credits), 0) from Enrollment e where e.student.id = :studentId")
    long sumCredits(@Param("studentId") long studentId);

    @Query("select count(e) from Enrollment e where e.student.id = :studentId and e.course.timeSlot = :timeSlot")
    long countTimeSlot(@Param("studentId") long studentId, @Param("timeSlot") String timeSlot);

    @Query("select count(e) from Enrollment e where e.course.id = :courseId")
    long countByCourse(@Param("courseId") long courseId);

    @Query("select e.course.id, count(e) from Enrollment e group by e.course.id")
    List<Object[]> countGroupedByCourse();

    @Query("""
            select e from Enrollment e
            join fetch e.course
            where e.student.id = :studentId
            order by e.course.code
            """)
    List<Enrollment> findByStudent(@Param("studentId") long studentId);

    @Query("""
            select e from Enrollment e
            where e.student.id = :studentId and e.course.id = :courseId
            """)
    Optional<Enrollment> findPair(@Param("studentId") long studentId, @Param("courseId") long courseId);
}
