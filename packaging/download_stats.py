"""Download history for the README (no telemetry: only public GitHub Releases API counters).

    python3 packaging/download_stats.py <gh-pages checkout>      # then commit and push gh-pages

Writes into <checkout>/stats/:
  downloads.jsonl   one snapshot per run, appended (the history; never rewritten)
  latest.json       the newest snapshot, also read by the shields.io badges in the README
  history.svg       plug-in package downloads over time, stable and pre-release (and history-dark.svg)
  by-version.svg    plug-in package downloads per release (and by-version-dark.svg)

<<<<<<< HEAD
Counting: GitHub's per-asset download_count. A plug-in package is a .zip or .tar.gz asset (P2 ZIP, portable offline ZIP,
the discontinued portable DBeaver archives). Checksum files, INSTALL.md and other assets are counted separately and
never as plug-in downloads. A download is not an installation: the same person may download twice, mirrors and CI
=======
Counting: GitHub's per-asset download_count. A plug-in package is a .zip or .tar.gz asset, split into Standard
(sql-ghost-text-<v>.zip; the historical sql-ghost-text-<v>-p2.zip), Portable (sql-ghost-text-<v>-portable.zip) and the
discontinued Linux "portable DBeaver" .tar.gz archives of 3.2.5 Beta 1/2, which stay in the total for continuity.
Checksum files, INSTALL.md and other assets are counted separately and never as plug-in downloads; GitHub's generated
source archives are not release assets and are not counted. A download is not an installation: the same person may download twice, mirrors and CI
>>>>>>> work
count, and installs from the P2 update site (gh-pages) are not counted at all. History exists only from the first
snapshot on; earlier days are not reconstructed. Runs within the same UTC hour replace nothing but are drawn once.
"""
import datetime
import html
import json
import os
import pathlib
import sys
import urllib.request

REPO = os.environ.get("STATS_REPO", "01zhas/dbeaver-sql-autocomplete")
<<<<<<< HEAD
PACKAGE_SUFFIXES = (".zip", ".tar.gz")
=======
>>>>>>> work
THEMES = {  # GitHub Primer colors, so the charts sit next to the README's other images
    "light": {"bg": "#ffffff", "text": "#1f2328", "muted": "#59636e", "grid": "#d0d7de", "all": "#0969da", "stable": "#1a7f37", "pre": "#9a6700"},
    "dark": {"bg": "#0d1117", "text": "#f0f6fc", "muted": "#9198a1", "grid": "#3d444d", "all": "#4493f8", "stable": "#3fb950", "pre": "#d29922"},
}


def fetch_releases():
    releases, page = [], 1
    headers = {"Accept": "application/vnd.github+json", "User-Agent": "download-stats"}
    if os.environ.get("GITHUB_TOKEN"):
        headers["Authorization"] = "Bearer " + os.environ["GITHUB_TOKEN"]
    while True:
        request = urllib.request.Request(f"https://api.github.com/repos/{REPO}/releases?per_page=100&page={page}", headers=headers)
        with urllib.request.urlopen(request, timeout=30) as response:
            batch = json.load(response)
        releases += batch
        if len(batch) < 100:
            return releases
        page += 1


<<<<<<< HEAD
=======
def kind(name):
    if name.endswith("-portable.zip"):
        return "portable"
    if name.endswith(".zip"):
        return "standard"
    if name.endswith(".tar.gz"):
        return "archives"
    return None


>>>>>>> work
def snapshot(releases, now):
    rows = []
    for release in releases:
        if release.get("draft"):
            continue
<<<<<<< HEAD
        packages = sum(a["download_count"] for a in release["assets"] if a["name"].endswith(PACKAGE_SUFFIXES))
        other = sum(a["download_count"] for a in release["assets"] if not a["name"].endswith(PACKAGE_SUFFIXES))
        rows.append({"tag": release["tag_name"], "prerelease": release["prerelease"], "published_at": release["published_at"],
                     "packages": packages, "other_assets": other})
=======
        split = {k: sum(a["download_count"] for a in release["assets"] if kind(a["name"]) == k) for k in ("standard", "portable", "archives")}
        other = sum(a["download_count"] for a in release["assets"] if kind(a["name"]) is None)
        rows.append({"tag": release["tag_name"], "prerelease": release["prerelease"], "published_at": release["published_at"],
                     "packages": sum(split.values()), **split, "other_assets": other})
>>>>>>> work
    stable = sum(r["packages"] for r in rows if not r["prerelease"])
    pre = sum(r["packages"] for r in rows if r["prerelease"])
    return {"ts": now.strftime("%Y-%m-%dT%H:%M:%SZ"), "repo": REPO, "packages_total": stable + pre,
            "packages_stable": stable, "packages_prerelease": pre,
<<<<<<< HEAD
=======
            "packages_standard": sum(r["standard"] for r in rows), "packages_portable": sum(r["portable"] for r in rows),
            "packages_discontinued_archives": sum(r["archives"] for r in rows),
>>>>>>> work
            "other_assets_total": sum(r["other_assets"] for r in rows), "releases": rows}


def history_svg(history, c):
    width, height, left, right, top, bottom = 720, 260, 56, 16, 34, 40
    points = {}
    for snap in history:  # one point per UTC hour, the last snapshot of that hour wins
        points[snap["ts"][:13]] = snap
    snaps = [points[k] for k in sorted(points)]
    first = datetime.datetime.fromisoformat(snaps[0]["ts"].replace("Z", "+00:00"))
    last = datetime.datetime.fromisoformat(snaps[-1]["ts"].replace("Z", "+00:00"))
    span = max((last - first).total_seconds(), 1)
    peak = max(max(s["packages_total"] for s in snaps), 1)
    x = lambda s: left + (width - left - right) * ((datetime.datetime.fromisoformat(s["ts"].replace("Z", "+00:00")) - first).total_seconds() / span if len(snaps) > 1 else 1)
    y = lambda v: top + (height - top - bottom) * (1 - v / peak)
    parts = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}" font-family="-apple-system,Segoe UI,Helvetica,Arial,sans-serif" font-size="12">',
             f'<rect width="100%" height="100%" fill="{c["bg"]}"/>',
             f'<text x="{left}" y="20" font-size="14" font-weight="600" fill="{c["text"]}">Plug-in package downloads (GitHub Releases)</text>']
    for i in range(5):
        value = peak * i / 4
        parts.append(f'<line x1="{left}" x2="{width - right}" y1="{y(value):.1f}" y2="{y(value):.1f}" stroke="{c["grid"]}" stroke-width="1"/>')
        parts.append(f'<text x="{left - 6}" y="{y(value) + 4:.1f}" text-anchor="end" fill="{c["muted"]}">{value:.0f}</text>')
    series = [("packages_total", c["all"], "All"), ("packages_stable", c["stable"], "Stable"), ("packages_prerelease", c["pre"], "Pre-release")]
    for key, color, _ in series:
        coords = " ".join(f"{x(s):.1f},{y(s[key]):.1f}" for s in snaps)
        parts.append(f'<polyline points="{coords}" fill="none" stroke="{color}" stroke-width="2"/>')
        for s in snaps[-1:]:
            parts.append(f'<circle cx="{x(s):.1f}" cy="{y(s[key]):.1f}" r="3" fill="{color}"/>')
    legend_x = width - right - 300
    for i, (key, color, name) in enumerate(series):
        parts.append(f'<rect x="{legend_x + i * 100}" y="10" width="10" height="10" fill="{color}"/>')
        parts.append(f'<text x="{legend_x + i * 100 + 14}" y="19" fill="{c["text"]}">{name} {snaps[-1][key]}</text>')
    note = f"Collected since {snaps[0]['ts'][:10]} · updated {snaps[-1]['ts'].replace('T', ' ')[:16]} UTC"
    if len(snaps) == 1:
        note += " · first snapshot, no earlier history"
    parts.append(f'<text x="{left}" y="{height - 12}" fill="{c["muted"]}">{html.escape(note)}</text>')
    parts.append("</svg>")
    return "\n".join(parts)


def by_version_svg(snap, c):
    rows = sorted(snap["releases"], key=lambda r: r["published_at"], reverse=True)
    bar_h, gap, left, top, width = 16, 6, 150, 34, 720
    height = top + len(rows) * (bar_h + gap) + 30
    peak = max(max((r["packages"] for r in rows), default=0), 1)
    parts = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}" font-family="-apple-system,Segoe UI,Helvetica,Arial,sans-serif" font-size="12">',
             f'<rect width="100%" height="100%" fill="{c["bg"]}"/>',
             f'<text x="16" y="20" font-size="14" font-weight="600" fill="{c["text"]}">Plug-in package downloads by release</text>',
             f'<rect x="{width - 250}" y="10" width="10" height="10" fill="{c["stable"]}"/><text x="{width - 236}" y="19" fill="{c["text"]}">Stable</text>',
             f'<rect x="{width - 170}" y="10" width="10" height="10" fill="{c["pre"]}"/><text x="{width - 156}" y="19" fill="{c["text"]}">Pre-release</text>']
    for i, r in enumerate(rows):
        yy = top + i * (bar_h + gap)
        w = (width - left - 60) * r["packages"] / peak
        color = c["pre"] if r["prerelease"] else c["stable"]
        parts.append(f'<text x="{left - 8}" y="{yy + 12}" text-anchor="end" fill="{c["text"]}">{html.escape(r["tag"])}</text>')
        parts.append(f'<rect x="{left}" y="{yy}" width="{max(w, 1):.1f}" height="{bar_h}" rx="2" fill="{color}"/>')
<<<<<<< HEAD
        parts.append(f'<text x="{left + w + 6:.1f}" y="{yy + 12}" fill="{c["muted"]}">{r["packages"]}</text>')
=======
        detail = f' (portable {r["portable"]})' if r["portable"] else ""
        parts.append(f'<text x="{left + w + 6:.1f}" y="{yy + 12}" fill="{c["muted"]}">{r["packages"]}{detail}</text>')
>>>>>>> work
    parts.append(f'<text x="16" y="{height - 10}" fill="{c["muted"]}">Updated {snap["ts"].replace("T", " ")[:16]} UTC · checksum files and other assets excluded</text>')
    parts.append("</svg>")
    return "\n".join(parts)


def main():
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    out = pathlib.Path(sys.argv[1]) / "stats"
    out.mkdir(parents=True, exist_ok=True)
    snap = snapshot(fetch_releases(), datetime.datetime.now(datetime.timezone.utc))
    with open(out / "downloads.jsonl", "a") as handle:
        handle.write(json.dumps(snap, separators=(",", ":")) + "\n")
    history = [json.loads(line) for line in (out / "downloads.jsonl").read_text().splitlines() if line.strip()]
    (out / "latest.json").write_text(json.dumps(snap, indent=1) + "\n")
    for theme, colors in THEMES.items():
        suffix = "" if theme == "light" else "-dark"
        (out / f"history{suffix}.svg").write_text(history_svg(history, colors) + "\n")
        (out / f"by-version{suffix}.svg").write_text(by_version_svg(snap, colors) + "\n")
<<<<<<< HEAD
    print(f"{snap['ts']}: {snap['packages_total']} plug-in package downloads "
          f"({snap['packages_stable']} stable, {snap['packages_prerelease']} pre-release; {snap['other_assets_total']} other assets)")
=======
    print(f"{snap['ts']}: {snap['packages_total']} plug-in package downloads ({snap['packages_stable']} stable, "
          f"{snap['packages_prerelease']} pre-release; {snap['packages_standard']} standard, {snap['packages_portable']} portable, "
          f"{snap['packages_discontinued_archives']} discontinued archives; {snap['other_assets_total']} other assets)")
>>>>>>> work


if __name__ == "__main__":
    main()
