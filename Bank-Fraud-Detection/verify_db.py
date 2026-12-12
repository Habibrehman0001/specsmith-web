
import sqlite3

# Connect to the existing database
conn = sqlite3.connect("fraud_detection.db")
cursor = conn.cursor()

print("DATABASE CHECK")

# Check database integrity
print("Database integrity:", 
      cursor.execute("PRAGMA integrity_check").fetchone()[0])

# Display all tables
tables = cursor.execute(
    "SELECT name FROM sqlite_master WHERE type='table'"
).fetchall()

print("\nDATABASE TABLES:")
for table in tables:
    print(table[0])

# Count fraud alerts
alerts = cursor.execute(
    "SELECT COUNT(*) FROM alert"
).fetchone()[0]

print("\nTotal Fraud Alerts:", alerts)

# Count account risk records
scores = cursor.execute(
    "SELECT COUNT(*) FROM vw_account_risk_scores"
).fetchone()[0]

print("Total Account Risk Records:", scores)

conn.close()
print("\nDATABASE VERIFICATION COMPLETED")
