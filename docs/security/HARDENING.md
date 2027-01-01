# Security controls

Current source security baseline (reviewed November 7, 2026). Historical
checkpoint results below are evidence for their recorded versions, not a claim
that every acceptance check was rerun for the latest release. See the
[browser security boundaries](../../browser-viewer/docs/security.md) for current
reader controls. The former web service has been removed.

## Changes

- The creator only emits HTTP(S), mail and internal links it can resolve safely.
  Script, data, local-file and unknown-scheme links are removed from the rendered
  copy. HTML event attributes are removed. Original source bytes remain unchanged.
- PST and MSG compressed RTF headers and stored sizes are checked **before**
  expansion. Nested MSG storage has depth/count bounds before Outlook parsing.
  Existing message/body limits apply; oversized content stops with an explanation.
  The local POI `CompressedRTF` override keeps LZFu padding out of the
  bytes returned to the MSG parser.
- The creator checks MSG compound headers and PST index offsets before using
  them. EML and MBOX parsing accepts a leading UTF-8 byte-order mark without
  changing retained source bytes. MIME text recovery reports encoding conflicts.
- The Java validator bounds decoded attachment and metadata bytes. It writes
  decoded payloads through bounded private disk files and verifies sizes against
  the decoded bytes. Resource limits or unsupported codecs can leave an
  incomplete assessment. A completed violation can still produce FAIL.
- Direct CLI validation uses disposable worker processes. The Java GUI also supervises workers. Native memory/file/descriptor limits, wall time and
  aggregate scratch/report budgets limit parser damage; abnormal completion
  replaces stale success reports with INCOMPLETE. Workers and private scratch are
  removed on normal completion, cancellation and failure. The Java storage monitor
  tolerates files/directories removed while the worker is running.
- Production browser sessions enforce input, aggregate decoded-byte and concurrency bounds;
  ancestor cycles are rejected before work. Normal PDF.js rendering now shares
  the allocation guard used for attachment extraction. Linked-file fetches count
  streamed bytes and have a deadline. No PDF scripting interpreter is shipped;
  CSP excludes remote scripts, JavaScript eval, objects and forms. Metadata is text;
  HTML/SVG attachments remain inert source. Opening/extraction is user-initiated.

## Default limits

| Path | Default |
| --- | --- |
| Java disk-streamed non-image payload | Work-file allowance derived from available disk |
| Java in-memory payload | One quarter of worker heap, subject to Java array capacity |
| Java metadata stream | One sixteenth of worker heap |
| Validation worker open files | OS hard allowance; explicit `VALIDATOR_MAX_OPEN_FILES` remains effective |
| Java validation work file / aggregate scratch | One eighth / one quarter of free working-disk space; explicit overrides supported |
| Java worker | Heap bounded by launcher `-Xmx` and available-memory budget; Linux virtual-address allowance includes heap, 4 GiB native headroom and admitted scratch mappings |
| Java validation time | 600 s minimum, proportional to input bytes, maximum 24 h |
| Browser root / embedded stream / session extracted bytes | 4 GiB / 32 MiB / 512 MiB concurrent reservations |
| Browser retained child PDFs / child depth / active or pending workers | No fixed child-count/depth cutoff; 3 workers per session |
| PDF.js ordinary decoded buffer / cumulative buffer growth per worker | 64 MiB / 256 MiB |
| Browser image decode / PDF.js canvas bytes | 16 million pixels / 64 MiB |
| Explicit linked PDF | 64 MiB streamed bytes, 30 s, no cookies or redirects |

Validator settings use `VALIDATOR_MAX_STREAM_BYTES`, `VALIDATOR_MAX_METADATA_BYTES`,
`VALIDATOR_MAX_WORK_FILE_BYTES`, `VALIDATOR_MAX_SCRATCH_BYTES`,
`VALIDATOR_MAX_OPEN_FILES` and
`VALIDATOR_JOB_TIMEOUT`. Java also accepts the corresponding JVM properties for
stream/storage settings. Browser session options can lower input and decoding
limits. Regeneration divides its disk allowance among concurrent jobs.
Headroom shares are admission budgets, not reservations or promises that another process
will leave those resources free. Exhaustion remains an explicit incomplete outcome.
Raising limits cannot recover missing source data.

The Java validator supports LZW and bounded predictor rows. Image codecs are
outside its embedded-payload decoder.
These restrictions can reject valid third-party files; do not describe INCOMPLETE
as proof of nonconformance. PDF/A/structure engines have their own parsing inside
resource-limited workers. A conformance PASS is not an attachment safety verdict.

## Limits

Resource exhaustion or unavailable evidence produces an incomplete assessment.
A conformance result does not establish attachment safety. Human accessibility,
platform compatibility and provenance require separate assessment. Linux worker
resource controls use util-linux `prlimit`; other platforms have different controls.

## Dependencies, updates and packaging

[EA-PDF Main 2.8.0-beta.1](https://github.com/thinkbox-digital/eapdf/releases/tag/v2.8.0-beta.1)
includes CycloneDX SBOMs for the published packages. The checked-in
[runtime inventories](runtime-inventory/DEPENDENCY_LICENSES.md) record the
1 January 2027 local maintenance build. The SBOMs identify pre-shading JAR
hashes separately from application artifact hashes. Both extension builds include SBOMs, notices, license source
material and hashes. Font and proprietary-branding notices remain
in `third_party_licenses/`; local renderer corresponding source and replacement
instructions remain in `docs/RENDERER.md`.
The legacy stax-utils dependency lacks resolved license metadata and remains
explicitly marked REVIEW REQUIRED; automatic inventory is not license clearance.

Generate Maven runtime lists with the dependency plugin's `list` goal using
`-DincludeScope=runtime -DoutputAbsoluteArtifactFilename=true -DoutputFile=/tmp/...`.
Build into separate `/tmp` directories, then run:

```sh
python scripts/security_inventory.py \
  --creator-dependencies /tmp/creator-dependencies.txt \
  --validator-dependencies /tmp/validator-dependencies.txt \
  --creator-jar /tmp/creator-build/emailtopdfa-2.8.0-beta.1.jar \
  --validator-jar /tmp/validator-build/eapdf-validator-2.8.0-beta.1.jar \
  --output docs/security/runtime-inventory
```

For a dependency update: resolve exact artifacts; review upstream advisories and
license/source obligations; reproduce local patches; run creator, validator,
repository regressions, corpus, affected upstream and both native browser suites; compare frozen
semantic/source-byte expectations; regenerate SBOMs and hashes; build twice in
separate directories; publish with accurate limitations. Release acceptance
generates candidate-specific CycloneDX inventories and blocks high and critical
findings reported by Grype. The inventories include upstream advisory coordinates
for patched Java dependencies and vendored PDF.js. Review components without
published advisory coordinates alongside the scan results.

Use [PDF.js patch maintenance](../../browser-viewer/docs/pdfjs-patch-maintenance.md)
for source/hash/patch updates and [extension submission instructions](../../browser-viewer/docs/beta-release.md)
for signing, privacy declarations, clean-install and store checklists. There is
no store approval or automatic deployment in this work. Existing published
release artifacts stay immutable; candidate artifacts require a new release
version before distribution as a release.
