# Technical guide

[EA-PDF Main 2.7.0-beta.5](https://github.com/thinkbox-digital/eapdf/releases/tag/v2.7.0-beta.5)
includes the Creator, Validator, Desktop Viewer 0.12.0, and Full browser reader 1.18.0.

## From the command line

Download the [Creator CLI JAR](https://github.com/thinkbox-digital/eapdf/releases/download/v2.7.0-beta.5/emailtopdfa-2.7.0-beta.5.jar).

```sh
java -Xmx2g -jar emailtopdfa-2.7.0-beta.5.jar --jobs 2 --out /tmp/eapdf-output message.eml
```

For a collection, add `--archive-profile c --archive-output /tmp/eapdf-output/archive_1c.pdf`.
Use `m`, `mi` or `ci` for the other archive formats. See
[conversion instructions](docs/CONVERSION_OPERATIONS.md), [Gmail setup](docs/GMAIL.md)
and [configuration](config/README.md).

## Reload local readers

In Chromium, choose **Load unpacked** once at the new checkout location.

- Full — `browser-viewer/local-install/full/chromium`

Future builds should refresh these same folders. Use **Reload** on the extension
card and reopen the viewer tab.

## Build and contribute

Use Java 21 and Maven:

```sh
mvn -Deapdf.build.directory=/tmp/eapdf-build verify
```

Reader builds need Node.js; see the [reader guide](browser-viewer/README.md#build).

[Tests](https://github.com/thinkbox-digital/eapdf/actions/workflows/quality.yml) ·
[Contribute](CONTRIBUTING.md) · [Project status](docs/PROJECT_STATUS.md) ·
[Code layout](docs/ARCHITECTURE.md) · [Architecture diagram (PDF)](docs/EA-PDF_Software_Architecture.pdf) · [Report a security problem](SECURITY.md) ·
[Library packages](docs/PACKAGES.md) · [Privacy](docs/site/privacy.md)

## Regenerate local outputs

Maintainers can rebuild local samples with `scripts/eapdf-regenerate sample`.
The `everything` option processes all local inputs. These commands create files
under `out/` and keep logs separately. Read the
[regeneration instructions](docs/CONVERSION_OPERATIONS.md#regenerating-local-outputs)
before running them.

## Release package acceptance

Run the same acceptance check locally with the candidate JARs and viewer ZIPs.
Use Linux with JDK 21, Python 3.12 with `requirements-release-acceptance.lock`,
Xvfb, `xwininfo`, the browser viewer's Node dependencies, and Playwright Chromium.
For Firefox set `FIREFOX_PATH`
and `GECKODRIVER_PATH` if the executables are outside PATH. Place the Creator GUI
JAR alongside the Creator CLI JAR with the same stem followed by `-gui.jar`.

```sh
xvfb-run -a python3 -B scripts/check_release_packages.py \
  --creator "$CREATOR_JAR" --validator "$VALIDATOR_JAR" \
  --viewer "$CHROMIUM_ZIP" --viewer "$FIREFOX_ZIP" \
  --desktop-viewer "$DESKTOP_JAR" --output "$(mktemp -d)/acceptance"
```

Pass each browser or web ZIP with a separate `--viewer` argument. The gate
generates all six profiles from dedicated EML fixtures and checks PDF structure
and payloads. The Java validator must produce the expected EA-PDF and PDF/A
outcomes for each file and collection child. The gate rejects missing and invalid
collection children and opens the same PDFs in the
package readers. It also converts a sample in the Creator GUI, saves a report
from the Validator GUI, and launches the Desktop Viewer with JavaFX from its
JAR. Successful checks write `SHA256SUMS` beside the logs and reports.

For a GitHub release, dispatch **Release package acceptance** on the
`v<VERSION>` tag with **publish** enabled. Its publish job uploads the
verified packages after rechecking their hashes.

Chrome Web Store submission looks up a successful package acceptance run for
the release tag's commit on protected `main` and compares the ZIP's checksum
with that run before submitting it.
The Chrome Store workflow also requires the successful acceptance run ID.
