CREATE TABLE review_case (
    id INTEGER PRIMARY KEY,
    merchant VARCHAR(80) NOT NULL,
    amount_cents BIGINT NOT NULL CHECK (amount_cents > 0),
    signal VARCHAR(120) NOT NULL,
    evidence VARCHAR(240) NOT NULL,
    status VARCHAR(16) DEFAULT 'OPEN' NOT NULL CHECK (status IN ('OPEN','CLEARED','ESCALATED'))
);

-- Each case allows one terminal action, so the case ID also identifies its event.
CREATE TABLE decision_outbox (
    case_id INTEGER PRIMARY KEY REFERENCES review_case(id),
    outcome VARCHAR(16) NOT NULL,
    reason VARCHAR(240) NOT NULL,
    decided_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL,
    delivered BOOLEAN DEFAULT FALSE NOT NULL
);
CREATE INDEX pending_decisions ON decision_outbox(delivered, decided_at);
CREATE TABLE audit_entry (
    case_id INTEGER PRIMARY KEY REFERENCES review_case(id),
    outcome VARCHAR(16) NOT NULL,
    reason VARCHAR(240) NOT NULL,
    decided_at TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL
);

INSERT INTO review_case (id,merchant,amount_cents,signal,evidence) VALUES
(1048,'Northline Camera',184900,'New device','First purchase on this device. The largest purchase in the last 30 days was $320.'),
(1047,'Linden Market',8750,'Possible duplicate','A second charge for the same amount appeared at this merchant 42 seconds later.'),
(1046,'Atlas Air',112640,'Location change','An in-person payment appeared 900 miles from the previous one within 35 minutes.'),
(1045,'Harbor Cycles',62999,'Unusual amount','This purchase is six times the average amount for sporting goods on this account.'),
(1044,'Cedar & Stone',21325,'Rapid purchases','Five purchases were submitted in four minutes across three stores.'),
(1043,'Field Supply',4900,'Possible duplicate','Two equal charges share the same order reference.');
