"""Count SQL statements for equivalent register projections on synthetic data.

Run with Python 3, without Android or a saved database. The baseline reproduces
RoomTestRunRepository.listSummaries for schema 2. This is not a timing test.
"""
import json
from pathlib import Path
import re
import sqlite3

ROOT = Path(__file__).resolve().parents[1] / "app"
BATCH_SQL = """
    SELECT r.runId, s.name, r.scenarioVersion, r.status, r.startedAtMillis,
           r.completedAtMillis, r.revision, COUNT(e.eventId),
           GROUP_CONCAT(DISTINCT e.actionKind)
    FROM test_runs r
    JOIN scenarios s ON s.scenarioId = r.scenarioId AND s.version = r.scenarioVersion
    LEFT JOIN test_events e ON e.runId = r.runId
    GROUP BY r.runId
    ORDER BY r.startedAtMillis DESC, r.runId
"""


def seed(db):
    schema_file, = (ROOT / "schemas").glob("*/2.json")
    schema = json.loads(schema_file.read_text(encoding="utf-8"))["database"]
    db.execute("PRAGMA foreign_keys = ON")
    for entity in schema["entities"]:
        for item in [entity, *entity.get("indices", [])]:
            db.execute(item["createSql"].replace("${TABLE_NAME}", entity["tableName"]))
    # Include repeated names, tied start times, empty sessions and repeated services.
    for n in range(1000):
        scenario, run = f"test-{n}", f"r-{n}"
        start = 1000000 + 10 * (n // 2)
        status = "COMPLETED" if n % 3 else "RUNNING"
        end = start + 7 if status == "COMPLETED" else None
        db.execute("INSERT INTO scenarios VALUES (?, ?, ?, ?)",
                   (scenario, 1, f"Control {n % 4}", None))
        db.execute("INSERT INTO test_runs VALUES (?, ?, ?, ?, ?, ?, ?)",
                   (run, scenario, 1, status, start, end, n % 5))
        for k, kind in enumerate(("SMS", "DATA", "VOICE", "SMS")[:n % 5]):
            db.execute("INSERT INTO scenario_steps VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                       (scenario, 1, str(k), k, "Trial", "Synthetic", kind, "test", None, None, None))
            db.execute(
                """INSERT INTO test_events (eventId, runId, stepId, eventOrder, actionKind,
                   actionDestinationOrTarget, occurredAtMillis) VALUES (?, ?, ?, ?, ?, ?, ?)""",
                (f"e-{n}-{k}", run, str(k), k, kind, "test", start + 1 + k),
            )
    db.commit()


def original(db):
    dao, = (ROOT / "src/main").rglob("TestDialerDatabase.kt")
    methods = re.findall(r'@Query\("([^"]+)"\)\s+abstract fun (\w+)\(', dao.read_text(encoding="utf-8"))
    queries = {name: sql for sql, name in methods}
    for run, scenario, version, status, start, end, revision in db.execute(queries["listRuns"]):
        key = {"id": scenario, "version": version}
        name = db.execute(queries["findScenario"], key).fetchone()[2]
        count = db.execute(queries["eventCount"], {"runId": run}).fetchone()[0]
        services = db.execute(queries["serviceTypes"], {"runId": run})
        yield run, name, version, status, start, end, revision, count, frozenset(r[0] for r in services)


def batch(db):
    for row in db.execute(BATCH_SQL):
        yield (*row[:-1], frozenset(row[-1].split(",")) if row[-1] else frozenset())


def main():
    db = sqlite3.connect(":memory:")
    try:
        seed(db)
        statements = []
        db.set_trace_callback(statements.append)
        reference = list(original(db))
        before = len(statements)
        statements.clear()
        candidate = list(batch(db))
        after = len(statements)
        if reference != candidate or len(reference) != 1000 or (before, after) != (3001, 1):
            raise AssertionError(f"Check summary projections and query counts ({before}, {after})")
        print(f"SQLite {sqlite3.sqlite_version}, Room schema 2. Matching summaries: {len(reference)}. "
              f"Events: {sum(r[-2] for r in reference)}. Empty runs: {sum(r[-2] == 0 for r in reference)}. "
              f"SELECTs: {before} vs {after}.")
    finally:
        db.close()


if __name__ == "__main__":
    main()
