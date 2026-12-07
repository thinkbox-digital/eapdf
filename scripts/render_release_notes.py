#!/usr/bin/env python3
"""Prefix release notes with links to the packages in the release manifest."""

import argparse
from fnmatch import fnmatchcase
from pathlib import Path
from urllib.parse import quote


def render(notes, repository, tag, assets):
    assets = set(assets)
    version = tag.removeprefix("v")
    base = f"https://github.com/{repository}/releases/download/{quote(tag, safe='')}"

    def link(label, filename):
        return f"- [{label}]({base}/{quote(filename)})"

    def section(heading, downloads):
        lines = [f"## {heading}", ""]
        for label, pattern in downloads:
            matches = [name for name in assets if fnmatchcase(name, pattern)]
            if len(matches) != 1:
                raise ValueError(f"Expected one release asset matching {pattern}, found {len(matches)}")
            filename = matches[0]
            assets.remove(filename)
            lines.append(link(label, filename))
        return "\n".join(lines)

    java = section("Java downloads", [
        ("Creator", f"emailtopdfa-{version}-gui.jar"),
        ("Java Validator", f"eapdf-validator-{version}.jar"),
        ("Desktop Viewer", "eapdf-desktop-viewer-full-*.jar"),
    ])
    browser = section("Browser extensions", [
        ("Chromium", "eapdf-viewer-*-chromium.zip"),
        ("Firefox", "eapdf-viewer-*-firefox.zip"),
    ])
    labels = {
        f"emailtopdfa-{version}.jar": "Creator command-line JAR",
        f"EA-PDF_User_Manual-{version}.pdf": "User manual (PDF)",
        f"licenses-and-notices-{version}.zip": "Licenses and notices",
        f"PRIVACY-{version}.md": "Privacy notice",
        "SHA256SUMS": "SHA-256 checksums",
    }
    supplementary = "\n".join([
        "<details>",
        "<summary>Supplementary files</summary>",
        "",
        *(link(labels.get(name, name), name) for name in sorted(assets, key=str.casefold)),
        "",
        "</details>",
    ])
    return "\n\n".join((java, browser, supplementary, "## Release notes", notes.strip())) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("notes", type=Path)
    parser.add_argument("repository")
    parser.add_argument("tag")
    parser.add_argument("assets", type=Path, nargs="+")
    args = parser.parse_args()
    print(render(
        args.notes.read_text(encoding="utf-8"), args.repository, args.tag,
        (path.name for path in args.assets),
    ), end="")


if __name__ == "__main__":
    main()
