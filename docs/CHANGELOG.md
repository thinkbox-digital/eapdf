# Dated change history

This file preserves dated checkpoints, including explicitly local/unreleased work.
Use [current project status](PROJECT_STATUS.md) and [architecture decisions](ARCHITECTURE.md)
for the current handover; do not treat historical counts or then-open findings as
a fresh acceptance run.

## 2026-11-21 — 2.4.0-beta.2 / readers 1.7.0

- **Creator.** Local, Gmail and monthly conversion use bundled DejaVu Sans and sRGB. Remove custom font and ICC profile arguments from scripts when upgrading.
- **Even More Lite reader.** The header shows the open filename or embedded PDF path once and uses the same styling as Full.

## 2026-11-19 — 2.4.0-beta.1 / readers 1.6.0-beta.1

- **Bug fixes.** Recover mislabeled Windows-1252 text with a warning, keep HTML when malformed inline images are skipped, use Gregorian dates across locales, and fix rowspans that cross page breaks.
- **Bug fixes.** Update veraPDF to reject trailing data correctly, recognize core fields nested under tagged spans and links, and summarize collection child findings while retaining complete reports.
- **Speed improvement.** Overlap sequential Gmail downloads with bounded individual PDF conversion, and use input sizes to bound archive rendering. Show completed and total message counts.
- **Reader improvements.** Backport Mozilla's embedded TrueType font-identification fix, show Portfolio view for PDF Portfolios, and improve Even More Lite pane controls.

## 2026-11-19 — Local reader checkpoints

Local 1.5.0-beta.1 reader checkpoint, 19 November:

- **Bug fix:** both worker recipes include the complete Mozilla PR 22552 tricky TrueType font-name/checksum backport in patch 0013, preserving the existing glyph-cycle guard. PDF.js remains 6.5.438.
- **Code improvement:** Portfolio folder-history checks activate enabled controls atomically and await the expected folder contents. The first Chromium suite stopped at this timing-sensitive assertion; the focused recheck and all remaining original test stages then passed. No application change was needed for that assertion.
- Worker checks: 47 Full and 20 shared Lite source tests pass. The 142 selected upstream specs have no failures and one expected Node OffscreenCanvas pending spec. Independent clean builds reproduce both workers byte-for-byte.
- Browser checks: Full's 192 unit tests and all Chromium test stages pass; Linux Firefox 160.0.1 extension/file-drop checks pass. Even More Lite passes five unit checks, 26 Chromium/web groups and eight Firefox groups covering all six EA-PDF profiles. Optional private Portfolio and Gmail fixtures were unavailable and explicitly skipped.
- The upstream font fixture restores `DFKai-SB` in both variants. Its 130 extracted text items, text geometry, search offsets and rendered pixels match the baseline on Linux Chromium 156. macOS Firefox title/body rendering remains unverified.
- Six ZIPs and versioned SHA-256 lists are verified: Full Chromium/Firefox and Even More Lite Chromium/Firefox/web/source. Both permanent Chromium folders retain their existing paths and now have manifest version 1.5.0.1. These packages were local builds.

Local reader changes, 18 November: **1.4.0-beta.1**, after the published 1.3.0-beta.1 packages:

- **Bug fix:** Full offers Portfolio view only for actual PDF Portfolios. EA-PDF collections retain email navigation; returning from a collection member selects its actual Portfolio ancestor.
- **Code improvement:** Even More Lite matches Full's pane-heading chevrons, restore buttons, Messages heading, upper-left reader title and page controls above the PDF. Keyboard focus follows pane hide/restore actions.
- The navigation UI adds 32 production lines and removes 27. Each feature stays below 50 added lines. The complete Even More Lite application remains at 1,978 physical / 1,931 nonblank lines, including shared modules, declarations, markup, styles and manifests.
- Checks: both readers type-check and build. Full's 192 unit checks pass; Chromium and Firefox Portfolio checks cover real Portfolio samples with unchanged source hashes, and Chromium covers all six EA-PDF profiles. Even More Lite passes five unit checks, 30 Chromium/web check groups across all six profiles, and two Firefox check groups. Its final standalone runtime bytes match the browser-tested build.
- Both permanent Chromium folders under `browser-viewer/local-install/` are refreshed from hash-verified local builds. Reload the extensions and reopen viewer tabs. These packages were local builds.
- Extension regeneration now requires a reader minor-version bump and rebuilding Full and Even More Lite together. One regeneration batch shares one version, including its verification rebuilds. The creator and validator were at 2.3.0-beta.1.
- The 1.4.0-beta.1 regeneration verifies six ZIPs and versioned checksums: Full Chromium/Firefox and Even More Lite Chromium/Firefox/web/source. Both local Chromium manifests are 1.4.0.1. Full's two version checks, Even More Lite's five unit checks and Chromium/web/Firefox smoke checks pass. These packages remain local and unpublished.

## 2026-11-18 — 2.3.0-beta.1 / readers 1.3.0-beta.1

- **New reader:** publish Even More Lite in place of Lite, with adjustable message/page/asset panes and original-byte asset downloads. Full retains search and independent CSV/XMP export.
- **Bug fix:** reject empty metadata input explicitly.
- **Code improvement:** use process-exit notifications for worker watchdogs, centralize worker-report synchronization, and apply equivalent font-name quote character classes in both PDF.js hook bundles.
- **Code improvement:** apply dependency PRs #26–#33 and refresh inspection provenance. C2PA/PAdES remains separate.

## 2026-11-14 — 2.2.0-beta.3 / readers 1.2.0-beta.3

- **Bug fix:** partial archive inspection cannot turn a message download into an original whole-archive download. Explicit Portfolio whole-file downloads remain available.
- **Bug fix:** backport upstream PDF.js PR #22521 to both readers for RTL ligature extraction, copying, search and highlights.

## 2026-11-13 — 2.2.0-beta.2 / readers 1.2.0-beta.2

- **UI improvement:** supplied PNG/SVG icons in both readers.
- **Documentation:** short privacy policy and exact-size sample screenshots.

## 2026-11-13 — 2.2.0-beta.1 / readers 1.2.0-beta.1

- **Code removal:** remove the web workbench and its server dependencies; keep standalone Java validation and Python regression tools.

- **New code:** Lite reader with the same reading layout and fewer optional features.
- **Bug fix:** keep message selection working while Lite scans a collection.
- **Code improvement:** updated libraries and shorter public documentation.

## 2026-11-12 — 2.1.0-beta.1 / viewer 1.1.0-beta.1

- **Bug fixes:** readable sender/recipient names, stable bookmark and conversation wheel navigation, Portfolio active-file downloads and Parent navigation, expandable file descriptions and clearer source descriptions.
- **UI improvements:** wider Chromium scrollbars, corrected folder alignment, collapsed bookmark sections with a caret, narrow-screen Fit width defaults and retained reader zoom.
- **Code improvement:** separate rendering, GUI processes, viewer controllers, validation rule families and web services; preserve public interfaces and validation behavior. No measured performance claim.
- **Bug fixes:** update Python/web parser dependencies and Java runtime dependencies; reinstall the web lock and restart deployed workers.
- **Documentation:** consolidate the user manual, architecture, project status and dated verification evidence.

## 2026-11-10 — 2.0.0-beta.2 / viewer 1.0.0-beta.2

**New code:** Integrated local Conversations view with cached XMP threading, a right-pane conversation tree, within-thread keyboard/scroll navigation, missing-parent context and optional subject inference. Confirmed relationships remain header based; subject matches group independent chains beneath a non-message heading.

**Bug fixes:** Files within each embedded-file group sort oldest first by owning-message Sent date, with undated files last. Conversation expansion preserves scroll position. Collection covers, initial viewing destinations, whole-word filtering, metadata CSV/XMP export and message PDF downloads are included, together with converter/validator GUI refinements. Regeneration skips PSTs above 250 MB.

**Code improvement:** Anonymized first-party interoperability documentation and removed internal verification files from tracking. Added a documentation privacy check; original input bytes and legal attribution remain unchanged. Threading reads existing metadata and does not change generated PDF content or claim complete RFC 5256 conformance.

# Changelog

## Additional changes included in 2.1.0-beta.1

- **Code improvement:** Complete the agreed responsibility refactor across creation, viewer search/tree/files, validation rule families and web jobs/pages; preserve public interfaces, navigation ownership and validation outcomes. No measured performance claim.

- **Bug fixes:** Restore EA-PDF bookmarks and requested opening panes, display file descriptions, enable page attachment controls, reject invalid collection names and warn on unsupported child versions.
- **Code improvement:** Page through complete available XMP text in the metadata dialog.

- **Bug fix:** Display 1c/1ci collection start pages in the viewer instead of hiding them behind the message-selection prompt.

- **Bug fix:** Restore collection start pages with message, folder and attachment statistics for 1c/1ci output.
- **New code:** Replace Export CSV with an Export metadata dialog offering selected CSV fields, message/collection scope, original XMP previews and byte-preserving downloads.

- **Bug fix:** Update pypdf to 7.0.1 for upstream image-buffer sizing and text-decoding fixes.
- **UI improvement:** Show only the matching-page count in collection search summaries and remove Message-ID from all viewer CSV exports.

- **Bug fix:** Require pikepdf 10.18.0 for the Python/web validator to prevent native crashes on cyclic JBIG2 streams; add isolated subprocess regressions. Existing deployments must install the updated web lock and restart their workers.
- **Repository checks:** Protect `main` with all six release-guide quality checks, including administrator enforcement.

## 2.0.0-beta.1 — 2026-11-09

- **Bug fixes:** Correct nested MSG comparisons, unavailable metadata outcomes, validation warning handling and file-drop capture.
- **UI improvements:** Add PDF Portfolio layouts and resizing; link confirmed message filenames while keeping embedded source/attachment filenames plain.
- **Code improvements:** Scale resource allowances with memory/disk, preserve completed validation outcomes, prioritize bounded EML/MSG archive groups and report rejected/incomplete jobs explicitly.
- **Test coverage:** Replace two missing Outlook-source dependencies with reproducible synthetic regressions. Viewer bumped to 1.0.0-beta.1; creator and validator to 2.0.0-beta.1.


## 1.6.0-beta.20 — 2026-11-08

- Creator/validator 1.6.0-beta.20; viewer 0.5.0-beta.20.
- Fix Messages-pane focus and arrows, filtered search navigation and stale filtering status.
- Add a standard attachment-preview title bar with a visible Close button and reliable Escape handling.
- Add compact filtering indexes and large-metadata worker interpretation; preserve CSV export.
- Remove creator Branding, Finding Aid and PREMIS; default identity to Thinkbox.DIGITAL.
- Add bounded parallel regeneration and update pypdf/security safeguards.

## Viewer 0.5.0-beta.19 — 2026-11-08 (local, unpublished)

- Restore Messages-pane focus after clicking an email, so Up/Down opens adjacent messages.
- Include compact filtering indexes, large-metadata responsiveness and stale-filter reset fixes.
- Preserve CSV export. Creator/validator remains 1.6.0-beta.19.

## 1.6.0-beta.19 — 2026-11-07

- Correct false search matches across separately positioned PDF text and accelerate common archive searches.
- Preserve embedded full-text indexes when signing; older extraction engines fall back to scanned search.
- Bound viewer results, retained metadata and creator GUI logs; reduce MIME and index-generation allocations.
- Regenerate representative archives and release examples with current search indexes.

## 1.6.0-beta.18 — 2026-11-07 (local, unpublished)

Included in the published beta.19 release.

- Embedded metadata and full-text search indexes for supported archives using built-in Java text extraction.
- Improved search matching, highlighting, CSV exports, keyboard navigation and return-to-file navigation in viewer 0.5.0-beta.17.
- Creator search-index control, finding aids disabled by default, and reduced MIME parsing allocations.
- Expanded automated checks and stricter package integrity checks. Beta limitations remain documented.


This file tracks human-readable release history for the repository.

Current beta version:
- `1.6.0-beta.20`

Notes:
- Release tracking starts here.
- This changelog is meant to track feature-level changes for users and operators.
- It does not replace commit history.

## 1.6.0-beta.17 - 2026-11-06

- Keep the viewer search controls visible while results scroll independently.
- Keep the search panel within the viewport at medium widths.

## 1.6.0-beta.16 - 2026-11-06

- Require an output directory in the creator GUI instead of falling back to out.
- Expand Other files by default in viewer 0.5.0-beta.15.

## 1.6.0-beta.15 - 2026-11-06

- Include inactive memory in the macOS conversion memory estimate, retaining the existing reserve.
- Rebuild viewer 0.5.0-beta.14 with the release.

## 1.6.0-beta.14 - 2026-11-06

- Label the signing-password field inside the dialog, including when the window title is hidden.
- Rebuild viewer 0.5.0-beta.13 with the release.

## 1.6.0-beta.13 - 2026-11-06

- Fix Windows creator progress-log encoding so punctuation and accented text display correctly.
- Rebuild viewer 0.5.0-beta.12 alongside the creator and validator release.

## 1.6.0-beta.12 - 2026-11-06

- Keep filtered email results active and follow their order when scrolling in viewer 0.5.0-beta.11.
- Prevent child-validator diagnostics from corrupting worker acknowledgements.
- Refresh beta installation, navigation and known-limitations guidance.

## 1.6.0-beta.11 - 2026-11-06

- Fix browser extension manifest versions and guard against stale package versions.
- Update website and PDF manual release instructions; reject stale versions during website builds.

## 1.6.0-beta.10 - 2026-11-05

- Viewer 0.5.0-beta.9 improves large-archive loading and responsive navigation.
- Show source-omission notices only for isolated profiles; simplify file details and empty-file controls.
- Normalize tabs in CSV exports for spreadsheet import.
- Remove internal development records and the local regression corpus from the public source distribution.

## 1.5.0-beta.1 - 2026-10-26

- Improve ordinary EML, MSG, PST, MBOX and Gmail creation, including header/body encodings, recipient groups, native reply fields and stored images.
- Preserve original messages, native attachments and stored PST transport headers; keep omitted-source/attachment policies explicit.
- Fix missing body text, damaged character references, clipped wide tables and duplicate attachment markers. File lists stay plain.
- Share archive footer resources: the checked 1,433-message archive is 43% smaller and creates at the same 512 MB heap.
- Protect existing output during naming collisions and interrupted/failed creation.
- Retain explicit unavailable-evidence results for unsupported MSG comparisons and large-file resource limits; repair isolated placeholder ownership and native Outlook source comparisons.
- Include the reviewed regression fixtures, current examples and beta evidence. Remove the retired social-media generators from the pending source update.

- Add the standalone Java validator with bundled PDF/A/selected ISO engines and all 213 rules in specification order.
- Decode adjacent encoded subject words, preserve native Outlook recipient order and use stored sent timestamps.
- Separate runtime rule data from review records, preserve the newer reviewed wording, and synchronize packaged checksums and summaries.
- Include the specification-author review DOCX with verified source quotations, complete table extracts and all 19 original source tables.
- Publish creator CLI/GUI and standalone validator JARs, checksums and license notices as release assets.
- Verification: 277 creator tests; 154 validator tests with one optional skip; 1,142 Python passes and 40 optional skips.

This is a beta for ordinary email creation and validation on the tested Linux setup. Existing source-format, large-archive and specification-interpretation limits remain; this release does not claim complete standards or accessibility certification.

## 1.4.0 - 2026-10-16

- reconcile normalized input GUIDs, source/native bytes, attachment owners and occurrences against final PDFs before replacement; retain explicit isolated-source/placeholder policy


- reject damaged embedded collection children before atomic replacement; apply existing creator checks recursively to final child bytes with bounded traversal


- keep malformed optional encoded-header failures local to their comparisons; prevent decoder repairs from proving fidelity and retain raw-source/engine-failure distinctions

- retain ordered parsed source-header occurrences and map supported distinct repeated values to observed custom fields; preserve ambiguous matches and observations without original sources

- decode observed custom header fields within their actual content scopes and compare source/message ownership; retain partial coverage warnings and explicit unavailable comparisons

- inspect Content Set paint/structure and observed header field connections for tagging recommendations; preserve incomplete header-inventory evidence and distinguish known non-body ranges from unresolved body comparisons

- expose unavailable source/policy recommendation assessments as warnings; keep extraction failures incomplete and prevent partial page-context assessments from passing all pages

- resolve class and direct UserProperties with array-order/whole-list precedence; copy shared attributes before creator updates; add 18 attribute fixtures

- compare declared mail attributes with the correct owning source; warn for source-value changes under the existing recommendation and record explicit unavailable comparisons; add 17 multi-message fixtures
- validate Mail_Sent user properties as PDF dates, including syntax/calendar/timezone boundaries and permitted shortened/legacy forms; add a separate 25-case date corpus
- enforce actual PDF object types for EA-PDF user properties, including ASCII-string names, nonnegative integer counts and generic-header value/tag restrictions
- fix absent-header/embedded-file applicability boundaries and make profile tests reject incomplete recursive validation; add a separate 27-case reviewed type corpus
- handle PDF array forms of structure attributes/root children and preserve existing creator attributes when adding mail properties
- report unperformed checks as incomplete instead of inventing N/A; validate declared collection attachment fields and preserve optional-tagging/profile boundaries
- add the first creator-derived rule corpus and a durable implementation audit with a partial requirements register

### Fixed

- publish finding-aid PDF and XLSX sidecars for `1c`/`1ci`, preserving strict collection membership; remove generated-email wrappers and all index-PDF attachments; retain XLSX embedding in `1m`/`1mi` archives

- repaired creator-review defects in date handling, original body/media metadata, MIME parameters, portable filenames, stylesheet visibility, and direct native attachment annotations
- made isolated attachment XMP describe the stored zero-byte representation while retaining original-payload provenance separately
- encoded embedded-file MD5 parameters as 16 binary bytes, distinct from hexadecimal XMP checksum text
- added staged-PDF consistency checks before atomic output replacement and regressions for malformed metadata, hidden annotations, stylesheet fidelity and source-date rejection
- tightened validator declaration/attachment checks and report unidentified Core Field text encoding as incomplete instead of silently not applicable
- verified PST attached-email reconstruction against a real Apache Tika fixture, including its nested DOCX attachment
- bounded mailbox parsing, metadata accumulation, rendering concurrency, and message/body processing with explicit limits
- streamed completed message PDFs and collection children through temporary files instead of retaining full output byte arrays
- preserved multilingual body and finding-aid text with bundled and configurable fallback fonts; missing glyphs now identify affected fields and code points
- retained semantic headings, paragraphs, tables, image descriptions, and annotation connections across message, archive, and collection output when accessibility support is enabled
- retained collection front-matter structure and corrected attachment-link annotation rewrites without losing structure references

### Added

- opt-in Gmail resume storage keyed by account, export settings, and message ID, with checksum verification, stable selection order, and concurrent-export locking
- a repeatable six-profile sample regeneration script that validates every candidate before replacing tracked PDFs
- regression coverage for real PST nesting, interrupted Gmail recovery, multilingual extraction, processing limits, and semantic structure in all six profiles

### Changed

- upgraded all direct Java dependencies and explicit Maven build plugins to their latest stable releases checked on 2026-10-16; migrated to PDFBox/XMPBox 3.0.8, the community OpenHTMLtoPDF 1.1.97 renderer, RTF conversion 2.0.3, and JUnit 6.1.3
- aligned POI scratchpad with POI/OOXML 5.5.1 and Google HTTP modules with the 2.2.0 BOM; explicitly pinned the imported Gson and HTTP APIs
- raised Python minimums to Flask 3.1.3, Gunicorn 26.2.0, pikepdf 10.17.0, pypdf 6.21.0, Werkzeug 3.1.9, and ReportLab 5.0.1, allowing their current major releases
- preserved shared page references across repeated PDFBox 3 saves so collection outlines, document parts, and accessibility structures continue to address the actual page-tree pages
- refreshed dependency/version/license tables and third-party notices for the upgraded stack
- CLI/GUI artifacts and release documentation now use version `1.4.0`
- all six tracked email PDF samples are refreshed using the current generator
- accessibility remains labeled partial: automatic structure checks do not establish PDF/UA-2 conformance or replace assistive-technology review

## 1.3.1 - 2026-03-27

### Changed

- release metadata now tracks the current repository state at `1.3.1`
- GitHub release assets are refreshed from the current `mvn package` build outputs

## 1.3.0 - 2026-03-24

### Added

- tracked sample output PDFs in [examples](/media/lepore/Work/thinkbox/convert/examples) for the six email profile examples plus Twitter and Facebook `1m` examples

### Changed

- release documentation now points at the checked-in `examples/` sample set

## 1.2.0 - 2026-03-23

### Added

- GUI feature checkboxes for branding, finding aid, PREMIS, and PDF/UA-2 settings in [EapdfGui.java](/media/lepore/Work/thinkbox/convert/src/main/java/eapdf/EapdfGui.java)
- tooltip help text for the new GUI feature toggles

### Changed

- desktop GUI subtitle now uses `EmailToPDF` wording and no longer appends a dev version label
- GUI-run conversions now write a temporary config override so existing CLI/config behavior stays intact

### Fixed

- archive finding-aid generation now honors the enabled or disabled finding-aid config state from GUI-driven runs

## 1.1.0 - 2026-03-23

### Added

- JSON config-driven feature control via [config/eapdf_config.json](/media/lepore/Work/thinkbox/convert/config/eapdf_config.json)
- optional PDF/UA-2-style catalog/accessibility features
- optional PREMIS metadata embedding
- optional PREMIS pretty-printed sidecar XML output
- Gmail setup documentation in [GMAIL.md](/media/lepore/Work/thinkbox/convert/docs/GMAIL.md)
- searchable workflow decision tree PDF in [eapdf_decision_tree.pdf](/media/lepore/Work/thinkbox/convert/docs/eapdf_decision_tree.pdf)
- feature inventory in [FEATURES.md](/media/lepore/Work/thinkbox/convert/docs/FEATURES.md)
- per-file logs in local per-file logs
- per-file validation report links in the web validator
- MBOX reader support
- Twitter import support for CSV and JSONL exports
- Facebook import support for export JSON and scrape JSONL
- live-style Twitter rendering
- live-style Facebook rendering
- PDF finding-aid/index generation for archive/container outputs
- optional Excel finding-aid index generation

### Changed

- project root was reorganized into `config/`, `assets/`, `docs/`, and `archive/`
- branding assets moved out of the repository root
- config files moved out of the repository root
- standards/reference material moved into [docs/reference](/media/lepore/Work/thinkbox/convert/docs/reference)
- Twitter and Facebook outputs now support richer media handling
- decision-tree output now exists as both PNG and searchable PDF
- validator web UI now surfaces saved validation-report HTML links
- PDF/A failures are shown as EA-PDF failures in the web UI

### Fixed

- validation-report visibility gaps in the web UI
- multiple validation wording/expected-value issues
- duplicate embedded social-media payloads in archive output
- doubled attachment filename extensions in some social outputs
- remote image fetch normalization for problematic email assets
- several archive/collection validation regressions
- PDF decision-tree wrapping and box-fit issues

## 1.0.0

Initial baseline version from the existing Maven project version in [pom.xml](/media/lepore/Work/thinkbox/convert/pom.xml).
