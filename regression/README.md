# Public regressions

This directory contains redistributable tests independent of the intentionally
private root `tests/` corpus. Security fixtures are synthetic and use temporary
storage; no live services, credentials or private mail are required.

Run the repository tooling regressions from the root.

```sh
python -B -m unittest discover -s regression -v
```

Run the Java validator regressions with `mvn -f validator-desktop/pom.xml verify`.

The release package workflow requires a separate validator comparison. Its
fixtures are authored as PDF objects with pikepdf and read back with libqpdf.
They cover all six profiles, malformed identification, missing catalog and
name-tree links, a missing collection member, a member with unsupported EA-PDF
identification, and a correctly identified child that violates an EA-PDF rule.
The comparison checks the packaged Java validator's PDF/A and EA-PDF verdicts,
targeted findings, and recursive reports against the observed fixture bytes.
The `release-acceptance-evidence` artifact includes the PDFs, observations,
SHA-256 hashes, Java reports, and comparisons under `independent-validator/`.

With the dependencies in `requirements-release-acceptance.lock` installed, run
the comparison regression tests from the checkout root.

```sh
python -B scripts/tests/test_release_validator.py -v
```

For independent conversion acceptance, install `regression/quality/requirements.txt`, run
`python -B -m unittest discover -s regression/quality -v`, then use
`scripts/check_conversion_quality.py` with built creator/validator JARs and a new
`--output /tmp/eapdf-acceptance` directory. See [corpus scope](quality/README.md).
The eight oracle tests deliberately remove recipients, body text, attachments,
original source bytes and pages, alter source hashes and damage rendering.

The local `scripts/quality_release_gate.py` also requires installed viewer/npm
and browser dependencies, conversion oracle dependencies and WebDriver. It fails
if any required browser, Python, Java build or conversion check fails. GitHub
runs these as separate jobs so their failures remain distinguishable.
