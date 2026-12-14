package by.kbp.schedule

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CourseTest {
    @Test fun academicBoundary() {
        val start = LocalDate.of(2026, 9, 1)
        assertEquals(1, estimatedCourse("Л-591", start.minusDays(1)))
        assertEquals(2, estimatedCourse("Л-591", start))
        assertEquals(3, estimatedCourse("Д-512", start))
        assertEquals(4, estimatedCourse("Т-417", start))
        assertEquals(2, estimatedCourse("П-991", start.plusYears(4)))
        assertNull(estimatedCourse("П-791", start))
        assertNull(estimatedCourse("П-X", start))
    }
}
