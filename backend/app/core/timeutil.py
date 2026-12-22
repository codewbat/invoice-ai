"""UTC time helpers (backend-design §4.4). Frozen interface."""

from datetime import UTC, date, datetime


def utcnow() -> datetime:  # naive UTC, second precision (SQLite-friendly)
    return datetime.now(UTC).replace(tzinfo=None, microsecond=0)


def utc_today() -> date:
    return datetime.now(UTC).date()


def to_iso_z(dt: datetime | None) -> str | None:
    if dt is None:
        return None
    return dt.replace(tzinfo=None, microsecond=0).isoformat() + "Z"
