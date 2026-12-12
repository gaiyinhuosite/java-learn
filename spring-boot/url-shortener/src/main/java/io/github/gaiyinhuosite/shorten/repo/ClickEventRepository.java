package io.github.gaiyinhuosite.shorten.repo;

import io.github.gaiyinhuosite.shorten.domain.ClickEvent;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClickEventRepository extends JpaRepository<ClickEvent, Long> {

    @Query("select count(c) from ClickEvent c where c.link.id = :linkId")
    long countByLinkId(@Param("linkId") long linkId);

    @Query("select count(distinct c.ipHash) from ClickEvent c where c.link.id = :linkId")
    long countDistinctVisitors(@Param("linkId") long linkId);

    @Query("""
            select c.referrer, count(c)
            from ClickEvent c
            where c.link.id = :linkId
            group by c.referrer
            order by count(c) desc, c.referrer asc
            """)
    List<Object[]> topReferrers(@Param("linkId") long linkId, Pageable pageable);

    @Query("""
            select c from ClickEvent c
            where c.link.id = :linkId
            order by c.clickedAt desc
            """)
    List<ClickEvent> findRecent(@Param("linkId") long linkId, Pageable pageable);
}
