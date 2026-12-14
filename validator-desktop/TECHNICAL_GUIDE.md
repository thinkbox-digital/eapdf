# Validator technical guide

## Current state

A file can now receive **PASS** when the required checks complete successfully.
Actual violations produce **FAIL**. Required comparisons with unavailable evidence
still produce **INCOMPLETE**. Operational errors, cancellation and timeouts also
produce **INCOMPLETE**, unless a completed check has already proved a violation.
Validation findings include rule decisions and supporting observations.

Checks include PDF/A, selected ISO 32005 structure rules, EA-PDF identification,
XMP types, catalog/profile settings, original and embedded file bytes, source
matching, MIME body and attachment metadata, document parts, structure ownership,
parent-tree correspondence, attachment annotations and collection children.
The existing limits on unsupported original-source formats, ambiguous ownership,
large structure inspections and isolated attachment evidence remain visible.

The validator does not display emails, follow links, or connect to email accounts.

## Collection processing

Collection members are checked by four persistent JVM processes. The coordinator
reads the parent PDF serially, stages at most eight members, and merges child
reports in collection order. Nested collections stay within the assigned worker;
there is no recursive process multiplication. Every PDF/A, ISO 32005 and EA-PDF
check still runs. Worker errors remain incomplete findings, never successful checks.

Workers recycle after 128 child PDFs to release accumulated parser/JIT state.
Each defaults to one quarter of the coordinator heap, bounded between 128 MiB
and the current available-memory share (four workers use their own heaps in addition to
the coordinator). `VALIDATOR_CHILD_HEAP_MIB` overrides the per-worker allowance.
`VALIDATOR_CHILD_PROCESSES=1` selects the serial path for comparisons; the normal
value is `4`. These are environment variables or Java system properties, not
new command-line arguments. Cancellation stops workers and removes staged files.
Progress reports include completed and total collection members.

## Build

From the repository root, using Java 21 and Maven:

```sh
mvn -f validator-desktop/pom.xml verify
```

On Linux, the JAR is written to `/tmp/eapdf-validator-build/eapdf-validator-2.8.0-beta.2.jar`.
Override the build directory with `-Deapdf.build.directory=/tmp/your-build`.
No build files are written to the creator's `target/` directory.
`verify` checks the final shaded JAR's manifest, ZIP CRCs, bundled runtime classes,
resources and Java 21 entry point from a clean directory. Both Maven JAR and Shade
stages explicitly set `Main-Class: eapdf.ValidatorGui`.

To build, verify and atomically replace the distributable:

```sh
python3 scripts/package_validator.py
sha256sum dist/eapdf-validator-2.8.0-beta.2.jar
```

Publish the shaded executable `eapdf-validator-2.8.0-beta.2.jar`.
The packaging command verifies the build before replacing the distributable.

## Run

```sh
java -jar /path/to/eapdf-validator-2.8.0-beta.2.jar
```

The JAR includes its runtime libraries, rules and specification references; only
a Java 21 desktop runtime is needed. On Linux/Crostini it needs the normal graphical
desktop session; a headless session cannot show the Swing window. No Maven cache,
repository checkout, Python or separate veraPDF installation is used at runtime.

The window uses 26-point interface text and opens up to 1,320 pixels tall, depending
on the available screen area.

**Browse** opens the system file dialog and starts validation after you choose a PDF.
You can also enter a path and press **Validate**. Select a row to read its details,
including PDF/A failures. The table includes rule numbers. **Keyword in Rule** filters rule
codes using all entered words. **Esc** clears the filter. Finding and
**Specification** appear side by side.
The **Finding** pane puts **Expected** above **Found** under separate highlighted
headings. Text wraps with the pane and can be selected and copied. Observations
include recorded values, missing fields, comparison values or the reason a check
was inapplicable or could not be completed. Quotation marks distinguish an empty
string from an absent field. The **Specification** pane identifies the cited sections, tables and
printed and PDF page numbers. It renders pages from the bundled EA-PDF
specification, preserving their original tables and surrounding text. Reviewed
summaries are selectable paraphrases. If a page cannot be rendered, the pane
shows its extracted text.
The initial list follows specification order. Identical rule/result/message rows
are grouped. Select a group to see its occurrence count and details;
different results or messages remain separate. Collection details show each
child result and relevant failed or incomplete checks. **Save Report** opens the
system save dialog for the full, ungrouped JSON report. KDE sessions use KDialog
for both actions. **Stop** cancels a run.

The input PDF is read only. A separate Java worker lets Stop end checking without
closing the window. Private scratch prefers disk storage when the system temp
folder uses RAM. Collection children are checked recursively with cycle detection and byte accounting;
fixed child-count, depth and lifetime decoded-byte cutoffs do not terminate checks.

On Linux, workers use the inherited hard open-file allowance. An explicit
`VALIDATOR_MAX_OPEN_FILES` can lower it. Work files/reports default to one eighth
of free working-disk space and aggregate scratch to one quarter. The controller
passes the same allowances to its worker and collection children.
`VALIDATOR_MAX_WORK_FILE_BYTES` and `VALIDATOR_MAX_SCRATCH_BYTES` override these
shares. Regeneration divides its disk allowance among concurrent jobs instead.
The Linux virtual-address allowance includes admitted disk mappings in addition
to the heap and native headroom; mapped file size is not resident RAM usage.
Disk-streamed attachment decoding follows the work-file allowance. Paths that
require an attachment byte array retain a heap-based allowance (one quarter);
XMP defaults to one sixteenth of the heap, subject to Java array capacity.
Explicit stream settings remain available. Exhausted budgets produce incomplete checks, not invented
conformance failures. Real missing source information can still produce failures.

The desktop worker uses two thirds of currently available memory, respecting container
limits. CLI users can set the JVM heap with `-Xmx`; large-file checks may need more
than the JVM's default. The measured 1.28 GB PST PDF/A check used a 16 GiB heap.

CLI reports include `.progress.json` and `.summary.json` sidecars. The complete
report is streamed to disk.

The CLI checks all three destinations before writing and rejects aliases of
the input or unrecognized existing sidecars. Concurrent validations may use
different report names in the same directory. Keep the directory's empty
`.eapdf-validation.lock` file in place so workers can reserve overlapping paths
across processes. The report and sidecars share a `run_id`. A missing or
unreadable input produces a new **INCOMPLETE** report and exit `1` when the
destinations are writable and safe. Automation should use the process exit and
match the run identifier when reading more than one result file.

The desktop keeps finding details on disk and retains
all groups/counts; large detail panes show a stated excerpt. Save writes every
finding. Cancellation produces an incomplete report which can also be saved.
Private working files are removed when checking ends or the displayed report is
closed. Large MIME sources share one disk file instead of retained body arrays.

The veraPDF rule predicates and bundled profiles are unchanged. A source-included
adaptation spills exact visited identities to disk; a bounded glyph cache preserves
PDF/A-1 inventory semantics. See THIRD_PARTY_NOTICES.md. These are local resource
changes, not an upstream release or independent certification.

## Checks for developers

Normal tests run during `package`. To also open the window, validate a real
sample, stop a second run and check temporary-file cleanup on a graphical desktop:

```sh
mvn -f validator-desktop/pom.xml -Deapdf.validator.uiTest=true test
```

On Linux, run the desktop smoke test in a virtual display with
`xvfb-run -a -s '-screen 0 2200x1300x24 -nolisten tcp'` before the Maven command.
The test runner needs access to the local X11 socket. If a restricted shell prevents
Xvfb from binding the socket, run this test command from a shell with local X11
socket access. For concurrent verification runs, set `-Djava.io.tmpdir` to a
different existing private directory for each run so the desktop cleanup check
can observe its own temporary files.

The app bundles veraPDF core 1.31.61, pdf-model 1.31.15, parser 1.31.77 and
validation-model 1.31.250.
Versions and the unchanged rule/profile hashes are checked before use. The
PDF/A library runs directly in Java; no CLI installation is needed.
