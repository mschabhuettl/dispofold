#!/usr/bin/env python3
"""Text of the Docker Hub repositories, taken from the operator documentation (docs/betrieb.md).

Docker Hub limits the long description to 25000 characters, so it holds the sections on installing from a registry,
with links to the documentation site instead of relative ones.

Usage: hub-readme.py            prints the text and checks its limits (the CI does this)
       hub-readme.py <namespace> sets it as the description of <namespace>/dispofold-backend and -frontend;
                                 DOCKERHUB_USERNAME and DOCKERHUB_TOKEN from the environment
"""
import json
import os
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SECTIONS = ["Voraussetzungen", "Geheimnisse und Benutzer", "Erstinstallation aus der Registry"]
SHORT = {
    "backend": "Dispofold, Dienstplanung für Leitstellen: Backend (Solver, REST), mit dispofold-frontend.",
    "frontend": "Dispofold, Dienstplanung für Leitstellen: Weboberfläche (nginx), mit dispofold-backend.",
}
HUB = "https://hub.docker.com/v2"
# References that point outside the excerpt, made to stand on their own; each must still be in the text, so that a
# change of docs/betrieb.md is noticed here
REWORD = [
    (".env anlegen wie oben,", ".env anlegen wie unter „Geheimnisse und Benutzer“,"),
    ("`docs/api.md`, Leser-Rolle", "[API]({site}api/), Leser-Rolle"),
]


def site_url():
    m = re.search(r"^site_url:\s*(\S+)", (ROOT / "mkdocs.yml").read_text(encoding="utf-8"), re.M)
    return m.group(1).rstrip("/") + "/"


def page_url(target, site):
    """Address on the documentation site of a link relative to docs/betrieb.md."""
    path, _, anchor = target.partition("#")
    if path:
        path = re.sub(r"(^|/)index\.md$", r"\1", path)
        path = re.sub(r"\.md$", "/", path)
    else:
        path = "betrieb/"
    return site + path + ("#" + anchor if anchor else "")


def section(lines, title):
    """The body of '### <title>' up to the next heading of level 1 to 3 outside a code block."""
    try:
        start = lines.index(f"### {title}") + 1
    except ValueError:
        sys.exit(f"section '{title}' missing in docs/betrieb.md")
    body, fence = [], False
    for line in lines[start:]:
        if line.startswith("```"):
            fence = not fence
        elif not fence and re.match(r"#{1,3} ", line):
            break
        body.append(line)
    return "\n".join(body).rstrip()


def readme():
    lines = (ROOT / "docs" / "betrieb.md").read_text(encoding="utf-8").splitlines()
    site = site_url()
    body = "\n".join(f"## {title}\n{section(lines, title)}\n" for title in SECTIONS)
    for old, new in REWORD:
        if old not in body:
            sys.exit(f"'{old}' no longer in the excerpt of docs/betrieb.md: adjust REWORD in {Path(__file__).name}")
        body = body.replace(old, new.format(site=site))
    body = re.sub(r"\]\((?!https?://)([^)]+)\)", lambda m: f"]({page_url(m.group(1), site)})", body)
    head = (
        "# Dispofold\n\n"
        "Dienstplanung für Leitstellen: ein Solver (Timefold) berechnet den Monatsdienstplan. Diese Images "
        "(`dispofold-backend`, `dispofold-frontend`) laufen zusammen mit PostgreSQL über die `docker-compose.yml` "
        "aus dem Release, für amd64 und arm64.\n\n"
        f"Ganze Dokumentation (Update, Sicherung, Umzug, Protokolle): <{site}betrieb/>\n\n"
    )
    return head + body


def check(text):
    errors = []
    if len(text) > 25000:
        errors.append(f"description has {len(text)} characters, Docker Hub allows 25000")
    for service, short in SHORT.items():
        if len(short) > 100:
            errors.append(f"short description of {service} has {len(short)} characters, Docker Hub allows 100")
    rel = re.findall(r"\]\((?!https?://)[^)]*\)", text)
    if rel:
        errors.append(f"relative links left: {rel}")
    if errors:
        sys.exit("\n".join(errors))


def call(method, url, data, token=None):
    req = urllib.request.Request(url, data=json.dumps(data).encode(), method=method,
                                 headers={"Content-Type": "application/json"})
    if token:
        req.add_header("Authorization", f"Bearer {token}")
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            return json.load(resp)
    except urllib.error.HTTPError as e:
        # the answer of Docker Hub, never the request (it holds the token)
        sys.exit(f"{method} {url}: HTTP {e.code}: {e.read().decode(errors='replace')[:500]}")


def push(namespace, text):
    token = call("POST", f"{HUB}/auth/token", {"identifier": os.environ["DOCKERHUB_USERNAME"],
                                               "secret": os.environ["DOCKERHUB_TOKEN"]})["access_token"]
    for service, short in SHORT.items():
        call("PATCH", f"{HUB}/repositories/{namespace}/dispofold-{service}/",
             {"description": short, "full_description": text}, token)
        print(f"description of {namespace}/dispofold-{service} set")


def main():
    text = readme()
    check(text)
    if len(sys.argv) > 1:
        push(sys.argv[1], text)
    else:
        print(text)
        print(f"({len(text)} characters)", file=sys.stderr)


if __name__ == "__main__":
    main()
