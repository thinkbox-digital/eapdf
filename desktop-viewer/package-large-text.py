"""Create the large-text desktop viewer from a packaged viewer JAR."""

from argparse import ArgumentParser
from pathlib import Path
import re
from zipfile import ZipFile


def enlarge_stylesheet(css):
    css = re.sub(
        r"(-fx-font-size:\s*)([0-9.]+)px",
        lambda match: f"{match[1]}{float(match[2]) * 1.65:.2f}px",
        css,
    )
    return re.sub(r"(-fx-font-weight:\s*)bold\b", r"\g<1>normal", css)


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("viewer", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    if args.viewer.resolve() == args.output.resolve():
        parser.error("Choose a separate output path for the large-text JAR.")
    viewer_css = "eapdf/viewer/viewer.css"
    portfolio_css = "eapdf/viewer/portfolio.css"
    with ZipFile(args.viewer) as source:
        viewer = enlarge_stylesheet(source.read(viewer_css).decode("utf-8"))
        portfolio = enlarge_stylesheet(source.read(portfolio_css).decode("utf-8"))
        viewer += """
.viewer-controls .page-field { -fx-pref-width: 78px; }
.viewer-controls .zoom-select { -fx-pref-width: 168px; }
.viewer-breadcrumbs .breadcrumb-part, .viewer-toolbar .viewer-breadcrumbs .breadcrumb-part {
    -fx-pref-height: 38px;
    -fx-max-height: 38px;
}
.archive-hit-list { -fx-fixed-cell-size: 100px; }
.archive-hit-list .message-detail { -fx-max-height: 54px; }
"""
        stylesheets = {viewer_css: viewer.encode("utf-8"), portfolio_css: portfolio.encode("utf-8")}
        with ZipFile(args.output, "w") as destination:
            for entry in source.infolist():
                data = stylesheets[entry.filename] if entry.filename in stylesheets else source.read(entry)
                destination.writestr(entry, data)


if __name__ == "__main__":
    main()
