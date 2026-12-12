PRAGMA foreign_keys = ON;

DROP VIEW IF EXISTS vw_account_risk_scores;
DROP TABLE IF EXISTS alert_review;
DROP TABLE IF EXISTS alert;
DROP TABLE IF EXISTS fraud_rule;
DROP TABLE IF EXISTS bank_transaction;
DROP TABLE IF EXISTS account;
DROP TABLE IF EXISTS customer;

-- ============================================================================
-- 1. CORE RELATIONAL SCHEMA
-- ============================================================================

CREATE TABLE customer (
    customer_id INTEGER PRIMARY KEY AUTOINCREMENT,
    full_name TEXT NOT NULL,
    kyc_status TEXT CHECK(kyc_status IN ('VERIFIED', 'PENDING', 'HIGH_RISK')) DEFAULT 'VERIFIED',
    city TEXT NOT NULL,
    created_at TEXT NOT NULL
);

CREATE TABLE account (
    account_id TEXT PRIMARY KEY,
    customer_id INTEGER NOT NULL,
    account_type TEXT CHECK(account_type IN ('SAVINGS', 'CURRENT', 'CORPORATE')) NOT NULL,
    balance REAL NOT NULL CHECK (balance >= 0),
    status TEXT CHECK(status IN ('ACTIVE', 'DORMANT', 'FROZEN')) DEFAULT 'ACTIVE',
    opened_date TEXT NOT NULL,
    FOREIGN KEY (customer_id) REFERENCES customer(customer_id)
);

CREATE TABLE bank_transaction (
    txn_id TEXT PRIMARY KEY,
    from_account TEXT NOT NULL,
    to_account TEXT NOT NULL,
    amount REAL NOT NULL CHECK (amount > 0),
    txn_type TEXT CHECK(txn_type IN ('IMPS', 'NEFT', 'RTGS', 'UPI', 'CASH_DEPOSIT')) NOT NULL,
    txn_timestamp TEXT NOT NULL,
    merchant_or_note TEXT,
    FOREIGN KEY (from_account) REFERENCES account(account_id),
    FOREIGN KEY (to_account) REFERENCES account(account_id)
);

CREATE TABLE fraud_rule (
    rule_id TEXT PRIMARY KEY,
    rule_name TEXT NOT NULL,
    pattern_category TEXT NOT NULL,
    severity TEXT CHECK(severity IN ('CRITICAL', 'HIGH', 'MEDIUM')) NOT NULL,
    risk_weight INTEGER NOT NULL,
    description TEXT NOT NULL
);

CREATE TABLE alert (
    alert_id INTEGER PRIMARY KEY AUTOINCREMENT,
    run_date TEXT NOT NULL,
    rule_id TEXT NOT NULL,
    account_id TEXT NOT NULL,
    trigger_txn_id TEXT NOT NULL,
    evidence_summary TEXT NOT NULL,
    UNIQUE (rule_id, trigger_txn_id),
    FOREIGN KEY (rule_id) REFERENCES fraud_rule(rule_id),
    FOREIGN KEY (account_id) REFERENCES account(account_id),
    FOREIGN KEY (trigger_txn_id) REFERENCES bank_transaction(txn_id)
);

CREATE TABLE alert_review (
    review_id INTEGER PRIMARY KEY AUTOINCREMENT,
    alert_id INTEGER NOT NULL UNIQUE,
    analyst_name TEXT NOT NULL,
    decision TEXT CHECK(decision IN ('CONFIRMED_FRAUD', 'FALSE_POSITIVE')) NOT NULL,
    analyst_notes TEXT,
    FOREIGN KEY (alert_id) REFERENCES alert(alert_id)
);

CREATE INDEX idx_txn_from_time ON bank_transaction(from_account, txn_timestamp);
CREATE INDEX idx_txn_to_time ON bank_transaction(to_account, txn_timestamp);

-- ============================================================================
-- 2. FRAUD RULE CATALOGUE
-- ============================================================================

INSERT INTO fraud_rule VALUES
('RULE-01', 'Circular Money Trail (Layering)', 'Money Laundering', 'CRITICAL', 50, 'Multi-hop transfer cycle (A -> B -> C -> A) within 24h using WITH RECURSIVE.'),
('RULE-02', 'Structuring Just Under Rs 50,000', 'AML Compliance', 'HIGH', 35, '3+ deposits between Rs 45,000 and Rs 49,999 within 24h.'),
('RULE-03', 'High-Frequency Velocity Spike', 'Account Takeover', 'CRITICAL', 45, '5+ outgoing transfers within a rolling 5-minute window.'),
('RULE-04', 'Statistical Amount Outlier (>3x Avg)', 'Behavioral Anomaly', 'MEDIUM', 25, 'Transaction exceeding 3x account historical average.'),
('RULE-05', 'Dormant Account Reactivation', 'Sleeper Account', 'HIGH', 30, 'Account inactive >180 days suddenly moving >= Rs 25,000 via LAG().'),
('RULE-06', 'Duplicate Rapid Transfer', 'Replay Fraud', 'MEDIUM', 20, 'Identical sender, receiver, and amount within 120 seconds.');

-- ============================================================================
-- 3. SEED DATA & 5 PLANTED FRAUD CASES
-- ============================================================================

INSERT INTO customer VALUES
(1, 'Aarav Sharma', 'VERIFIED', 'Delhi', '2023-02-10'),
(2, 'Priya Nair', 'VERIFIED', 'Bengaluru', '2022-08-15'),
(3, 'Vikram Malhotra', 'HIGH_RISK', 'Mumbai', '2024-01-05'),
(4, 'Neha Verma', 'VERIFIED', 'Chandigarh', '2021-06-20'),
(5, 'Rohan Kulkarni', 'VERIFIED', 'Pune', '2023-11-12'),
(6, 'Karan Singhania', 'HIGH_RISK', 'Gurugram', '2024-03-01'),
(7, 'Ananya Iyer', 'VERIFIED', 'Chennai', '2022-04-18');

INSERT INTO account VALUES
('ACC-101', 1, 'SAVINGS', 145000.00, 'ACTIVE', '2023-02-12'),
('ACC-102', 2, 'SAVINGS', 320000.00, 'ACTIVE', '2022-08-16'),
('ACC-103', 3, 'CURRENT', 890000.00, 'ACTIVE', '2024-01-06'),
('ACC-104', 4, 'SAVINGS', 95000.00, 'DORMANT', '2021-06-22'),
('ACC-105', 5, 'CURRENT', 510000.00, 'ACTIVE', '2023-11-15'),
('ACC-106', 6, 'CORPORATE', 1250000.00, 'ACTIVE', '2024-03-02'),
('ACC-107', 7, 'SAVINGS', 210000.00, 'ACTIVE', '2022-04-20');

INSERT INTO bank_transaction VALUES
('TXN-001', 'ACC-101', 'ACC-102', 4500.00, 'UPI', '2026-11-01 10:15:00', 'Rent split'),
('TXN-002', 'ACC-101', 'ACC-107', 3200.00, 'UPI', '2026-11-10 14:20:00', 'Utility bill'),
('TXN-003', 'ACC-101', 'ACC-102', 5100.00, 'IMPS', '2026-11-20 09:05:00', 'Monthly transfer'),
('TXN-004', 'ACC-101', 'ACC-107', 4800.00, 'UPI', '2026-12-01 18:30:00', 'Groceries'),
('TXN-005', 'ACC-102', 'ACC-107', 12000.00, 'NEFT', '2026-11-15 11:00:00', 'Vendor payment'),
('TXN-006', 'ACC-102', 'ACC-101', 8500.00, 'UPI', '2026-11-28 16:45:00', 'Reimbursement'),
('TXN-007', 'ACC-104', 'ACC-101', 1500.00, 'UPI', '2026-04-10 12:00:00', 'Last activity before dormancy'),
-- Case 1: Circular Ring (ACC-103 -> ACC-105 -> ACC-106 -> ACC-103)
('TXN-F101', 'ACC-103', 'ACC-105', 250000.00, 'RTGS', '2026-12-12 09:00:00', 'Consulting fee leg 1'),
('TXN-F102', 'ACC-105', 'ACC-106', 248000.00, 'RTGS', '2026-12-12 10:15:00', 'Invoice settlement leg 2'),
('TXN-F103', 'ACC-106', 'ACC-103', 245000.00, 'RTGS', '2026-12-12 11:30:00', 'Refund return leg 3'),
-- Case 2: Structuring under Rs 50,000
('TXN-F201', 'ACC-103', 'ACC-106', 49500.00, 'CASH_DEPOSIT', '2026-12-12 12:05:00', 'Branch deposit 1'),
('TXN-F202', 'ACC-105', 'ACC-106', 48900.00, 'CASH_DEPOSIT', '2026-12-12 13:20:00', 'Branch deposit 2'),
('TXN-F203', 'ACC-107', 'ACC-106', 49800.00, 'CASH_DEPOSIT', '2026-12-12 14:10:00', 'Branch deposit 3'),
-- Case 3: Velocity Spike (5 txns in 4 mins)
('TXN-F301', 'ACC-102', 'ACC-103', 9500.00, 'IMPS', '2026-12-12 15:01:00', 'Rapid transfer 1'),
('TXN-F302', 'ACC-102', 'ACC-105', 9800.00, 'IMPS', '2026-12-12 15:02:10', 'Rapid transfer 2'),
('TXN-F303', 'ACC-102', 'ACC-106', 9200.00, 'IMPS', '2026-12-12 15:03:05', 'Rapid transfer 3'),
('TXN-F304', 'ACC-102', 'ACC-107', 9900.00, 'IMPS', '2026-12-12 15:04:00', 'Rapid transfer 4'),
('TXN-F305', 'ACC-102', 'ACC-101', 9700.00, 'IMPS', '2026-12-12 15:04:50', 'Rapid transfer 5'),
-- Case 4: Statistical Outlier (>3x avg)
('TXN-F401', 'ACC-101', 'ACC-103', 68000.00, 'NEFT', '2026-12-12 16:00:00', 'Unusual large transfer'),
-- Case 5: Dormant Account + Duplicate Transfer
('TXN-F501', 'ACC-104', 'ACC-106', 42000.00, 'IMPS', '2026-12-12 17:10:00', 'Dormant sweep'),
('TXN-F502', 'ACC-104', 'ACC-106', 42000.00, 'IMPS', '2026-12-12 17:11:15', 'Dormant sweep duplicate');

-- ============================================================================
-- 4. DETECTION ENGINE QUERIES (PURE ANSI SQL)
-- ============================================================================

-- RULE-01: Circular Transfers via WITH RECURSIVE
INSERT OR IGNORE INTO alert (run_date, rule_id, account_id, trigger_txn_id, evidence_summary)
WITH RECURSIVE transfer_chain AS (
    SELECT
        from_account AS origin_acc,
        to_account AS current_acc,
        txn_id AS latest_txn_id,
        unixepoch(txn_timestamp) AS start_sec,
        unixepoch(txn_timestamp) AS last_sec,
        1 AS hop_count,
        from_account || ' -> ' || to_account AS path
    FROM bank_transaction
    WHERE date(txn_timestamp) = '2026-12-12'
    UNION ALL
    SELECT
        tc.origin_acc,
        bt.to_account,
        bt.txn_id,
        tc.start_sec,
        unixepoch(bt.txn_timestamp),
        tc.hop_count + 1,
        tc.path || ' -> ' || bt.to_account
    FROM transfer_chain tc
    JOIN bank_transaction bt
      ON tc.current_acc = bt.from_account
     AND unixepoch(bt.txn_timestamp) > tc.last_sec
     AND unixepoch(bt.txn_timestamp) <= tc.start_sec + 86400
    WHERE tc.hop_count < 4
      AND tc.origin_acc <> tc.current_acc
)
SELECT '2026-12-12', 'RULE-01', origin_acc, latest_txn_id,
       'Cycle detected in ' || hop_count || ' hops: ' || path
FROM transfer_chain
WHERE origin_acc = current_acc AND hop_count >= 3;

-- RULE-02: Structuring
INSERT OR IGNORE INTO alert (run_date, rule_id, account_id, trigger_txn_id, evidence_summary)
SELECT '2026-12-12', 'RULE-02', to_account, MAX(txn_id),
       COUNT(*) || ' sub-threshold deposits totaling Rs ' || SUM(amount) || ' within 24h'
FROM bank_transaction
WHERE date(txn_timestamp) = '2026-12-12' AND amount BETWEEN 45000.00 AND 49999.99
GROUP BY to_account
HAVING COUNT(*) >= 3;

-- RULE-03: Velocity Spike (Rolling 5-minute window)
INSERT OR IGNORE INTO alert (run_date, rule_id, account_id, trigger_txn_id, evidence_summary)
WITH velocity_calc AS (
    SELECT txn_id, from_account,
           COUNT(*) OVER (
               PARTITION BY from_account
               ORDER BY unixepoch(txn_timestamp)
               RANGE BETWEEN 300 PRECEDING AND CURRENT ROW
           ) AS txns_in_5min
    FROM bank_transaction
    WHERE date(txn_timestamp) = '2026-12-12'
)
SELECT '2026-12-12', 'RULE-03', from_account, txn_id,
       'Velocity spike: ' || txns_in_5min || ' outgoing transfers within 5 minutes'
FROM velocity_calc
WHERE txns_in_5min >= 5;

-- RULE-04: Outlier (>3x Historical Average)
INSERT OR IGNORE INTO alert (run_date, rule_id, account_id, trigger_txn_id, evidence_summary)
WITH baseline_stats AS (
    SELECT txn_id, from_account, amount, txn_timestamp,
           AVG(amount) OVER (PARTITION BY from_account ORDER BY txn_timestamp ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS prior_avg,
           COUNT(*) OVER (PARTITION BY from_account ORDER BY txn_timestamp ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS prior_count
    FROM bank_transaction
)
SELECT '2026-12-12', 'RULE-04', from_account, txn_id,
       'Amount Rs ' || amount || ' is ' || ROUND(amount / prior_avg, 1) || 'x prior avg (Rs ' || ROUND(prior_avg, 2) || ')'
FROM baseline_stats
WHERE date(txn_timestamp) = '2026-12-12' AND prior_count >= 3 AND amount > (3 * prior_avg);

-- RULE-05: Dormant Account Reactivation (>180 days via LAG)
INSERT OR IGNORE INTO alert (run_date, rule_id, account_id, trigger_txn_id, evidence_summary)
WITH inactivity_check AS (
    SELECT txn_id, from_account, amount, txn_timestamp,
           LAG(txn_timestamp) OVER (PARTITION BY from_account ORDER BY txn_timestamp) AS prev_txn_time
    FROM bank_transaction
)
SELECT '2026-12-12', 'RULE-05', from_account, txn_id,
       'Dormant for ' || CAST(julianday(txn_timestamp) - julianday(prev_txn_time) AS INTEGER) || ' days before moving Rs ' || amount
FROM inactivity_check
WHERE date(txn_timestamp) = '2026-12-12'
  AND prev_txn_time IS NOT NULL
  AND (julianday(txn_timestamp) - julianday(prev_txn_time)) >= 180
  AND amount >= 25000.00;

-- RULE-06: Duplicate Rapid Transfer
INSERT OR IGNORE INTO alert (run_date, rule_id, account_id, trigger_txn_id, evidence_summary)
WITH dup_check AS (
    SELECT txn_id, from_account, to_account, amount, txn_timestamp,
           LAG(txn_timestamp) OVER (PARTITION BY from_account, to_account, amount ORDER BY txn_timestamp) AS prev_time
    FROM bank_transaction
)
SELECT '2026-12-12', 'RULE-06', from_account, txn_id,
       'Duplicate Rs ' || amount || ' transfer to ' || to_account || ' within ' || (unixepoch(txn_timestamp) - unixepoch(prev_time)) || ' seconds'
FROM dup_check
WHERE date(txn_timestamp) = '2026-12-12'
  AND prev_time IS NOT NULL
  AND (unixepoch(txn_timestamp) - unixepoch(prev_time)) <= 120;

-- ============================================================================
-- 5. RISK SCORE VIEW & ANALYST REVIEWS
-- ============================================================================

CREATE VIEW vw_account_risk_scores AS
SELECT
    a.account_id,
    c.full_name AS customer_name,
    c.kyc_status,
    COUNT(al.alert_id) AS total_alerts,
    COALESCE(SUM(fr.risk_weight), 0) AS cumulative_risk_score,
    CASE
        WHEN COALESCE(SUM(fr.risk_weight), 0) >= 60 THEN 'CRITICAL_FREEZE'
        WHEN COALESCE(SUM(fr.risk_weight), 0) >= 30 THEN 'HIGH_REVIEW'
        WHEN COALESCE(SUM(fr.risk_weight), 0) > 0  THEN 'MONITOR'
        ELSE 'CLEAN'
    END AS risk_tier
FROM account a
JOIN customer c ON a.customer_id = c.customer_id
LEFT JOIN alert al ON a.account_id = al.account_id
LEFT JOIN fraud_rule fr ON al.rule_id = fr.rule_id
GROUP BY a.account_id, c.full_name, c.kyc_status;

INSERT INTO alert_review (alert_id, analyst_name, decision, analyst_notes) VALUES
(1, 'Analyst_Team_A', 'CONFIRMED_FRAUD', 'Verified 3-hop layering loop.'),
(2, 'Analyst_Team_A', 'CONFIRMED_FRAUD', 'Structured cash deposits under Rs 50k.'),
(3, 'Analyst_Team_B', 'CONFIRMED_FRAUD', 'Automated script drain.'),
(4, 'Analyst_Team_B', 'FALSE_POSITIVE', 'Verified property down-payment via callback.'),
(5, 'Analyst_Team_A', 'CONFIRMED_FRAUD', 'Dormant account compromised.');

-- ============================================================================
-- 6. DASHBOARD OUTPUT QUERIES (Displayed in VS Code Results Tab)
-- ============================================================================

-- Result Table 1: Triggered Fraud Alerts
SELECT al.alert_id, al.rule_id, fr.severity, al.account_id, al.trigger_txn_id, al.evidence_summary
FROM alert al JOIN fraud_rule fr ON al.rule_id = fr.rule_id
ORDER BY al.alert_id;

-- Result Table 2: Top Risky Accounts
SELECT * FROM vw_account_risk_scores
WHERE cumulative_risk_score > 0
ORDER BY cumulative_risk_score DESC;

-- Result Table 3: Rule Effectiveness & False-Positive Rate
SELECT fr.rule_id, fr.rule_name, COUNT(al.alert_id) AS alerts_triggered,
       SUM(CASE WHEN ar.decision = 'CONFIRMED_FRAUD' THEN 1 ELSE 0 END) AS confirmed_fraud,
       SUM(CASE WHEN ar.decision = 'FALSE_POSITIVE' THEN 1 ELSE 0 END) AS false_positives,
       ROUND(100.0 * SUM(CASE WHEN ar.decision = 'FALSE_POSITIVE' THEN 1 ELSE 0 END) / NULLIF(COUNT(ar.review_id), 0), 1) AS fp_rate_pct
FROM fraud_rule fr
LEFT JOIN alert al ON fr.rule_id = al.rule_id
LEFT JOIN alert_review ar ON al.alert_id = ar.alert_id
GROUP BY fr.rule_id, fr.rule_name;