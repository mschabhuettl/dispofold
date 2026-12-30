"""Synthetic demo dataset: invented people, real shift times of the dispatch centre.

Everything is derived from random.Random instances seeded with the given seed, so the same
month, seed and options always give the same dataset.
"""

import argparse
import json
import random
import sys
from datetime import date, timedelta

from .demand import coverage_segments
from .feasibility import capacity_hours, check_feasibility, demand_hours
from .holidays import austrian_holidays
from .timeutil import DAY, add_months, hhmm, interval, minutes, month_days, parse_month

FORMAT = "dispofold/dataset"
VERSION = 2
TARGET_RATIO = 0.825
HISTORY_MONTHS = 12

AREAS = [
    ("AN", "Notrufannahme", "#B45309"),
    ("DR", "Disposition Rettung", "#15803D"),
    ("TV", "Transportvermittlung", "#2563EB"),
    ("LF", "Lageführung", "#7C3AED"),
    ("TS", "Technik und Systeme", "#0E7490"),
]

# id, area, code (short name in the roster), name, start, end, category, colour
SHIFTS = [
    ("AN-F", "AN", "A1", "Annahme früh 06:30", "06:30", "14:30", "EARLY", "#F3E3D8"),
    ("AN-T", "AN", "A2", "Annahme Tag 07:00", "07:00", "19:00", "DAY", "#F6EAE1"),
    ("AN-S", "AN", "A3", "Annahme spät 14:00", "14:00", "22:00", "LATE", "#EED9C9"),
    ("AN-N", "AN", "A4", "Annahme Nacht 21:30", "21:30", "06:30", "NIGHT", "#E7C8B0"),
    ("DR-T", "DR", "R1", "Disposition Tag 07:00", "07:00", "19:00", "DAY", "#E3F0E8"),
    ("DR-M", "DR", "R2", "Disposition Mitte 09:00", "09:00", "17:00", "DAY", "#E3F0E8"),
    ("DR-A", "DR", "R3", "Disposition Abend 13:00", "13:00", "21:00", "LATE", "#CCE3D4"),
    ("DR-N", "DR", "R4", "Disposition Nacht 19:00", "19:00", "07:00", "NIGHT", "#B4D6C1"),
    ("TV-F", "TV", "V1", "Transport früh 07:30", "07:30", "15:30", "EARLY", "#DCE6FC"),
    ("TV-S", "TV", "V2", "Transport spät 11:30", "11:30", "19:30", "LATE", "#CFDDFB"),
    ("LF-T", "LF", "L1", "Lageführung Tag", "07:00", "19:00", "DAY", "#EFE7FD"),
    ("LF-N", "LF", "L2", "Lageführung Nacht", "19:00", "07:00", "NIGHT", "#D5C0F9"),
    ("TS-T", "TS", "S1", "Technik Tag 08:00", "08:00", "16:30", "DAY", "#E2EEF2"),
]

# Large profile: start time variants per area on top of the shifts above, as
# (first start, last start, step in minutes, lengths in minutes). Categories follow from the times.
VARIANTS = {
    "AN": [("05:30", "06:45", 15, (480, 600)), ("07:00", "10:00", 15, (480, 510)),
           ("12:00", "15:00", 15, (480, 540)), ("19:00", "22:00", 15, (600, 720))],
    "DR": [("06:00", "06:45", 15, (480, 600)), ("07:00", "10:00", 15, (480, 510)),
           ("11:00", "15:00", 15, (480, 540)), ("18:00", "21:00", 30, (600, 720))],
    "TV": [("06:00", "06:45", 15, (480, 510)), ("07:00", "10:30", 15, (480, 510)),
           ("11:00", "14:00", 30, (480, 510))],
    "LF": [("06:00", "06:30", 30, (720,)), ("18:00", "20:00", 30, (720,))],
    "TS": [("07:00", "09:00", 15, (480, 510))],
}
# Usage profile: the large catalogue, but the demand comes from long shifts (10 and 12 hours, by times per area,
# added to the catalogue where no variant has them) that take most duties of the history months; the other variants
# are used now and then (USAGE_RARE of the duties, on about half of them), as in a centre whose planners keep to a few
# shifts. Every shift gets its share of its area's duties in the USAGE_MONTHS months before the planning month.
USUAL_MIXES = {
    "AN": {"WD": {("06:00", "16:00"): 3, ("07:00", "19:00"): 4, ("12:00", "22:00"): 3, ("20:00", "06:00"): 3},
           "WE": {("06:00", "16:00"): 2, ("07:00", "19:00"): 3, ("12:00", "22:00"): 3, ("20:00", "06:00"): 3}},
    "DR": {"WD": {("07:00", "19:00"): 4, ("06:00", "16:00"): 2, ("11:00", "21:00"): 2, ("19:00", "07:00"): 3},
           "WE": {("07:00", "19:00"): 3, ("11:00", "21:00"): 1, ("19:00", "07:00"): 3}},
    "TV": {"WD": {("06:00", "16:00"): 3, ("10:00", "20:00"): 2}, "WE": {("06:00", "16:00"): 1, ("10:00", "20:00"): 1}},
    "LF": {"WD": {("07:00", "19:00"): 1, ("19:00", "07:00"): 1}, "WE": {("07:00", "19:00"): 1, ("19:00", "07:00"): 1}},
    "TS": {"WD": {("07:00", "17:00"): 1}, "WE": {("07:00", "17:00"): 1}},
}
USAGE_MONTHS = 3
USAGE_RARE = 0.08
# Personal patterns of the usage profile: the share of people who work every shift of an area as it comes; the others
# keep to one length (or with NARROW_TWO_LENGTHS two) and two or three of the area's usual shifts of that length.
BROAD_SHARE = 0.25
NARROW_TWO_LENGTHS = 0.3
VARIANT_NAMES = {"AN": "Annahme", "DR": "Disposition", "TV": "Transport", "LF": "Lageführung", "TS": "Technik"}
CATEGORY_NAMES = {"EARLY": "früh", "DAY": "Tag", "LATE": "spät", "NIGHT": "Nacht"}

# Restriction mix per profile: share of people with shift restrictions, restrictions per person,
# share of every-day ones, share of NEVER, share of people with a weekday category restriction.
RESTRICTION_MIX = {
    "standard": {"share": 0.55, "count": (1, 6), "everyDay": 0.6, "never": 0.8, "category": 0.05},
    "large": {"share": 1.0, "count": (5, 12), "everyDay": 0.2, "never": 0.6, "category": 0.6},
    "usage": {"share": 1.0, "count": (5, 12), "everyDay": 0.2, "never": 0.6, "category": 0.6},
}

# Reference staffing as shift counts per day type. Demand windows are the exact coverage of these
# mixes, so every window can be met by the area's shifts. Night counts are the same on all day
# types, which makes the part after midnight independent of the next day's type.
DAY_TYPES = {"WD": ["MON", "TUE", "WED", "THU", "FRI"], "WE": ["SAT", "SUN"], "HOL": ["HOL"]}
MIXES = {
    "AN": {
        "WD": {"AN-F": 3, "AN-T": 4, "AN-S": 3, "AN-N": 3},
        "WE": {"AN-F": 2, "AN-T": 3, "AN-S": 3, "AN-N": 3},
    },
    "DR": {
        "WD": {"DR-T": 4, "DR-M": 2, "DR-A": 2, "DR-N": 3},
        "WE": {"DR-T": 3, "DR-A": 1, "DR-N": 3},
    },
    "TV": {
        "WD": {"TV-F": 3, "TV-S": 2},
        "WE": {"TV-F": 1, "TV-S": 1},
    },
    "LF": {"WD": {"LF-T": 1, "LF-N": 1}, "WE": {"LF-T": 1, "LF-N": 1}},
    "TS": {"WD": {"TS-T": 1}, "WE": {"TS-T": 1}},
}
SCALED_AREAS = ("AN", "DR", "TV")  # sized to the staff; the others are fixed one-person posts
HOLIDAY_AS_WEEKEND = ("AN", "TV")  # these areas have their own (weekend-like) HOL rules
MAX_IS_MIN = ("LF",)  # exactly one person in charge

# Qualification groups of the invented demo centre: overlapping, many dispatchers also take calls,
# the shift leaders come from dispatch.
AREA_GROUPS = [
    (("AN",), 28), (("AN", "TV"), 18), (("TV",), 10), (("AN", "DR"), 30), (("DR",), 14),
    (("DR", "LF"), 6), (("AN", "DR", "LF"), 4), (("TS",), 3), (("DR", "TS"), 3), (("AN", "TS"), 2),
    (("AN", "DR", "TV"), 8), (("DR", "TV"), 6),
]

# code, name, reducesTarget, chargesAccount, compensatoryRest, colour
# The type of a sick note ("Abwesenheit eintragen" in the plan offers it first).
SICK = "K"
ABSENCE_TYPES = [
    ("U", "Urlaub", True, False, False, "#A3C585"),
    ("ER", "Ersatzruhe", True, False, True, "#8FD3C7"),
    ("K", "Krankenstand", True, False, False, "#E39B8F"),
    ("ZA", "Zeitausgleich", True, True, False, "#C8C08A"),
    ("KUR", "Kur und Rehabilitation", True, False, False, "#B9A3CF"),
    ("KA", "Karenz", True, False, False, "#BFBFBF"),
    ("PF", "Pflegefreistellung", True, False, False, "#E7B98C"),
    ("SU", "Sonderurlaub", True, False, False, "#A9C9E6"),
    ("FB", "Fortbildung", True, False, False, "#8FB3D9"),
    ("REI", "Dienstreise", True, False, False, "#A7B7C7"),
    ("AU", "Arbeitsunfall", True, False, False, "#D98F8F"),
    ("PM", "Papamonat", True, False, False, "#C7B6A0"),
]

FIRST_NAMES = [
    "Anna", "Bernhard", "Christa", "Daniel", "Elke", "Florian", "Gerda", "Harald", "Ines", "Johann",
    "Karin", "Lukas", "Martina", "Norbert", "Olivia", "Peter", "Renate", "Stefan", "Theresa", "Ulrich",
    "Verena", "Werner", "Andrea", "Bettina", "Clemens", "Doris", "Erwin", "Franziska", "Georg", "Hannah",
    "Isabella", "Jakob", "Katharina", "Leopold", "Magdalena", "Matthias", "Nina", "Oskar", "Paula",
    "Raphael", "Sabine", "Thomas", "Ursula", "Viktor", "Waltraud", "Alexander", "Birgit", "Christoph",
    "Elisabeth", "Fabian", "Gabriele", "Herbert", "Johanna", "Klaus", "Lena", "Manuel", "Monika", "Patrick",
    "Rosa", "Sebastian", "Tanja", "Valentin", "Barbara", "Dominik", "Eva", "Gregor", "Julia", "Markus",
]
NAME_STEMS = [
    "Ahorn", "Birken", "Eichen", "Feld", "Grün", "Hasel", "Kirch", "Linden", "Moos", "Reh", "Stein",
    "Tannen", "Wald", "Wiesen", "Zirben", "Brunn", "Hof", "Rosen", "Sonnen", "Lärchen", "Quellen", "Bach",
    "Erlen", "Fichten", "Hollen", "Kogel", "Leiten", "Rainer", "Schatten", "Weiden",
]
NAME_ENDINGS = [
    "er", "berger", "eder", "huber", "leitner", "mayr", "gruber", "hofer", "bichler", "egger", "steiner",
    "wieser", "bauer", "lechner", "auer", "reiter", "kogler", "winkler",
]
FAMILY_NOTES = ["Kinderbetreuung", "Pflege von Angehörigen", "Kinderbetreuung (Schule)"]


def _shift(sid: str) -> tuple:
    return next(s for s in SHIFTS if s[0] == sid)


def _shift_interval(sid: str) -> tuple[int, int]:
    s = _shift(sid)
    return interval(s[4], s[5])


def _category(start: int, end: int) -> str:
    """Category from the times: night (ends after midnight), early (starts before 7:00), day (ends by 19:00), late."""
    if end > DAY:
        return "NIGHT"
    if start < 7 * 60:
        return "EARLY"
    return "DAY" if end <= 19 * 60 else "LATE"


def _catalog(profile: str, area_ids: list[str]) -> dict[str, tuple]:
    """Shifts of the profile by id: the reference shifts, for the large profile plus the VARIANTS."""
    shifts = {s[0]: s for s in SHIFTS if s[1] in area_ids}
    if profile == "standard":
        return shifts
    colors = {}
    for s in SHIFTS:
        colors.setdefault((s[1], s[6]), s[7])
    for area in area_ids:
        ref = next(s for s in SHIFTS if s[1] == area)
        letter = ref[2][0]
        taken = {(s[4], s[5]) for s in SHIFTS if s[1] == area}
        n = 10
        for first, last, step, lengths in VARIANTS[area]:
            for start in range(minutes(first), minutes(last) + 1, step):
                for length in lengths:
                    times = (hhmm(start), hhmm(start + length))
                    if times in taken:
                        continue
                    category = _category(start, start + length)
                    color = colors.get((area, category), ref[7])
                    name = f"{VARIANT_NAMES[area]} {CATEGORY_NAMES[category]} {times[0]}-{times[1]}"
                    sid = f"{area}-{n:03d}"
                    shifts[sid] = (sid, area, f"{letter}{n}", name, *times, category, color)
                    taken.add(times)
                    n += 1
        if profile == "usage":
            for times in dict.fromkeys(t for m in USUAL_MIXES[area].values() for t in m):
                if times in taken:
                    continue
                start = minutes(times[0])
                end = start + (minutes(times[1]) - start) % DAY
                category = _category(start, end)
                name = f"{VARIANT_NAMES[area]} {CATEGORY_NAMES[category]} {times[0]}-{times[1]}"
                sid = f"{area}-{n:03d}"
                shifts[sid] = (sid, area, f"{letter}{n}", name, *times, category, colors.get((area, category), ref[7]))
                taken.add(times)
                n += 1
    return shifts


def _employed(person: dict, day: date) -> bool:
    iso = day.isoformat()
    return ((person["entryDate"] is None or person["entryDate"] <= iso)
            and (person["exitDate"] is None or iso <= person["exitDate"]))


def _applies(r: dict, shift: tuple, day: date) -> bool:
    """Restriction r concerns this shift on this day (like Restriction.appliesOn plus shift or category)."""
    iso = day.isoformat()
    return ((r["shiftId"] == shift[0] or r["category"] == shift[6])
            and (r["validFrom"] is None or r["validFrom"] <= iso) and (r["validTo"] is None or iso <= r["validTo"])
            and r["weekday"] in (0, day.isoweekday()))


def _never_check(restrictions: list[dict], shifts: dict[str, tuple]):
    """allowed(person id, shift id, day): no NEVER restriction applies."""
    never: dict[str, list[dict]] = {}
    for r in restrictions:
        if r["kind"] == "NEVER":
            never.setdefault(r["personId"], []).append(r)

    def allowed(pid: str, sid: str, day: date) -> bool:
        return not any(_applies(r, shifts[sid], day) for r in never.get(pid, []))
    return allowed


def _quota(groups: list, n: int, rng: random.Random) -> list[tuple]:
    """Distribute n people over the groups proportionally (largest remainder), then shuffle."""
    total = sum(c for _, c in groups)
    raw = [(g, c * n / total) for g, c in groups]
    counts = [int(x) for _, x in raw]
    order = sorted(range(len(raw)), key=lambda i: (-(raw[i][1] - counts[i]), i))
    for i in order[: n - sum(counts)]:
        counts[i] += 1
    result = [g for (g, _), k in zip(groups, counts) for _ in range(k)]
    rng.shuffle(result)
    return result


def _people(n: int, area_ids: list[str], rng: random.Random) -> list[dict]:
    groups = []
    for group, count in AREA_GROUPS:
        g = tuple(a for a in group if a in area_ids)
        # Nobody may be qualified only for one-person posts, or they cannot reach their hours.
        if g and any(a in SCALED_AREAS for a in g):
            groups.append((g, count))
    names = [(f, s + e) for f in FIRST_NAMES for s in NAME_STEMS for e in NAME_ENDINGS]
    picked = rng.sample(names, n)
    hours = rng.choices([39.0, 42.0, 34.0, 30.0, 25.0, 20.0], weights=[46, 10, 14, 14, 10, 6], k=n)
    people, short_names = [], set()
    for i, (group, (first, last)) in enumerate(zip(_quota(groups, n, rng), picked)):
        short = (first[0] + last[:2]).upper().replace("Ä", "AE").replace("Ö", "OE").replace("Ü", "UE")
        base, k = short, 1
        while short in short_names:
            k += 1
            short = f"{base}{k}"
        short_names.add(short)
        family = []
        if rng.random() < 0.1:
            kind = rng.choice(["latestEnd", "earliestStart", "noNights"])
            family.append({
                "weekdays": sorted(rng.sample(range(1, 6), rng.choice([1, 2]))),
                "latestEnd": "18:00" if kind == "latestEnd" else None,
                "earliestStart": "08:00" if kind == "earliestStart" else None,
                "noNights": kind == "noNights",
                "note": rng.choice(FAMILY_NOTES),
            })
        people.append({
            "id": f"P{i + 1:04d}",
            "firstName": first,
            "lastName": last,
            "shortName": short,
            "weeklyHours": hours[i],
            "areaIds": [a for a in area_ids if a in group],
            "hoursAccount": round(rng.uniform(-20, 30) * 2) / 2,
            "compRestBalance": rng.choices(range(7), weights=[20, 15, 20, 15, 12, 10, 8])[0],
            "familyRules": family,
            "externalId": str(1001 + i),
            "entryDate": None,
            "exitDate": None,
        })
    return people


def _employment(people: list[dict], days: list[date], rng: random.Random) -> None:
    """Let about one person in fifty join or leave during the month. A new person starts with empty balances."""
    for k, p in enumerate(rng.sample(people, max(1, round(len(people) / 50)))):
        kind, day = [("entryDate", 16), ("exitDate", 20), ("entryDate", 9)][k % 3]
        p[kind] = days[day - 1].isoformat()
        if kind == "entryDate":
            p["hoursAccount"], p["compRestBalance"] = 0.0, 0


def _absences(people: list[dict], days: list[date], rng: random.Random) -> tuple[list[dict], set[str]]:
    """Absences of the month and the ids of people on leave for the whole month."""
    taken: dict[str, dict[str, str]] = {p["id"]: {} for p in people}
    n = len(people)
    whole_month = {p["id"] for p in people if p["entryDate"] is None and p["exitDate"] is None}
    order = [p["id"] for p in people]
    rng.shuffle(order)
    karenz = set([pid for pid in order if pid in whole_month][: round(n * 0.02)])
    for pid in karenz:
        for d in days:
            taken[pid][d.isoformat()] = "KA"

    def block(p: dict, code: str, length: int, only_weekdays: bool = False) -> None:
        pool = [d for d in days if _employed(p, d) and (d.weekday() < 5 or not only_weekdays)]
        start = rng.randrange(len(pool))
        for d in pool[start:start + length]:
            taken[p["id"]].setdefault(d.isoformat(), code)

    others = [p for p in people if p["id"] not in karenz]
    for p in others:
        r = rng.random()
        if r < 0.22:
            block(p, "U", rng.randint(5, 10))
        elif r < 0.25:
            block(p, "U", rng.randint(2, 4))
        if rng.random() < 0.12:
            block(p, "K", rng.randint(1, 5))
        if rng.random() < 0.08:
            block(p, "FB", rng.randint(1, 2), only_weekdays=True)
        if rng.random() < 0.08:
            block(p, "ZA", 1, only_weekdays=True)
        if rng.random() < 0.03:
            block(p, "PF", rng.randint(1, 3))
        if rng.random() < 0.02:
            block(p, "SU", 1, only_weekdays=True)
        if p["compRestBalance"] >= 2 and rng.random() < 0.3:
            for d in rng.sample([d for d in days if _employed(p, d)], rng.randint(1, 2)):
                taken[p["id"]].setdefault(d.isoformat(), "ER")
    for p in [p for p in others if p["id"] in whole_month][: round(n * 0.007)]:
        block(p, "KUR", 21)
    absences = [{"personId": pid, "date": d, "typeCode": code}
                for pid in sorted(taken) for d, code in sorted(taken[pid].items())]
    return absences, karenz


def _windows(counts: dict[str, int], spans_of=None) -> list[tuple[int, int, int]]:
    """Coverage of a shift mix on one day; night counts are equal every day, so yesterday is today."""
    spans = [(*(spans_of or _shift_interval)(sid), k) for sid, k in counts.items()]
    return coverage_segments(spans, spans)


def _day_type(area: str, day: date, holiday_dates: set[str]) -> str:
    if area in HOLIDAY_AS_WEEKEND and day.isoformat() in holiday_dates:
        return "HOL"
    return "WD" if day.weekday() < 5 else "WE"


def _size_mixes(area_ids: list[str], days: list[date], holiday_dates: set[str],
                targets: dict[str, float], table=None, spans_of=None) -> dict[str, dict[str, dict[str, int]]]:
    """Shift mixes per area and day type. Scaled areas get shifts added one at a time, in the
    proportions of MIXES (or the table given), until their hours reach the target hours of the area."""
    table = table or MIXES
    spans_of = spans_of or _shift_interval
    mixes = {a: {t: dict(m) for t, m in table[a].items()} for a in area_ids if a not in SCALED_AREAS}
    units: dict[str, list[dict]] = {}
    for area in (a for a in area_ids if a in SCALED_AREAS):
        types = ["WD", "WE"] + (["HOL"] if area in HOLIDAY_AS_WEEKEND else [])
        counts = {t: sum(1 for d in days if _day_type(area, d, holiday_dates) == t) for t in types}
        units[area] = []
        for sid in dict.fromkeys(sid for m in table[area].values() for sid in m):
            s, e = spans_of(sid)
            groups = [types] if e > DAY else [[t] for t in types]  # nights: same count every day
            for group in groups:
                base = table[area]["WE" if group[0] == "HOL" else group[0]].get(sid, 0)
                if base:
                    hours = (e - s) / 60 * sum(counts[t] for t in group)
                    units[area].append({"sid": sid, "types": group, "base": base, "hours": hours, "count": 0})
    done = {a: 0.0 for a in units}
    last = None
    while units and sum(done.values()) < sum(targets[a] for a in units):
        area = max(units, key=lambda a: (targets[a] - done[a]) / targets[a])
        unit = min(units[area], key=lambda u: (u["count"] + 1) / u["base"])
        unit["count"] += 1
        done[area] += unit["hours"]
        last = (area, unit)
    if last and sum(done.values()) - sum(targets[a] for a in units) > last[1]["hours"] / 2:
        last[1]["count"] -= 1
    for area, area_units in units.items():
        mixes[area] = {}
        for u in area_units:
            for t in u["types"]:
                if u["count"]:
                    mixes[area].setdefault(t, {})[u["sid"]] = u["count"]
    return mixes


def _demand(mixes: dict[str, dict[str, dict[str, int]]], spans_of=None) -> list[dict]:
    rules = []
    for area, area_mixes in mixes.items():
        for day_type in DAY_TYPES:
            for a, b, c in _windows(area_mixes[day_type], spans_of) if day_type in area_mixes else []:
                rules.append({
                    "areaId": area, "days": DAY_TYPES[day_type], "date": None,
                    "from": hhmm(a), "to": hhmm(b), "min": c,
                    "max": c if area in MAX_IS_MIN else None,
                })
    return rules


def _restriction(pid: str, sid: str | None, category: str | None, weekday: int, kind: str,
                 valid_from: str | None = None, valid_to: str | None = None) -> dict:
    return {"personId": pid, "shiftId": sid, "category": category, "weekday": weekday, "kind": kind,
            "validFrom": valid_from, "validTo": valid_to}


def _restrictions(people: list[dict], karenz: set[str], shifts: dict[str, tuple], mix: dict,
                  rng: random.Random) -> list[dict]:
    result = []
    for p in people:
        if p["id"] in karenz or rng.random() > mix["share"]:
            continue
        # Every-day NEVER only on shifts of scaled areas, and never on all shifts of an area.
        candidates = [s[0] for s in shifts.values() if s[1] in p["areaIds"]]
        seen = set()
        for _ in range(rng.randint(*mix["count"])):
            sid = rng.choice(candidates)
            weekday = 0 if rng.random() < mix["everyDay"] else rng.randint(1, 7)
            kind = "NEVER" if rng.random() < mix["never"] else "ON_REQUEST"
            area = shifts[sid][1]
            if kind == "NEVER" and weekday == 0:
                area_shifts = [s[0] for s in shifts.values() if s[1] == area]
                blocked = {s for s, w, k in seen if w == 0 and k == "NEVER"} | {sid}
                if area not in SCALED_AREAS or all(s in blocked for s in area_shifts):
                    continue
            if any(s == sid for s, _, _ in seen):  # one restriction per person and shift
                continue
            seen.add((sid, weekday, kind))
            result.append(_restriction(p["id"], sid, None, weekday, kind))
    return result


def _category_restrictions(people: list[dict], karenz: set[str], shifts: dict[str, tuple], days: list[date],
                           mix: dict, existing: list[dict], rng: random.Random) -> list[dict]:
    """A few people never on nights, some weekday restrictions per category and a few restrictions that hold
    only for part of the month. Every scaled area of a person keeps a shift without every-day NEVER."""
    staff = [p for p in people if p["id"] not in karenz]
    result: list[dict] = []

    def keeps_areas(p: dict, extra: dict) -> bool:
        rules = [r for r in existing + result + [extra] if r["personId"] == p["id"] and r["kind"] == "NEVER"
                 and r["weekday"] == 0 and r["validFrom"] is None and r["validTo"] is None]
        return all(any(not any(r["shiftId"] == s[0] or r["category"] == s[6] for r in rules)
                       for s in shifts.values() if s[1] == a)
                   for a in p["areaIds"] if a in SCALED_AREAS)

    few = max(1, round(len(people) / 50))
    night_staff = [p for p in staff if {"AN", "DR"} & set(p["areaIds"]) and "LF" not in p["areaIds"]]
    for p in rng.sample(night_staff, min(few, len(night_staff))):
        r = _restriction(p["id"], None, "NIGHT", 0, "NEVER")
        if keeps_areas(p, r):
            result.append(r)
    used = {(r["personId"], r["category"]) for r in result}
    for p in rng.sample(staff, round(len(people) * mix["category"])):
        category = rng.choice(sorted({s[6] for s in shifts.values() if s[1] in p["areaIds"]}))
        if (p["id"], category) not in used:
            used.add((p["id"], category))
            result.append(_restriction(p["id"], None, category, rng.randint(1, 7),
                                       rng.choice(["NEVER", "ON_REQUEST"])))
    for k, p in enumerate(rng.sample(staff, few)):
        start = rng.randint(7, 13)
        valid_from, valid_to = days[start].isoformat(), days[start + rng.randint(4, 9)].isoformat()
        if k % 3 == 1:
            sid = rng.choice([s[0] for s in shifts.values() if s[1] in p["areaIds"] and s[1] in SCALED_AREAS])
            result.append(_restriction(p["id"], sid, None, 0, "NEVER", valid_from, valid_to))
        else:
            category, kind = ("NIGHT", "NEVER") if k % 3 == 0 else ("EARLY", "ON_REQUEST")
            result.append(_restriction(p["id"], None, category, 0, kind, valid_from, valid_to))
    return result


def _wishes_and_fixed(people, days, absences, karenz, shifts, allowed, rng):
    absent = {(a["personId"], a["date"]) for a in absences}
    wishes, fixed = [], []
    used: set[tuple[str, str]] = set()
    free_people = [p for p in people if p["id"] not in karenz]
    for p in free_people:
        if rng.random() > 0.6:
            continue
        own = [s[0] for s in shifts.values() if s[1] in p["areaIds"]]
        employed = [d for d in days if _employed(p, d)]
        for d in sorted(rng.sample(employed, min(len(employed), rng.randint(1, 6)))):
            key = (p["id"], d.isoformat())
            if key in absent or key in used:
                continue
            kind = rng.choices(["OFF", "DUTY", "SHIFT", "NOT_SHIFT"], weights=[60, 10, 20, 10])[0]
            sid = None
            if kind in ("SHIFT", "NOT_SHIFT"):
                options = [s for s in own if kind == "NOT_SHIFT" or allowed(p["id"], s, d)]
                if options:
                    sid = rng.choice(options)
                else:
                    kind = "OFF"  # no shift of the person is possible that day
            used.add(key)
            wishes.append({"personId": p["id"], "date": d.isoformat(), "kind": kind, "shiftId": sid})
    # A few fixed duties (scaled areas only, from day 3 on so the previous month cannot clash) and days off.
    late_days = days[2:]
    for i, p in enumerate(rng.sample(free_people, min(len(free_people), max(2, round(len(people) * 0.05))))):
        pool = [d for d in late_days if _employed(p, d)]
        for _ in range(10):
            d = rng.choice(pool)
            key = (p["id"], d.isoformat())
            if key in absent or key in used:
                continue
            if i % 3 == 2:
                fixed.append({"personId": p["id"], "date": d.isoformat(), "shiftId": None})
            else:
                options = [s[0] for s in shifts.values() if s[1] in p["areaIds"] and s[1] in SCALED_AREAS
                           and allowed(p["id"], s[0], d)]
                if not options:
                    continue
                fixed.append({"personId": p["id"], "date": d.isoformat(), "shiftId": rng.choice(options)})
            used.add(key)
            break
    wishes.sort(key=lambda w: (w["personId"], w["date"]))
    fixed.sort(key=lambda f: (f["personId"], f["date"]))
    return wishes, fixed


def _previous_duties(people, first_day, karenz, shifts, allowed, nights, rng):
    """Last 7 days of the previous month. The night duties that reach into the next morning are staffed
    as in the month itself (nights: shift id -> count); everybody else works blocks of 2-4 duties with
    2-3 days off. Rest between duties is at least 11 h, at most 4 duties in a row, forward rotation.
    People who join during the month have no duties before it."""
    days = [first_day - timedelta(days=k) for k in range(7, 0, -1)]
    spans = {sid: interval(s[4], s[5]) for sid, s in shifts.items()}
    staff = [p for p in people if p["id"] not in karenz and _employed(p, days[-1])]
    state = {p["id"]: {"end": None, "start": None, "run": 0} for p in staff}
    pattern = {}
    for p in staff:
        cycle = []
        while len(cycle) < 14:
            cycle += [True] * rng.randint(2, 4) + [False] * rng.randint(2, 3)
        offset = rng.randrange(7)
        pattern[p["id"]] = cycle[offset:offset + 7]

    def fits(pid: str, sid: str, i: int) -> bool:
        st = state[pid]
        s, _ = spans[sid]
        return (allowed(pid, sid, days[i]) and st["run"] < 4
                and (st["end"] is None or i * DAY + s - st["end"] >= 11 * 60)
                and (st["start"] is None or s >= st["start"]))

    result = []
    for i, d in enumerate(days):
        assigned: dict[str, str] = {}
        for sid, count in nights.items():
            area = shifts[sid][1]
            for _ in range(count):
                options = [p["id"] for p in staff if area in p["areaIds"] and p["id"] not in assigned
                           and fits(p["id"], sid, i)]
                if options:
                    # prefer people who are already on nights, then people the pattern has on duty
                    options.sort(key=lambda pid: (state[pid]["start"] != spans[sid][0],
                                                  not pattern[pid][i], rng.random()))
                    assigned[options[0]] = sid
        for p in staff:
            if p["id"] in assigned or not pattern[p["id"]][i]:
                continue
            options = [s[0] for s in shifts.values() if s[1] in p["areaIds"] and s[1] not in MAX_IS_MIN
                       and spans[s[0]][1] <= DAY and fits(p["id"], s[0], i)]
            if options:
                assigned[p["id"]] = rng.choice(options)
        for p in staff:
            st = state[p["id"]]
            sid = assigned.get(p["id"])
            if sid is None:
                st["start"], st["run"] = None, 0
                continue
            s, e = spans[sid]
            st["end"], st["start"], st["run"] = i * DAY + e, s, st["run"] + 1
            result.append({"personId": p["id"], "date": d.isoformat(), "shiftId": sid})
    result.sort(key=lambda x: (x["personId"], x["date"]))
    return result


def _history(people, month, holidays, karenz, rng):
    """Figures of the HISTORY_MONTHS months before the planning month. Worked hours scatter around the
    monthly target (weekly hours / 5 per working day), some people work a little more on average. The
    balances are built backwards, so that after the last month they equal the person's current balances."""
    holiday_dates = {h["date"] for h in holidays}
    months = [add_months(month, -k) for k in range(HISTORY_MONTHS, 0, -1)]
    workdays = {m: sum(1 for d in month_days(m) if d.weekday() < 5 and d.isoformat() not in holiday_dates)
                for m in months}
    holiday_counts = {m: sum(1 for h in holidays if h["date"][:7] == m) for m in months}
    result = []
    for p in people:
        own = [m for m in months if p["entryDate"] is None or p["entryDate"][:7] <= m]
        bias = rng.uniform(1, 4) if rng.random() < 0.25 else 0.0
        rows = []
        for m in own:
            row = {"personId": p["id"], "month": m, "source": "import"}
            if p["id"] in karenz:
                row.update(nights=0, weekendsWorked=0, holidays=0, unpopular=0, wishes=0, wishesMet=0, hours=0.0)
                surplus = 0.0
            else:
                nights = rng.randint(2, 6) if set(p["areaIds"]) - {"TV", "TS"} else 0
                wishes = rng.randint(0, 6)
                target = p["weeklyHours"] / 5 * workdays[m]
                hours = round(target + bias + rng.uniform(-8, 8), 1)
                row.update(
                    nights=nights,
                    weekendsWorked=rng.randint(1, 4),
                    holidays=rng.randint(0, min(2, holiday_counts[m])),
                    unpopular=0,  # no shift is marked "Fair verteilen"
                    wishes=wishes,
                    wishesMet=rng.randint(max(0, wishes - 2), wishes),
                    hours=hours,
                )
                surplus = hours - target
            rows.append((row, surplus))
        account, rest = p["hoursAccount"], p["compRestBalance"]
        for row, surplus in reversed(rows):
            earned = row["holidays"]
            used = max(earned - rest, 0, rng.randint(0, 2) if row["hours"] else 0)
            if rest - earned + used > 8:
                used = max(earned - rest, 0)
            row.update(hoursAccountAfter=account, compRestBalanceAfter=rest, compRestUsed=used,
                       compRestEarned=earned)
            account = round(account - surplus, 1)
            rest = rest - earned + used
        result += [row for row, _ in rows]
    result.sort(key=lambda h: (h["month"], h["personId"]))
    return result


def _usage(shifts: dict[str, tuple], mixes: dict, month: str, holiday_dates: set[str],
           rng: random.Random) -> dict[str, float]:
    """Share of each shift in its area's duties of the USAGE_MONTHS months before the planning month: the duties
    of the usual mixes there, of which USAGE_RARE go to about half of the area's other shifts instead, a few of
    them often and most rarely; a shift nobody worked has share 0."""
    days = [d for k in range(USAGE_MONTHS, 0, -1) for d in month_days(add_months(month, -k))]
    usage = {}
    for area, area_mixes in mixes.items():
        counts: dict[str, float] = {}
        for d in days:
            kind = _day_type(area, d, holiday_dates)
            for sid, k in (area_mixes.get(kind) or area_mixes["WD"]).items():
                counts[sid] = counts.get(sid, 0) + k
        total = sum(counts.values())
        others = [sid for sid, s in shifts.items() if s[1] == area and sid not in counts]
        used = [sid for sid in others if rng.random() < 0.5]
        weights = {sid: rng.random() ** 3 for sid in used}
        for sid in counts:
            counts[sid] *= 1 - (USAGE_RARE if weights else 0)
        for sid, w in weights.items():
            counts[sid] = total * USAGE_RARE * w / sum(weights.values())
        for sid, s in shifts.items():
            if s[1] == area:
                usage[sid] = round(counts.get(sid, 0) / total, 4)
    return usage


def _duty_history(people: list[dict], shifts: dict[str, tuple], usage: dict[str, float], month: str,
                  rng: random.Random) -> None:
    """Each person employed before the month gets the duties of the USAGE_MONTHS months before it per shift and per
    length in hours ("dutyHistory"), about one duty per 10.5 hours of the weekly hours a week, spread over the areas.
    A person works the shifts of an area as their shares come (BROAD_SHARE of the people) or keeps to a pattern: the
    usual shifts (a share of 5 % or more) of one or two lengths, two or three of them, now and then a rare one."""
    first = month + "-01"
    for p in people:
        if p["entryDate"] is not None and p["entryDate"] >= first:
            continue
        own = {}
        for area in p["areaIds"]:
            ids = [sid for sid, s in shifts.items() if s[1] == area and usage[sid] > 0]
            usual = [sid for sid in ids if usage[sid] >= 0.05]
            if rng.random() < BROAD_SHARE:
                picked = ids
            else:
                by_length: dict[int, float] = {}
                for sid in usual:
                    by_length[_length(shifts[sid])] = by_length.get(_length(shifts[sid]), 0) + usage[sid]
                lengths = rng.choices(list(by_length), weights=list(by_length.values()))
                if len(by_length) > 1 and rng.random() < NARROW_TWO_LENGTHS:
                    lengths = rng.sample(list(by_length), 2)
                fitting = [sid for sid in usual if _length(shifts[sid]) in lengths]
                picked = rng.sample(fitting, min(len(fitting), rng.choice([2, 3])))
                rare = [sid for sid in ids if sid not in usual and _length(shifts[sid]) in lengths]
                if rare and rng.random() < 0.3:
                    picked.append(rng.choice(rare))
            for sid in picked:
                own[sid] = own.get(sid, 0) + usage[sid] / len(p["areaIds"])
        duties = round(USAGE_MONTHS * 4.33 * p["weeklyHours"] / 10.5)
        counts: dict[str, int] = {}
        for sid in rng.choices(list(own), weights=list(own.values()), k=duties):
            counts[sid] = counts.get(sid, 0) + 1
        hours: dict[str, int] = {}
        for sid, n in counts.items():
            key = f"{_length(shifts[sid]) / 60:g}"
            hours[key] = hours.get(key, 0) + n
        p["dutyHistory"] = {"shifts": dict(sorted(counts.items())),
                            "hours": dict(sorted(hours.items(), key=lambda e: float(e[0])))}


def _habits(people: list[dict], shifts: dict[str, tuple], restrictions: list[dict], history: list[dict], month: str,
            rng: random.Random) -> dict[str, float]:
    """The duties behind each person's history months per shift and length ("dutyHistory" with "months"), so that
    the habits of the demo data show and count: nights on the night shifts the person may work, as many as the
    history row says (set to 0 where the person may work none), the other duties on two or three usual shifts of
    the person's areas (all of them for BROAD_SHARE of the people), now and then another one. Shifts the person may
    never work or only on request (on any day) stay out. Returns each shift's share of its area's duties in these
    months ("usage"), without which the rule "Gewohnte Schichten" leaves the shift out."""
    week = [date.fromisoformat(month + "-01") + timedelta(days=k) for k in range(7)]
    blocked: dict[str, list[dict]] = {}
    for r in restrictions:
        if r["kind"] in ("NEVER", "ON_REQUEST"):
            blocked.setdefault(r["personId"], []).append(r)
    worked: dict[str, int] = {}
    rows: dict[str, list[dict]] = {}
    for row in history:
        rows.setdefault(row["personId"], []).append(row)
    for p in people:
        own_rows = [r for r in rows.get(p["id"], []) if r["hours"] > 0]
        if not own_rows:
            continue
        free = [sid for sid, s in shifts.items() if s[1] in p["areaIds"]
                and not any(_applies(r, s, d) for r in blocked.get(p["id"], []) for d in week)]
        nights = [sid for sid in free if shifts[sid][6] == "NIGHT"]
        days = [sid for sid in free if shifts[sid][6] != "NIGHT"]
        if not days and not nights:
            continue
        usual = days if rng.random() < BROAD_SHARE else rng.sample(days, min(len(days), rng.choice([2, 3])))
        others = [sid for sid in days if sid not in usual]
        months: dict[str, dict] = {}
        for row in own_rows:
            n_night = row["nights"] if nights else 0
            counts: dict[str, int] = {}
            for _ in range(n_night):
                sid = rng.choice(nights)
                counts[sid] = counts.get(sid, 0) + 1
            row["nights"] = n_night
            left = row["hours"] * 60 - sum(_length(shifts[sid]) * n for sid, n in counts.items())
            while usual and left > 240:
                sid = rng.choice(others) if others and rng.random() < 0.08 else rng.choice(usual)
                counts[sid] = counts.get(sid, 0) + 1
                left -= _length(shifts[sid])
            hours: dict[str, int] = {}
            for sid, n in counts.items():
                key = f"{_length(shifts[sid]) / 60:g}"
                hours[key] = hours.get(key, 0) + n
            months[row["month"]] = {"shifts": dict(sorted(counts.items())),
                                    "hours": dict(sorted(hours.items(), key=lambda e: float(e[0])))}
        total_s: dict[str, int] = {}
        total_h: dict[str, int] = {}
        for m in months.values():
            for k, n in m["shifts"].items():
                total_s[k] = total_s.get(k, 0) + n
            for k, n in m["hours"].items():
                total_h[k] = total_h.get(k, 0) + n
        p["dutyHistory"] = {"shifts": dict(sorted(total_s.items())),
                            "hours": dict(sorted(total_h.items(), key=lambda e: float(e[0]))),
                            "months": dict(sorted(months.items()))}
        for sid, n in total_s.items():
            worked[sid] = worked.get(sid, 0) + n
    area_total: dict[str, int] = {}
    for sid, n in worked.items():
        area_total[shifts[sid][1]] = area_total.get(shifts[sid][1], 0) + n
    return {sid: round(worked.get(sid, 0) / area_total[s[1]], 4) if area_total.get(s[1]) else 0.0
            for sid, s in shifts.items()}


def _length(shift: tuple) -> int:
    start, end = interval(shift[4], shift[5])
    return end - start


def generate(month: str, seed: int = 1, people: int = 150, areas: list[str] | None = None,
             demand_factor: float = 1.0, profile: str = "standard", habits: bool = False,
             target_ratio: float = TARGET_RATIO) -> dict:
    """Build a synthetic dataset for one planning month."""
    return generate_with_mixes(month, seed, people, areas, demand_factor, profile, habits, target_ratio)[0]


def generate_with_mixes(month: str, seed: int = 1, people: int = 150, areas: list[str] | None = None,
                        demand_factor: float = 1.0, profile: str = "standard", habits: bool = False,
                        target_ratio: float = TARGET_RATIO) -> tuple[dict, dict]:
    """The dataset and the shift mixes behind its demand (area -> WD/WE/HOL -> shift id -> count).

    Profile "standard" has one shift per kind of duty, "large" adds many start time variants and many more
    restrictions; the demand comes from the reference shifts in both. target_ratio is the share of the staff's
    capacity the demand needs."""
    year, _ = parse_month(month)
    if profile not in RESTRICTION_MIX:
        raise ValueError(f"unknown profile {profile}")
    area_ids = [a[0] for a in AREAS if areas is None or a[0] in areas]
    if not area_ids or not any(a in SCALED_AREAS for a in area_ids):
        raise ValueError("at least one of AN, DR, TV is needed")
    days = month_days(month)
    first_history_year = int(add_months(month, -HISTORY_MONTHS)[:4])
    holidays = [h for y in range(first_history_year, year + 1) for h in austrian_holidays(y)]
    shifts = _catalog(profile, area_ids)
    table, spans_of = None, None
    if profile == "usage":
        by_times = {(s[1], s[4], s[5]): s[0] for s in shifts.values()}
        table = {a: {t: {by_times[(a, *times)]: k for times, k in m.items()} for t, m in USUAL_MIXES[a].items()}
                 for a in area_ids}
        spans_of = lambda sid: interval(shifts[sid][4], shifts[sid][5])  # noqa: E731

    staff = _people(people, area_ids, random.Random(f"{seed}-people"))
    _employment(staff, days, random.Random(f"{seed}-employment"))
    absences, karenz = _absences(staff, days, random.Random(f"{seed}-absences"))

    # Size the scaled areas so that the demand is about target_ratio of the staff's capacity. The
    # one-person posts are fixed; the rest is split over the scaled areas like the staff's hours.
    holiday_dates = {h["date"] for h in holidays}
    draft = {"holidays": holidays, "people": staff, "periods": [{"month": month, "absences": absences}]}
    capacity = capacity_hours(draft, month)
    fixed_mixes = _size_mixes([a for a in area_ids if a not in SCALED_AREAS], days, holiday_dates, {}, table,
                              spans_of)
    draft.update(areas=[{"id": a} for a in fixed_mixes], demand=_demand(fixed_mixes, spans_of))
    scaled_total = target_ratio * sum(capacity.values()) - sum(demand_hours(draft, month).values())
    share = {a: 0.0 for a in area_ids if a in SCALED_AREAS}
    for p in staff:
        own = [a for a in p["areaIds"] if a in share]
        for a in own:
            share[a] += capacity[p["id"]] / len(own)
    targets = {a: scaled_total * v / sum(share.values()) for a, v in share.items()}
    mixes = _size_mixes(area_ids, days, holiday_dates, targets, table, spans_of)
    demand = _demand(mixes, spans_of)
    nights = {sid: k for m in mixes.values() for sid, k in m.get("WD", {}).items()
              if (spans_of or _shift_interval)(sid)[1] > DAY}
    if demand_factor != 1.0:
        for r in demand:
            r["min"] = max(1, round(r["min"] * demand_factor))
            if r["max"] is not None:
                r["max"] = max(1, round(r["max"] * demand_factor))

    mix = RESTRICTION_MIX[profile]
    restrictions = _restrictions(staff, karenz, shifts, mix, random.Random(f"{seed}-restrictions"))
    restrictions += _category_restrictions(staff, karenz, shifts, days, mix, restrictions,
                                           random.Random(f"{seed}-categories"))
    restrictions.sort(key=lambda r: r["personId"])
    allowed = _never_check(restrictions, shifts)
    wishes, fixed = _wishes_and_fixed(staff, days, absences, karenz, shifts, allowed,
                                      random.Random(f"{seed}-wishes"))
    previous = _previous_duties(staff, days[0], karenz, shifts, allowed, nights, random.Random(f"{seed}-previous"))
    history = _history(staff, month, holidays, karenz, random.Random(f"{seed}-history"))
    if profile == "usage":
        usage = _usage(shifts, mixes, month, holiday_dates, random.Random(f"{seed}-usage"))
        _duty_history(staff, shifts, usage, month, random.Random(f"{seed}-patterns"))
    elif habits:
        usage = _habits(staff, shifts, restrictions, history, month, random.Random(f"{seed}-habits"))

    dataset = {
        "format": FORMAT,
        "version": VERSION,
        "source": "synthetic",
        "areas": [{"id": a, "name": n, "color": c} for a, n, c in AREAS if a in area_ids],
        "shifts": [{"id": s[0], "areaId": s[1], "code": s[2], "name": s[3], "start": s[4], "end": s[5],
                    "category": s[6], "color": s[7], "unpopular": False,
                    **({"usage": usage[s[0]]} if profile == "usage" or habits else {})}
                   for s in shifts.values()],
        "demand": demand,
        "holidays": holidays,
        "absenceTypes": [{"code": c, "name": n, "reducesTarget": t, "chargesAccount": a, "compensatoryRest": r,
                          "color": col, **({"sick": True} if c == SICK else {})}
                         for c, n, t, a, r, col in ABSENCE_TYPES],
        "people": staff,
        "restrictions": restrictions,
        "history": history,
        "periods": [{"month": month, "absences": absences, "wishes": wishes, "fixed": fixed,
                     "previousDuties": previous}],
    }
    return dataset, mixes


def dumps(dataset: dict) -> str:
    return json.dumps(dataset, ensure_ascii=False, indent=1) + "\n"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Generate a synthetic dataset.")
    parser.add_argument("--month", required=True, help="planning month YYYY-MM")
    parser.add_argument("--seed", type=int, default=1)
    parser.add_argument("--people", type=int, default=150)
    parser.add_argument("--areas", help="comma separated area ids (default: all)")
    parser.add_argument("--demand-factor", type=float, default=1.0,
                        help="multiply all staffing levels, e.g. 3 for an impossible month")
    parser.add_argument("--target-ratio", type=float, default=TARGET_RATIO,
                        help="share of the staff's capacity the demand needs (default: %(default)s; the demo data: "
                             "0.99, so that the hours accounts end the month near 0)")
    parser.add_argument("--profile", choices=sorted(RESTRICTION_MIX), default="standard",
                        help="large: about 250 shift variants and 1,300 restrictions; usage: as large, the demand "
                             "from long shifts and each shift's share of the duties in the history")
    parser.add_argument("--habits", action="store_true",
                        help="the duties of the history months per shift (dutyHistory), as in the demo data")
    parser.add_argument("--out", help="output file (default: stdout)")
    parser.add_argument("--check", action="store_true", help="print the feasibility check to stderr")
    args = parser.parse_args(argv)
    dataset = generate(args.month, args.seed, args.people, args.areas.split(",") if args.areas else None,
                       args.demand_factor, args.profile, args.habits, args.target_ratio)
    text = dumps(dataset)
    if args.out:
        with open(args.out, "w", encoding="utf-8") as f:
            f.write(text)
    else:
        sys.stdout.write(text)
    if args.check:
        print(json.dumps(check_feasibility(dataset, args.month), indent=1), file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
