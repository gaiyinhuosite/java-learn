package io.github.gaiyinhuosite.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class StatusFilterTest {

    @Test
    void unionsClassesExactCodesAndRanges() {
        StatusFilter filter = StatusFilter.parse(List.of("5xx", "404,201", "200-204"));
        assertTrue(filter.matches(500));
        assertTrue(filter.matches(599));
        assertFalse(filter.matches(499));
        assertTrue(filter.matches(404));
        assertTrue(filter.matches(201));
        assertTrue(filter.matches(200));
        assertTrue(filter.matches(204));
        assertFalse(filter.matches(205));
        assertFalse(filter.matches(302));
        assertTrue(StatusFilter.parse(List.of("5XX")).matches(503));
        assertTrue(StatusFilter.all().matches(404));
        assertTrue(StatusFilter.parse(List.of()).matches(201));
    }

    @Test
    void rejectsReversedRangesAndUnknownSpecs() {
        assertThrows(IllegalArgumentException.class, () -> StatusFilter.parse(List.of("500-400")));
        assertThrows(IllegalArgumentException.class, () -> StatusFilter.parse(List.of("6xx")));
        assertThrows(IllegalArgumentException.class, () -> StatusFilter.parse(List.of("99")));
        assertThrows(IllegalArgumentException.class, () -> StatusFilter.parse(List.of("5xx,")));
        assertThrows(IllegalArgumentException.class, () -> StatusFilter.parse(List.of("20x")));
    }
}
