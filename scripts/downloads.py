"""Keeps the history of how often NeuroPad was downloaded from GitHub.

    python3 scripts/downloads.py releases.json stats/ [YYYY-MM-DD]

GitHub counts every download of a release file, but shows only the current number, and starts again
at zero when a file is replaced. This keeps what was counted before, one line per day, and writes a
page and a README badge from it. Run daily by .github/workflows/downloads.yml.

A download is not a user: updating counts again. The app itself sends nothing to anyone.
"""
import csv
import datetime
import json
import pathlib
import sys


def is_app(name):
    """The APK and the installer that contains it; not the checksums."""
    return name.endswith((".apk", ".zip"))


def merge(counts, releases):
    """Newest numbers of every file ever seen. Replaced and deleted files keep their last one."""
    for release in releases:
        for asset in release["assets"]:
            if is_app(asset["name"]):
                counts[str(asset["id"])] = {
                    "version": release["tag_name"], "name": asset["name"], "count": asset["download_count"],
                }
    return counts


def page(rows, counts):
    total = rows[-1][1]

    def since(days):
        first = datetime.date.fromisoformat(rows[-1][0]) - datetime.timedelta(days=days)
        before = [r[1] for r in rows if datetime.date.fromisoformat(r[0]) <= first]
        return str(total - before[-1]) if before else "not known yet"

    versions = {}
    for asset in counts.values():
        apk, installer = versions.get(asset["version"], (0, 0))
        if asset["name"].endswith(".apk"):
            apk += asset["count"]
        else:
            installer += asset["count"]
        versions[asset["version"]] = (apk, installer)
    lines = [
        "# NeuroPad downloads", "",
        f"**{total}** downloads until {rows[-1][0]}.", "",
        "| Last day | Last 7 days | Last 30 days |", "| --- | --- | --- |",
        f"| {since(1)} | {since(7)} | {since(30)} |", "",
        "## By version", "", "| Version | App (APK) | One-click installer |", "| --- | ---: | ---: |",
    ]
    # Newest first; a beta comes after the final version of the same number.
    order = sorted(versions, key=lambda v: ([int(n) for n in v.split("-")[0].lstrip("v").split(".")], "-" not in v), reverse=True)
    lines += [f"| {v} | {versions[v][0]} | {versions[v][1]} |" for v in order]
    lines += ["", "## By day", "", "| Day | New | Total |", "| --- | ---: | ---: |"]
    lines += [f"| {day} | {new} | {all_} |" for day, all_, new in reversed(rows[-60:])]
    lines += ["", "The full history is in [downloads.csv](downloads.csv). Counted by GitHub once a day; updating the app counts again, so this is more than the number of users.", ""]
    return "\n".join(lines)


def main(releases_file, folder, today):
    out = pathlib.Path(folder)
    out.mkdir(parents=True, exist_ok=True)
    state = out / "counts.json"
    counts = merge(json.loads(state.read_text()) if state.exists() else {}, json.loads(pathlib.Path(releases_file).read_text()))
    if not counts:
        sys.exit("No downloads found: releases.json has no APK or installer.")
    total = sum(asset["count"] for asset in counts.values())

    history = out / "downloads.csv"
    rows = []
    if history.exists():
        with history.open(newline="") as f:
            rows = [[r["day"], int(r["total"]), int(r["new"])] for r in csv.DictReader(f)]
    rows = [r for r in rows if r[0] != today]  # a second run on the same day replaces the first
    rows.append([today, total, total - rows[-1][1] if rows else 0])

    with history.open("w", newline="") as f:
        csv.writer(f, lineterminator="\n").writerows([["day", "total", "new"], *rows])
    state.write_text(json.dumps(counts, indent=1, sort_keys=True) + "\n")
    (out / "badge.json").write_text(json.dumps({"schemaVersion": 1, "label": "downloads", "message": f"{total:,}", "color": "2CD5EE"}) + "\n")
    (out / "README.md").write_text(page(rows, counts))
    print(f"{today}: {total} downloads")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2], sys.argv[3] if len(sys.argv) > 3 else datetime.datetime.now(datetime.timezone.utc).date().isoformat())
