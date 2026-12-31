package review;

import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "review.delay=3600000")
class ReviewTest {
    @Autowired ReviewApi api;
    @Autowired AuditWorker worker;
    @Autowired JdbcTemplate db;

    private int attempt(int id, String outcome, String reason) {
        try {
            api.decide(id, new ReviewApi.Decision(outcome, reason));
            return 204;
        } catch (ResponseStatusException ex) {
            return ex.getStatusCode().value();
        }
    }

    @Test
    void rejectsInvalidInputAndUnknownCases() {
        assertEquals(400, attempt(1048, "CLEARED", "   "));
        assertEquals(400, attempt(1048, "DELETE", "invalid action"));
        assertEquals(404, attempt(9999, "CLEARED", "verified"));
    }

    @Test
    void onlyOneReviewerWinsAndReplayIsSafe() throws Exception {
        var start = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var one = pool.submit(() -> { start.await(); return attempt(1047, "CLEARED", "two receipts"); });
            var two = pool.submit(() -> { start.await(); return attempt(1047, "ESCALATED", "one receipt"); });
            start.countDown();
            assertEquals(Set.of(204, 409), Set.of(one.get(), two.get()));
        }
        assertNull(selected().recordedAt());
        worker.drain();
        var first = selected();
        assertNotNull(first.recordedAt());
        assertEquals(first.status().equals("CLEARED") ? "two receipts" : "one receipt", first.reason());
        db.update("UPDATE decision_outbox SET delivered = FALSE WHERE case_id = 1047");
        worker.drain();
        assertEquals(first, selected());
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM audit_entry WHERE case_id = 1047", Integer.class));
    }

    private ReviewApi.CaseView selected() {
        return api.cases().stream().filter(c -> c.id() == 1047).findFirst().orElseThrow();
    }

    @Test
    void failedEventWriteRollsBackTheDecision() {
        db.update("INSERT INTO decision_outbox(case_id,outcome,reason) VALUES (1046,'CLEARED','test fixture')");
        try {
            assertThrows(DuplicateKeyException.class, () -> attempt(1046, "ESCALATED", "test failure"));
            assertEquals("OPEN", db.queryForObject("SELECT status FROM review_case WHERE id=1046", String.class));
        } finally {
            db.update("DELETE FROM decision_outbox WHERE case_id=1046");
        }
    }
}
