"""Locale-independent date and time rendering (no strftime month names)."""

from __future__ import annotations

from datetime import date, datetime, timedelta, timezone

IST = timezone(timedelta(hours=5, minutes=30))

MONTHS = ("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

DATE_STYLES = (
    "dd-mm-yy",      # 03-01-26
    "dd-mm-yyyy",    # 03-01-2026
    "dd/mm/yy",      # 03/01/26
    "dd/mm/yyyy",    # 03/01/2026
    "ddMonyy",       # 03Jan26
    "dd-Mon-yy",     # 03-Jan-26
    "dd-MON-yy",     # 03-JAN-26
    "dd Mon yyyy",   # 03 Jan 2026
    "d Mon",         # 3 Jan       (no year: read with the message's received time)
    "Mon dd, yyyy",  # Jan 03, 2026
    "yyyy-mm-dd",    # 2026-01-03
)

TIME_STYLES = (
    "HH:MM:SS",  # 14:05:09
    "HH:MM",     # 14:05
    "hh:mm AM",  # 02:05 PM
)


def format_date(d: date | datetime, style: str) -> str:
    dd, mm, yyyy = d.day, d.month, d.year
    yy = yyyy % 100
    mon = MONTHS[mm - 1]
    match style:
        case "dd-mm-yy":
            return f"{dd:02d}-{mm:02d}-{yy:02d}"
        case "dd-mm-yyyy":
            return f"{dd:02d}-{mm:02d}-{yyyy}"
        case "dd/mm/yy":
            return f"{dd:02d}/{mm:02d}/{yy:02d}"
        case "dd/mm/yyyy":
            return f"{dd:02d}/{mm:02d}/{yyyy}"
        case "ddMonyy":
            return f"{dd:02d}{mon}{yy:02d}"
        case "dd-Mon-yy":
            return f"{dd:02d}-{mon}-{yy:02d}"
        case "dd-MON-yy":
            return f"{dd:02d}-{mon.upper()}-{yy:02d}"
        case "dd Mon yyyy":
            return f"{dd:02d} {mon} {yyyy}"
        case "d Mon":
            return f"{dd} {mon}"
        case "Mon dd, yyyy":
            return f"{mon} {dd:02d}, {yyyy}"
        case "yyyy-mm-dd":
            return f"{yyyy}-{mm:02d}-{dd:02d}"
    raise ValueError(f"unknown date style {style!r}")


def format_time(t: datetime, style: str) -> str:
    match style:
        case "HH:MM:SS":
            return f"{t.hour:02d}:{t.minute:02d}:{t.second:02d}"
        case "HH:MM":
            return f"{t.hour:02d}:{t.minute:02d}"
        case "hh:mm AM":
            h = t.hour % 12 or 12
            return f"{h:02d}:{t.minute:02d} {'AM' if t.hour < 12 else 'PM'}"
    raise ValueError(f"unknown time style {style!r}")


def iso(t: datetime) -> str:
    return t.isoformat(timespec="seconds")


def parse_iso(s: str) -> datetime:
    return datetime.fromisoformat(s)
