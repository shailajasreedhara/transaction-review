package review;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AuditWorker {
    private final JdbcTemplate db;

    public AuditWorker(JdbcTemplate db, MeterRegistry metrics) {
        this.db = db;
        Gauge.builder("review.audit.pending", db, jdbc -> jdbc.queryForObject(
            "SELECT COUNT(*) FROM decision_outbox WHERE delivered = FALSE", Long.class))
            .description("Decisions waiting for an audit entry").register(metrics);
    }

    @Scheduled(fixedDelayString = "${review.delay:2000}", initialDelayString = "${review.delay:2000}")
    @Transactional
    public void drain() {
        var ids = db.queryForList("""
            SELECT case_id FROM decision_outbox WHERE delivered = FALSE
            ORDER BY decided_at, case_id LIMIT 25 FOR UPDATE SKIP LOCKED
            """, Integer.class);
        for (int id : ids) {
            db.update("""
                INSERT INTO audit_entry(case_id, outcome, reason, decided_at)
                SELECT case_id, outcome, reason, decided_at FROM decision_outbox
                WHERE case_id = ? AND NOT EXISTS (SELECT 1 FROM audit_entry WHERE case_id = ?)
                """, id, id);
            db.update("UPDATE decision_outbox SET delivered = TRUE WHERE case_id = ?", id);
        }
    }
}
