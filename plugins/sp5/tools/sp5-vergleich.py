#!/usr/bin/env python3
"""Compares the result of the Dispofold plugin sp5 with sp5_export.py on the same SP5 folder.

    python -X utf8 sp5-vergleich.py --ergebnis dispofold-sp5-ergebnis-2027-01.zip --daten <SP5 folder>
        --sp5-export <sp5-export checkout> [--ausgabe sp5-vergleich.txt]

The ZIP file comes from Dispofold (Einstellungen -> Erweiterungen -> Schichtplaner 5 -> "Ergebnis speichern"): the
plugin's dataset.json, report.csv and warnings.txt and what they were made with (anfrage.json, mapping.json,
korrekturen.json). The script runs sp5_export.py of the checkout with the same options, mapping and corrections
file on the SP5 folder and compares the three files. It prints only an anonymous result: per file identical or not,
and for differences JSON paths with list positions instead of ids, field names of the data format, column names of
the report and counts; no names, codes, ids, dates or values. The same text goes to --ausgabe to send back.
Python 3.10 or later, standard library only. Nothing is written into the SP5 folder.

    python -X utf8 sp5-vergleich.py --ergebnis dispofold-sp5-ergebnis-2027-01.zip --vorschlag [--ausgabe ...]

compares instead what "Zuordnung vorschlagen" proposes for this folder from an empty mapping with the own mapping in
the ZIP file (vorschlag-vergleich.json, made by Dispofold): per section only counts of entries that are the same,
different, missing in the proposal and extra in it; no codes or names. It needs neither the folder nor sp5-export.
"""

import argparse
import csv
import io
import json
import re
import subprocess
import sys
import tempfile
import zipfile
from collections import Counter
from pathlib import Path

# Field names of the dataset format and of the corrections section: printed as they are. Any other object key (an
# id, a code) is printed as its position.
SCHEMA_KEYS = {
    "format", "version", "source", "areas", "id", "name", "color", "shifts", "areaId", "code", "start", "end",
    "category", "unpopular", "people", "firstName", "lastName", "shortName", "externalId", "weeklyHours", "areaIds",
    "hoursAccount", "compRestBalance", "familyRules", "weekdays", "latestEnd", "earliestStart", "noNights", "note",
    "entryDate", "exitDate", "shiftMix", "excludedFrom", "restrictions", "personId", "shiftId", "weekday", "kind",
    "validFrom", "validTo", "demand", "days", "date", "from", "to", "min", "max", "nextDay", "holidays", "absenceTypes",
    "reducesTarget", "compensatoryRest", "creditsHours", "periods", "month", "absences", "typeCode", "wishes",
    "fixed", "previousDuties", "history", "appliedCorrections", "exclude", "categories", "duties", "hours",
    "nightDuties", "weekendDuties", "holidayDuties", "sundays", "freeSundays", "unpopular", "compRestEarned",
    "compRestUsed", "hoursAccountAfter", "compRestBalanceAfter", "wishesMet", "type", "half",
}
WARNING = "Warnung: "
SECTIONS = {"areas": "Bereiche", "shifts": "Schichten", "groups": "Gruppen", "compensatoryRest": "Ersatzruhe"}
BASIS = {"groups": "Gruppen", "families": "Schichtnamen"}
AREA_SOURCE = {"groups": "Gruppen", "history": "Historie", "reserve": "Historie, Gruppen als Reserve"}


def run_python(checkout: Path, data: Path, work: Path, request: dict, name: str = "python",
               args: list | None = None) -> tuple[int, str]:
    out = work / name
    out.mkdir()
    cmd = [sys.executable, "-X", "utf8", str(checkout / "sp5_export.py"), "--data", str(data),
           *(args or request["args"]), "--mapping", str(work / "mapping.json"), "--out", str(out / "dataset.json"),
           "--report", str(out / "report.csv")]
    if request.get("corrections"):
        cmd += ["--corrections", str(work / request["corrections"])]
    proc = subprocess.run(cmd, cwd=checkout, capture_output=True)
    # lines as Dispofold writes them: split at \n only (a warning may hold other line separators), the \r\n of a
    # Windows pipe taken as \n
    stderr = proc.stderr.decode("utf-8", "replace").replace("\r\n", "\n")
    warnings = "".join(line[len(WARNING):] + "\n" for line in lines(stderr) if line.startswith(WARNING))
    (out / "warnings.txt").write_text(warnings, encoding="utf-8", newline="")
    return proc.returncode, stderr


def lines(text: str) -> list[str]:
    return text.split("\n")[:-1] if text.endswith("\n") else text.split("\n") if text else []


def key_name(key: str, keys: list) -> str:
    return key if key in SCHEMA_KEYS else f"#{keys.index(key)}"


def json_diff(a, b, path: str, found: list) -> None:
    if type(a) is not type(b):
        found.append(f"{path}: Typ verschieden")
    elif isinstance(a, dict):
        keys = sorted(set(a) | set(b), key=lambda k: (k not in SCHEMA_KEYS, list(a).index(k) if k in a else 10**9))
        if list(a) != list(b) and set(a) == set(b):
            found.append(f"{path}: Reihenfolge der Felder verschieden")
        for k in keys:
            name = f"{path}.{key_name(k, keys)}"
            if k not in a:
                found.append(f"{name}: nur bei sp5_export.py")
            elif k not in b:
                found.append(f"{name}: nur bei Dispofold")
            else:
                json_diff(a[k], b[k], name, found)
    elif isinstance(a, list):
        if len(a) != len(b):
            found.append(f"{path}: {len(b)} Einträge bei sp5_export.py, {len(a)} bei Dispofold")
        for i, (x, y) in enumerate(zip(a, b)):
            json_diff(x, y, f"{path}[{i}]", found)
    elif a != b:
        found.append(f"{path}: Wert verschieden")


def compare_dataset(java: bytes, python: bytes, lines: list) -> bool:
    if java == python:
        lines.append("dataset.json: identisch")
        return True
    lines.append("dataset.json: VERSCHIEDEN")
    try:
        a, b = json.loads(java), json.loads(python)
    except ValueError:
        lines.append("  eine der Dateien ist kein JSON")
        return False
    found: list = []
    json_diff(a, b, "$", found)
    if not found:
        lines.append("  gleicher Inhalt, nur die Schreibweise unterscheidet sich (Zahlen, Leerzeichen)")
    # per section and kind of difference, then the first paths
    sections = Counter(f.split(":")[0].split("[")[0].split(".")[1] if "." in f else "$" for f in found)
    for section, n in sorted(sections.items()):
        lines.append(f"  {section}: {n} Unterschiede")
    for f in found[:50]:
        lines.append(f"  {f}")
    if len(found) > 50:
        lines.append(f"  ... und {len(found) - 50} weitere")
    return False


def compare_report(java: bytes, python: bytes, lines: list) -> bool:
    if java == python:
        lines.append("report.csv: identisch")
        return True
    lines.append("report.csv: VERSCHIEDEN")
    ra = list(csv.reader(io.StringIO(java.decode("utf-8", "replace")), delimiter=";"))
    rb = list(csv.reader(io.StringIO(python.decode("utf-8", "replace")), delimiter=";"))
    header = rb[0] if rb else []
    lines.append(f"  Zeilen: {len(rb)} bei sp5_export.py, {len(ra)} bei Dispofold")
    checks = Counter()
    columns = Counter()
    for i, (x, y) in enumerate(zip(ra, rb)):
        if x != y:
            checks[y[0] if y and y[0].isidentifier() else "?"] += 1
            for j in range(max(len(x), len(y))):
                if (x[j] if j < len(x) else None) != (y[j] if j < len(y) else None):
                    columns[header[j] if j < len(header) else f"Spalte {j + 1}"] += 1
    for name, n in sorted(checks.items()):
        lines.append(f"  pruefung {name}: {n} Zeilen verschieden")
    for name, n in sorted(columns.items()):
        lines.append(f"  Spalte {name}: {n} Werte verschieden")
    if not checks and len(ra) == len(rb):
        lines.append("  gleicher Inhalt, nur die Schreibweise unterscheidet sich")
    return False


def compare_warnings(java: bytes, python: bytes, out: list) -> bool:
    if java == python:
        out.append("warnings.txt: identisch")
        return True
    out.append("warnings.txt: VERSCHIEDEN")
    a, b = lines(java.decode("utf-8", "replace")), lines(python.decode("utf-8", "replace"))
    out.append(f"  Warnungen: {len(b)} bei sp5_export.py, {len(a)} bei Dispofold")
    only_b = [i for i, w in enumerate(b) if w not in a]
    only_a = [i for i, w in enumerate(a) if w not in b]
    out.append(f"  nur bei sp5_export.py: {len(only_b)} (Positionen {only_b[:20]})")
    out.append(f"  nur bei Dispofold: {len(only_a)} (Positionen {only_a[:20]})")
    if not only_a and not only_b:
        out.append("  dieselben Warnungen in anderer Reihenfolge")
    return False


def proposal(args) -> int:
    with zipfile.ZipFile(args.ergebnis) as z:
        if "vorschlag-vergleich.json" not in z.namelist():
            print("Fehler: die ZIP-Datei hat keine vorschlag-vergleich.json (Dispofold 0.22.0 oder neuer)",
                  file=sys.stderr)
            return 2
        counts = json.loads(z.read("vorschlag-vergleich.json").decode("utf-8"))
    lines = ["Vorschlag der Zuordnung (aus leerer Zuordnung) gegen die eigene Zuordnung"]
    # since 0.24.0: the basis the proposals took for this folder, and the counts with the other one
    for part in [counts] + ([counts["other"]] if isinstance(counts.get("other"), dict) else []):
        if "basis" in part:
            lines.append(f"Bereiche aus {BASIS.get(part['basis'], part['basis'])}"
                         + (" (vorgeschlagen)" if part is counts else " (zum Vergleich)") + ":")
        for key, label in SECTIONS.items():
            c = part.get(key, {})
            lines.append(f"{label}: {c.get('matched', 0)} gleich, {c.get('different', 0)} verschieden, "
                         f"{c.get('missing', 0)} fehlen im Vorschlag, {c.get('extra', 0)} zusätzlich im Vorschlag")
    text = "\n".join(lines) + "\n"
    print(text, end="")
    Path(args.ausgabe).write_text(text, encoding="utf-8")
    print(f"gespeichert: {args.ausgabe}")
    return 0


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description="Ergebnis der Erweiterung sp5 mit sp5_export.py vergleichen "
                                            "(anonymes Ergebnis).")
    p.add_argument("--ergebnis", required=True, help="ZIP-Datei aus Dispofold („Ergebnis speichern“)")
    p.add_argument("--daten", help="Datenordner von Schichtplaner 5 (wird nur gelesen)")
    p.add_argument("--sp5-export", help="Ordner mit sp5-export (sp5_export.py)")
    p.add_argument("--vorschlag", action="store_true",
                   help="statt des Vergleichs: Vorschlag aus dem Ordner gegen die eigene Zuordnung (nur Zahlen)")
    p.add_argument("--ausgabe", default="sp5-vergleich.txt", help="Textdatei mit dem Ergebnis zum Zurückschicken")
    args = p.parse_args(argv)
    if args.vorschlag:
        return proposal(args)
    if not args.daten or not args.sp5_export:
        p.error("--daten und --sp5-export fehlen (oder --vorschlag)")
    checkout = Path(args.sp5_export).resolve()
    if not (checkout / "sp5_export.py").is_file():
        print(f"Fehler: {checkout} enthält kein sp5_export.py", file=sys.stderr)
        return 2
    lines = ["Vergleich Dispofold (Erweiterung sp5) mit sp5_export.py"]
    commit = subprocess.run(["git", "-C", str(checkout), "rev-parse", "HEAD"], capture_output=True, text=True)
    lines.append(f"sp5-export: {commit.stdout.strip() if commit.returncode == 0 else 'Commit unbekannt'}, "
                 f"Python {sys.version.split()[0]}")
    with tempfile.TemporaryDirectory() as tmp:
        work = Path(tmp)
        with zipfile.ZipFile(args.ergebnis) as z:
            for name in ("dataset.json", "report.csv", "warnings.txt", "anfrage.json", "mapping.json",
                         "korrekturen.json"):
                if name in z.namelist():
                    (work / name).write_bytes(z.read(name))
        request = json.loads((work / "anfrage.json").read_text(encoding="utf-8"))
        lines.append(f"Optionen: {' '.join(a for a in request['args'] if a.startswith('--'))}; Korrekturdatei: "
                     f"{'ja' if request.get('corrections') else 'nein'}")
        if request.get("nightsFair") is False:
            # Dispofold marks night shifts only when chosen; sp5_export.py marks them when a shift rule has no
            # "unpopular". The same result: every such rule with "unpopular": false for the Python run.
            mapping = json.loads((work / "mapping.json").read_text(encoding="utf-8"))
            for rule in mapping.get("shifts", []):
                if isinstance(rule, dict):
                    rule.setdefault("unpopular", False)
            (work / "mapping.json").write_text(json.dumps(mapping, ensure_ascii=False), encoding="utf-8")
            lines.append("Nachtschichten nicht automatisch fair verteilt: für sp5_export.py hat jede Schichtregel ohne "
                         "Angabe „unpopular: false“")
        mapping_file = work / "mapping.json"
        mapping = json.loads(mapping_file.read_text(encoding="utf-8")) if mapping_file.exists() else {}
        if mapping.get("volunteerGroups"):
            # since 0.64.0 (Dispofold only): groups of volunteers mark their members; sp5_export.py does not know the
            # list nor the field, so both are taken out for the comparison
            raw = (work / "dataset.json").read_bytes()
            field = rb'\n   "volunteer": true,(?=\n)'
            people = len(re.findall(field, raw))
            (work / "dataset.json").write_bytes(re.sub(field, b"", raw))
            del mapping["volunteerGroups"]
            (work / "mapping.json").write_text(json.dumps(mapping, ensure_ascii=False), encoding="utf-8")
            lines.append(f"Freiwillige: {people} Personen aus den Gruppen der Freiwilligen; für den Vergleich aus dem "
                         "Ergebnis von Dispofold und der Zuordnung entfernt")
        if request.get("areaSource", "groups") != "groups":
            # since 0.25.0: areas from history (Dispofold only); sp5_export.py computes the areas from the groups, so
            # people's areas and restrictions differ by design. The counts say what Dispofold did.
            counts = request.get("areaCounts") or {}
            lines.append(f"Bereiche einer Person aus: {AREA_SOURCE.get(request['areaSource'], request['areaSource'])} "
                         f"(ab {request.get('historyAreaDuties')} Diensten); sp5_export.py kennt nur Gruppen, "
                         "Unterschiede bei Bereichen und Einschränkungen sind deshalb zu erwarten")
            lines.append(f"Bereiche: {counts.get('fromGroups', 0)} mit einer Gruppe als Quelle (auch wenn die Historie "
                         f"sie ebenso gibt), {counts.get('fromHistory', 0)} aus der Historie, davon unabhängig "
                         f"{counts.get('reserve', 0)} aus Gruppen als Reserve und {counts.get('droppedGroupAreas', 0)} "
                         f"aus Gruppen weggelassen; {counts.get('peopleWithoutHistory', 0)} Personen ohne Bereich aus "
                         "der Historie")
        if isinstance(request.get("restrictionCounts"), dict):
            # since 0.26.0: the restrictions as rows and as the pages of Dispofold show them (numbers only)
            rc = request["restrictionCounts"]
            lines.append(f"Einschränkungen: {rc.get('rows', 0)} Zeilen; auf den Seiten {rc.get('statesOnRequest', 0)} Bereiche "
                         f"„nur von Hand“, {rc.get('statesNever', 0)} „nie“ und {rc.get('exceptions', 0)} Ausnahmen in "
                         f"{rc.get('lines', 0)} Zeilen")
        if request.get("timeSpanAbsences"):
            # since 0.57.0 (Dispofold only): an absence with a time span in the months is no absence; sp5_export.py
            # takes it as a whole-day absence (and its first entry of a day wins), so absences and warnings differ
            lines.append(f"Abwesenheiten mit Zeitspanne: {request['timeSpanAbsences']} Einträge nicht als Abwesenheit "
                         "übernommen (nur Dispofold); Unterschiede bei den Abwesenheiten der Monate und bei den "
                         "Warnungen sind deshalb zu erwarten")
        history_demand = (request["args"][request["args"].index("--demand") + 1]
                          if "--demand" in request["args"] else "history") == "history"
        if history_demand and (request.get("wholeMinimum") or request.get("nightMinima")):
            # Dispofold only: the minimum of the demand from the history per post (only where duties covered it as a
            # whole on half of the days), and the windows after midnight on the day after ("nextDay", the dataset has
            # version 4 then); sp5_export.py takes the median of each segment on its own, all windows of a night
            # starting before midnight
            used = [name for key, name in (("wholeMinimum", "ganz abgedeckt"), ("nightMinima", "Nachtfenster"))
                    if request.get(key)]
            lines.append(f"Mindestbedarf aus der Historie je Dienstplatz ({', '.join(used)}): nur Dispofold; "
                         "sp5_export.py nimmt den Median je Abschnitt, Unterschiede beim Bedarf und bei der Version des "
                         "Datensatzes (4 mit Fenstern am Folgetag) sind deshalb zu erwarten")
        if request.get("corrections"):
            # since 0.80.0 (Dispofold only): a demand rule for the day after ("nextDay") in the corrections file;
            # sp5_export.py does not know the field and skips the demand of the whole area, Dispofold takes it
            areas = {a["id"] for a in json.loads((work / "dataset.json").read_text(encoding="utf-8"))["areas"]}
            corrected = json.loads((work / request["corrections"]).read_text(encoding="utf-8")).get("demand") or {}
            after = sum(1 for area, rules in corrected.items() if area in areas and any("nextDay" in r for r in rules))
            if after:
                lines.append(f"Korrekturdatei mit Fenstern am Folgetag („nextDay“): {after} "
                             f"{'Bereich' if after == 1 else 'Bereiche'}; sp5_export.py kennt das Feld nicht und "
                             "überspringt dort den ganzen Bedarf der Korrekturdatei („Regel mit unbekanntem "
                             "Schlüssel“), Dispofold übernimmt ihn. Unterschiede beim Bedarf, bei den übernommenen "
                             "Korrekturen, bei der Version des Datensatzes (4 mit Fenstern am Folgetag), im Bericht und "
                             "bei den Warnungen sind deshalb zu erwarten")
        code, stderr = run_python(checkout, Path(args.daten).resolve(), work, request)
        if code != 0:
            lines.append(f"sp5_export.py endete mit Fehler (Code {code}); kein Vergleich möglich")
            same = False
        else:
            py = work / "python"
            recent_ok = True
            new_areas, months = request.get("newAreas") or [], request.get("newAreaMonths")

            def last(one: str, many: str, plural: str = "Monaten") -> str:
                # "im letzten Monat", "in den letzten 3 Monaten"
                return f"{one} letzten Monat" if months == 1 else f"{many} letzten {months} {plural}"

            if new_areas and request.get("newAreaDemand"):
                # since 0.32.0 (Dispofold only): an area for which only the last months of the history give a minimum
                # demand takes the demand of those months; the same on the Python result: those areas' rules from a
                # run of sp5_export.py over those months, each in the place of its first rule (at the end if none)
                recent_args = list(request["args"])
                recent_args[recent_args.index("--history-months") + 1] = str(months)
                recent_code, _ = run_python(checkout, Path(args.daten).resolve(), work, request, "python-recent",
                                            recent_args)
                recent_ok = recent_code == 0
                if recent_ok:
                    dataset = json.loads((py / "dataset.json").read_text(encoding="utf-8"))
                    recent = json.loads((work / "python-recent" / "dataset.json").read_text(encoding="utf-8"))
                    for area in new_areas:
                        rules = dataset["demand"]
                        at = next((i for i, r in enumerate(rules) if r["areaId"] == area), len(rules))
                        dataset["demand"] = (rules[:at] + [r for r in recent["demand"] if r["areaId"] == area]
                                             + [r for r in rules[at:] if r["areaId"] != area])
                    (py / "dataset.json").write_text(json.dumps(dataset, ensure_ascii=False, indent=1) + "\n",
                                                     encoding="utf-8")
                    # the line of the peaks per day type of such an area names the months its demand is from
                    recent_lines = (work / "python-recent" / "warnings.txt").read_text(encoding="utf-8").split("\n")
                    warning_lines = (py / "warnings.txt").read_text(encoding="utf-8").split("\n")
                    for area in new_areas:
                        start = f"Bedarf im Bereich {area}, Spitze je Tagestyp"
                        taken = next((x for x in recent_lines if x.startswith(start)), None)
                        if taken is not None:
                            warning_lines = [taken if x.startswith(start) else x for x in warning_lines]
                    (py / "warnings.txt").write_text("\n".join(warning_lines), encoding="utf-8", newline="")
                    lines.append(f"Bedarf neuer Bereiche aus {last('dem', 'den')}: {len(new_areas)} "
                                 f"{'Bereich' if len(new_areas) == 1 else 'Bereiche'}; für den Vergleich ist im "
                                 "Ergebnis von sp5_export.py ihr Bedarf aus einem Lauf mit --history-months "
                                 f"{months} genommen")
                else:
                    lines.append(f"sp5_export.py über {last('den', 'die', 'Monate')} endete mit Fehler (Code "
                                 f"{recent_code}); kein Vergleich des Bedarfs neuer Bereiche möglich")
            elif new_areas:
                lines.append(f"Neue Bereiche (Mindestbedarf nur {last('im', 'in den')}): {len(new_areas)} "
                             f"{'Bereich' if len(new_areas) == 1 else 'Bereiche'}; ihr Bedarf kommt wie bei "
                             "sp5_export.py aus der ganzen Historie")
            demand = request["args"][request["args"].index("--demand") + 1] if "--demand" in request["args"] else "history"
            if request.get("demandMax", "p90") == "min" and demand == "history":
                # since 0.29.0 (Dispofold only): every maximum of the demand from the history at its minimum; the same
                # change on the Python result, as json.dump writes it
                dataset = json.loads((py / "dataset.json").read_text(encoding="utf-8"))
                for rule in dataset.get("demand", []):
                    rule["max"] = rule["min"]
                (py / "dataset.json").write_text(json.dumps(dataset, ensure_ascii=False, indent=1) + "\n",
                                                 encoding="utf-8")
                lines.append("Höchstbesetzung aus der Historie: wie Minimum; für den Vergleich ist im Ergebnis von "
                             "sp5_export.py jedes Maximum des Bedarfs auf das Minimum gesetzt")
            if request.get("shiftUsage"):
                # since 0.30.0 (Dispofold only): each shift's share of its area's duties in the history months, the
                # last field of a shift; taken out of the result of Dispofold as text, so every other byte is compared
                raw = (work / "dataset.json").read_bytes()
                shares = re.findall(rb',\n   "usage": ([-0-9.eE+]+)(?=\n  \})', raw)
                (work / "dataset.json").write_bytes(re.sub(rb',\n   "usage": [-0-9.eE+]+(?=\n  \})', b"", raw))
                lines.append(f"Häufigkeit der Schichten in der Historie: {len(shares)} Schichten mit Anteil, "
                             f"{sum(1 for x in shares if float(x) == 0)} davon ohne Dienst; für den Vergleich aus dem "
                             "Ergebnis von Dispofold entfernt")
            if request.get("dutyHistory"):
                # since 0.31.0 (Dispofold only): each person's duties per shift and length in the history months,
                # since 0.35.0 per month too, the last field of a person; taken out as text as well
                raw = (work / "dataset.json").read_bytes()
                field = rb',\n   "dutyHistory": \{(?:\n    [^\n]*)*\n   \}(?=\n  \})'
                people = len(re.findall(field, raw))
                (work / "dataset.json").write_bytes(re.sub(field, b"", raw))
                lines.append(f"Dienste der Personen in der Historie: {people} Personen mit Diensten je Schicht und "
                             "Länge; für den Vergleich aus dem Ergebnis von Dispofold entfernt")
            same = all([
                compare_dataset((work / "dataset.json").read_bytes(), (py / "dataset.json").read_bytes(), lines),
                compare_report((work / "report.csv").read_bytes(), (py / "report.csv").read_bytes(), lines),
                compare_warnings((work / "warnings.txt").read_bytes(), (py / "warnings.txt").read_bytes(), lines)])
            same = same and recent_ok
    lines.append("ERGEBNIS: alles identisch" if same else "ERGEBNIS: Unterschiede gefunden")
    text = "\n".join(lines) + "\n"
    print(text, end="")
    Path(args.ausgabe).write_text(text, encoding="utf-8")
    print(f"gespeichert: {args.ausgabe}")
    return 0 if same else 1


if __name__ == "__main__":
    sys.exit(main())
