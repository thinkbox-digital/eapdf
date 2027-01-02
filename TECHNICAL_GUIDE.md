# Technical guide

[EA-PDF Main 2.8.0-beta.4](https://github.com/thinkbox-digital/eapdf/releases/tag/v2.8.0-beta.4)
includes the Creator, Validator, Desktop Viewer 0.15.3, and Full browser reader 1.25.0.

## From the command line

The [command-line guide](https://thinkbox-digital.github.io/eapdf/manual/command-line/)
has download links, commands to convert and validate an email, and the Validator
exit codes. See [conversion operations](docs/CONVERSION_OPERATIONS.md),
[Gmail setup](docs/GMAIL.md), and [configuration](config/README.md) for batch work.

## Reload local readers

In Chromium, choose **Load unpacked** once at the new checkout location.

- Full — `browser-viewer/local-install/full/chromium`

Future builds should refresh these same folders. Use **Reload** on the extension
card and reopen the viewer tab.

## Build and contribute

Use Java 21 and Maven 3.9 or later:

```sh
mvn -Deapdf.build.directory=/tmp/eapdf-build verify
```

On the local Linux workstation, if `mvn` is missing from PATH, use
Java 21 from `/usr/lib/jvm/java-21-openjdk-amd64` and Maven from
`/media/lepore/Work/thinkbox/idea-IU-262.10968.63/plugins/maven-plugin/lib/maven3/bin`.
The Maven 3.9.10 wrapper distribution under `~/.m2/wrapper/dists` can package
all three desktop apps offline after the current dependencies have been cached.
If Maven 3.9.16 cannot resolve its default plugins offline, copy each POM
beside its original and pass the copy to Maven with `-f`. Pin
`maven-resources-plugin` to 3.3.1 and, for the viewer, pin
`maven-surefire-plugin` to 3.6.1. Both versions are in the workstation's
Maven cache. Build to `/tmp` with `-Deapdf.build.directory`. Keep the
original resource files in place because staging file symlinks can cause
Maven to package their targets' path strings.

To build the local large-text JARs, use freshly built standalone JARs for
the same checkout. The Creator and Validator use dedicated entry points.
The viewer packages larger fonts in its desktop stylesheets.

```sh
cp "/tmp/eapdf-build/emailtopdfa-$(cat VERSION)-gui.jar" /tmp/eapdf-desktop-converter-large-text.jar
jar --update --file /tmp/eapdf-desktop-converter-large-text.jar --main-class 'eapdf.EapdfGui$LargeText'
cp "$VALIDATOR_JAR" /tmp/eapdf-validator-large-text.jar
jar --update --file /tmp/eapdf-validator-large-text.jar --main-class 'eapdf.ValidatorGui$LargeText'
python3 desktop-viewer/package-large-text.py "$DESKTOP_JAR" /tmp/eapdf-desktop-viewer-large-text.jar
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

Pull requests and Main pushes that edit only the root `README.md` use the
documentation checks and other required checks without launching browsers.
The Viewer checks still report results on those pull requests. The separate
PR package acceptance job also skips this case. Code changes, uncertain diffs,
manual checks, and tagged releases use the full browser coverage.

The unsigned Chromium suite starts alongside Java. Signed Chromium search
runs after Java creates the signed archive fixtures. The required Chromium
check waits for both Chromium jobs. Their reports are available in the
`viewer-chromium-evidence` and `viewer-chromium-signed-evidence` artifacts.

Run the same acceptance check locally with the candidate JARs and viewer ZIPs.
Use Linux with JDK 21, Python 3.12 with `requirements-release-acceptance.lock`,
Xvfb, `xwininfo`, the browser viewer's Node dependencies, and Playwright Chromium.
For Firefox set `FIREFOX_PATH`
and `GECKODRIVER_PATH` if the executables are outside PATH. Place the Creator GUI
JAR alongside the Creator CLI JAR with the same stem followed by `-gui.jar`.
If a workspace sandbox prevents Xvfb from binding its local display socket,
run the acceptance check on a private Xvfb display outside that sandbox.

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
`v<VERSION>` tag with **publish** enabled. The workflow archives the licenses
and notices from the candidate commit with fixed timestamps. Maven retries
transient HTTP errors against the configured Maven Central mirror.

The publish job uses the packages verified by that run. It can resume an
incomplete draft or refresh draft assets from an earlier build of the same tag.
It uploads the checksum manifest after refreshing the packages, then downloads
and verifies the complete release. Once the replacement is public, it deletes
superseded release entries and assets and keeps their Git tags.

Chrome Web Store submission looks up a successful package acceptance run for
the release tag's commit on protected `main` and compares the ZIP's checksum
with that run before submitting it.
The Chrome Store workflow also requires the successful acceptance run ID.
