package me.rexsystems.rexDoctor.report;

import me.rexsystems.rexDoctor.diagnosis.Category;
import me.rexsystems.rexDoctor.diagnosis.Diagnosis;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HtmlReportTest {

    private static Finding finding(Severity severity, String title) {
        return Finding.of("x", severity, Category.LAG, title).because("Set `a` now.").step("Do it")
                .evidence("<script>alert(1)</script> from 8.8.8.8").build();
    }

    @Test
    void escapesEverythingFromTheLog() throws IOException {
        Diagnosis diagnosis = new Diagnosis(Instant.EPOCH, "Test", List.of(finding(Severity.WARNING, "<img src=x>")), null, null, List.of());
        String html = HtmlReport.render(diagnosis);
        assertFalse(html.contains("<script>"));
        assertFalse(html.contains("<img"));
        assertFalse(html.contains("8.8.8.8"));
        assertTrue(html.contains("Set <code>a</code> now."));
    }

    @Test
    void scoresAndSorts() {
        Diagnosis diagnosis = new Diagnosis(Instant.EPOCH, "Test",
                List.of(finding(Severity.TIP, "b"), finding(Severity.CRITICAL, "a"), finding(Severity.TIP, "b")), null, null, List.of());
        assertEquals(2, diagnosis.findings().size());
        assertEquals("a", diagnosis.findings().getFirst().title());
        assertEquals(73, diagnosis.score());
        assertEquals("Needs treatment now", diagnosis.verdict());
    }
}
