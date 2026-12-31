package review;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/cases")
public class ReviewApi {
    private final JdbcTemplate db;

    public ReviewApi(JdbcTemplate db) {
        this.db = db;
    }

    record CaseView(int id, String merchant, long cents, String signal, String evidence,
                    String status, String reason, OffsetDateTime decidedAt, OffsetDateTime recordedAt) {}
    record Decision(String outcome, String reason) {}

    @GetMapping
    public List<CaseView> cases() {
        return db.query("""
            SELECT c.*, d.reason, d.decided_at, a.recorded_at
              FROM review_case c
              LEFT JOIN decision_outbox d ON d.case_id = c.id
              LEFT JOIN audit_entry a ON a.case_id = c.id
             ORDER BY c.id DESC LIMIT 100
            """, (rs, row) -> new CaseView(rs.getInt("id"), rs.getString("merchant"),
                rs.getLong("amount_cents"), rs.getString("signal"), rs.getString("evidence"),
                rs.getString("status"), rs.getString("reason"),
                rs.getObject("decided_at", OffsetDateTime.class),
                rs.getObject("recorded_at", OffsetDateTime.class)));
    }

    @PostMapping("/{id}/decision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void decide(@PathVariable int id, @RequestBody Decision decision) {
        String reason = decision.reason() == null ? "" : decision.reason().strip();
        if (decision.outcome() == null || !Set.of("CLEARED", "ESCALATED").contains(decision.outcome())
                || reason.length() < 5 || reason.length() > 240) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        // Test and update in one statement. A second writer must observe the winner.
        int changed = db.update("UPDATE review_case SET status = ? WHERE id = ? AND status = 'OPEN'",
                decision.outcome(), id);
        if (changed == 0) {
            boolean exists = db.queryForObject("SELECT COUNT(*) FROM review_case WHERE id = ?", Integer.class, id) > 0;
            throw new ResponseStatusException(exists ? HttpStatus.CONFLICT : HttpStatus.NOT_FOUND);
        }
        db.update("INSERT INTO decision_outbox(case_id, outcome, reason) VALUES (?, ?, ?)",
                id, decision.outcome(), reason);
    }
}
