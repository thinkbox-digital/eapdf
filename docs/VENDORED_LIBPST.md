# Vendored java-libpst

## Current patch set

The upstream baseline is `com.pff:java-libpst:0.9.3`. The downloaded source JAR has
SHA-256 `16566cfe4415948d6ccb2cdc2b695e402b6ab627d7abea63d50f5e6b51329490`,
matching the repository lock. [Maven Central artifact](https://central.sonatype.com/artifact/com.pff/java-libpst/0.9.3) ·
[Source JAR](https://repo.maven.apache.org/maven2/com/pff/java-libpst/0.9.3/java-libpst-0.9.3-sources.jar) ·
[EA-PDF lock](../third_party/java-libpst/lock.json)

The [creator POM](../pom.xml) declares `0.9.3-eapdf.1`, which builds on upstream
0.9.3 and replaces `PSTNodeInputStream` in the bundled JAR. The three named
Java files are a second layer. `PSTTable7C` replaces a library class used by
library internals. `EaPdfPstFile` and `EaPdfPstProperties` are EA-PDF additions
with access to library internals. The source JAR has no file with either EA-PDF
class name, so their unified diffs use `/dev/null` as the old file.

| Patch | Why it remains |
| --- | --- |
| [0001](../third_party/java-libpst/patches/0001-bound-pst-node-decoding.patch) | Bounds and cancellation checks run inside the bundled decoder before it reads, allocates or inflates blocks. |
| [0002](../third_party/java-libpst/patches/0002-fix-table-row-block-offsets.patch) | Library code constructs the package-private row parser directly. Keep the block-capacity and row-offset fixes and the truncated-row check at that point. [Related upstream multi-block fix](https://github.com/rjohnsondev/java-libpst/commit/0dc152b6192b87747d596f22cfce52bd9a3bf063) · [Related upstream row-end check](https://github.com/rjohnsondev/java-libpst/pull/17) |
| [0003](../third_party/java-libpst/patches/0003-handle-subnode-index-blocks.patch) | The SIBLOCK fix overrides package-private parser methods. The subclass's existing factory keeps ownership of the file handle during construction. |
| [0004](../third_party/java-libpst/patches/0004-access-native-message-properties.patch) | Native References, attachment payload presence and the encoded RTF property require access to protected members on objects returned by the parser. |

Patch 0001 is applied by the [bundled JAR build recipe](../scripts/build_patched_libpst.py).
Patches 0002–0004 are the creator source overlay. Apply them from the root of the
extracted upstream source JAR. The resulting files belong under
`src/main/java/com/pff/` in the creator. Patch 0004 calls the creator's
[`CompressedRtf`](../src/main/java/eapdf/CompressedRtf.java) helper, which now owns
the header check shared by PST and MSG. `EaPdfPstProperties.checkRtfHeader`
delegates to the helper for callers of the existing entry point.

Phase 2 restored the upstream field initializers and comment and removed the
unused padding calculation from the patched row loop. Existing uncommitted
header and block checks in `EaPdfPstFile` apply cleanly on top of this overlay.

On machines without a usable display, run the Java 21 suite under `xvfb-run -a`
with loopback available for the OAuth callback test. During sample regeneration,
set `-Djava.io.tmpdir` through `JAVA_TOOL_OPTIONS` to a dedicated temporary
directory when tests or other conversions run concurrently. The conversion
supervisor inspects that directory for abandoned workspaces.

## License and notices

The upstream 0.9.3 POM declares Apache-2.0. The upstream README names both
Apache-2.0 and LGPL, and the `PSTTable7C.java` source header preserves Richard
Johnson and Orin Eman's copyright and both Apache-2.0 and LGPL-3.0-or-later
language. The release binary and source JARs contain no standalone LICENSE or
NOTICE entries. EA-PDF carries its own LICENSE and NOTICE, lists the upstream
0.9.3 coordinate in its third-party notices, and records the dual-license
provenance in its license inventory. [Upstream licensing statement](https://github.com/rjohnsondev/java-libpst/blob/develop/README.txt) ·
[EA-PDF LICENSE](../LICENSE) · [EA-PDF NOTICE](../NOTICE) ·
[Third-party notices](../THIRD_PARTY_NOTICES.md) ·
[License inventory](THIRD_PARTY_LICENSES.md#renderer-and-patched-dependencies)

## Phase 1 classified differences and coverage

The diffs below record the tracked sources at `17cfa21` before Phase 2.
Hunk locations use upstream line numbers for the replacement class and EA-PDF
line numbers for the two additions. The working-tree note records the changes
to `EaPdfPstFile` that were uncommitted during the review.

Categories are **(a)** security or resource hardening, **(b)** bug fix,
**(c)** EA-PDF-specific feature, and **(d)** cosmetic or formatting.
Rows with more than one purpose give the primary category first and identify
the lines that serve the other purpose. **Gap** means no test directly checks
the specified behavior. Real-world tests use local input files and skip when
the corresponding file is absent.

### PSTTable7C

[Unified diff against upstream](vendored-libpst/PSTTable7C.java.diff) ·
[RealWorldInputTests](../src/test/java/eapdf/RealWorldInputTests.java) ·
[MS-PST Row Matrix](https://learn.microsoft.com/en-us/openspecs/office_file_formats/ms-pst/7f5ec68f-d4fd-404f-95c3-fe3495a034ec)

| Upstream hunk | Category | Change and reason | Test coverage |
| --- | --- | --- | --- |
| `-53` | (b) | Make the block capacity constructor-initialized so it can account for the PST format. The accompanying comment explains the two trailer sizes. | `RealWorldInputTests.realAnsiPstRecipientTablesCrossBlockBoundaries` checks the combined capacity and offset fix. |
| `-56,5` | (d) | Drop explicit zero and null field initializers that match Java defaults. | **Gap** for this cosmetic edit. The parser tests exercise the fields indirectly. |
| `-70,0` | (b) | Set the row block capacity to 8,180 bytes for ANSI and 8,176 for Unicode. ANSI has four more usable bytes because its trailer is smaller. | The ANSI boundary test exercises the format-dependent capacity. **Gap** for a Unicode row matrix spanning blocks. |
| `-199,4` | (b) | Remove the original offset calculation before the loop because each row now computes its own offset. | The ANSI boundary test checks all indexed recipient rows. **Gap** for Unicode multi-block indexing. |
| `-208,2` | (d) | Remove a stale, commented-out loop condition. | **Gap** for this comment-only edit. |
| `-212,19` | (b), with (a) guard | Locate each row using the block number and row index within the block. This avoids advancing past ANSI padding repeatedly and also handles Unicode row padding. Reject a row extending beyond the matrix before reading its fields. | The ANSI boundary test checks recipient counts and nonempty addresses across blocks. **Gap** for a truncated row and a Unicode multi-block matrix. |
| `-414` | (b) | Remove the rolling cursor increment made obsolete by computing offsets per row. | The ANSI boundary test checks the combined offset fix. |
| `-476` | (d) | Drop an explicit null initializer for `keyMap`. | **Gap** for this cosmetic edit. |

The package-private table is constructed by library code for folders,
recipients and attachments. A converter-side wrapper cannot replace those
internal construction sites through the 0.9.3 public API.

### EaPdfPstFile

[Unified addition diff](vendored-libpst/EaPdfPstFile.java.diff) ·
[RealWorldInputTests](../src/test/java/eapdf/RealWorldInputTests.java) ·
[AttachedMessageEncodingTests](../src/test/java/eapdf/AttachedMessageEncodingTests.java) ·
[MS-PST SIBLOCK](https://learn.microsoft.com/en-us/openspecs/office_file_formats/ms-pst/729fb9bd-060a-4bbc-9b3b-8f014b487dad)

The `+1,56` addition hunk is primarily **(b)**. It subclasses `PSTFile` to
repair subnode parsing and includes the following supporting changes.

| Added region | Category | Change and reason | Test coverage |
| --- | --- | --- | --- |
| Class and `open` | (c), with (a) cleanup | Provide a `Path` factory and `AutoCloseable` for EA-PDF's reader. Close the file on construction failure and preserve any close error as suppressed. | Existing attached-message and real-input tests exercise successful opening. **Gap** for close on construction failure and suppression of a close failure. |
| `getPSTDescriptorItems` and the leaf-reading loop in `descriptors` | (b) | Interpret level-one subnode index entries as references to level-zero leaves. Upstream 0.9.3 treats both levels as leaf entries, using the wrong entry widths for index blocks. Delegate actual leaf parsing to the library. | `RealWorldInputTests.realPstSubnodeIndexesRetainAllMessageAndRecipientRows` checks recovered message and recipient rows from an ANSI PST. **Gap** for a known Unicode index block. |
| Checks in `descriptors` | (a) | Check signature, level and entry count against block length, limit descent to a single index-to-leaf step, and reject zero or repeated leaf references and duplicate identifiers when merging leaves. | Valid subnodes are exercised by the real-input tests. **Gap** for the malformed cases. |

The override and leaf lookup use package-private methods. The opening
convenience uses public file-content APIs and can be assessed separately.
Upstream added a related SIBLOCK parser. Verify its bounds and duplicate
handling before replacing the local implementation.
[Upstream SIBLOCK commit](https://github.com/rjohnsondev/java-libpst/commit/ebb3563f8416d8f670a81480a358364f1414f527)

### EaPdfPstProperties

[Unified addition diff](vendored-libpst/EaPdfPstProperties.java.diff) ·
[PstHeaderExportTests](../src/test/java/eapdf/PstHeaderExportTests.java) ·
[RealWorldInputTests](../src/test/java/eapdf/RealWorldInputTests.java) ·
[RtfExpansionLimitTests](../src/test/java/eapdf/RtfExpansionLimitTests.java) ·
[PstRtfLimitTests](../src/test/java/com/pff/PstRtfLimitTests.java)

The `+1,39` addition hunk includes category **(a)** RTF security hardening,
a native-property bridge, and a missing-attachment bug fix.

| Added region | Category | Change and reason | Test coverage |
| --- | --- | --- | --- |
| `internetReferences` | (c) | Preserve the native References property when the transport header supplies none. Use the library's string decoding, including code-page and external-value handling. | `PstHeaderExportTests.suppliedPstReplyExportsItsNativeReferencesWhenTheTransportHeaderIsAbsent` checks reconstruction from `attached-message.pst`. |
| `hasAttachmentPayload` | (b) | Check for the attachment data property before opening the stream. In 0.9.3, the public stream and size methods dereference the missing property. EA-PDF reports the missing attachment and can retain the rest of the message. | `RealWorldInputTests.missingRealPstAttachmentIsReportedWithoutNullDereference` checks the diagnostic. `realPstAttachmentExportsRetainCountAndPayload` checks native payload preservation. |
| `checkRtfHeader` | (a) | Check the header length, declared decoded size and actual uncompressed payload length before decoding. The helper also serves MSG preflight. | `RtfExpansionLimitTests.compressedRtfSizeIsCheckedBeforeLibraryAllocation` checks decoded-size and uncompressed payload limits. `PstRtfLimitTests.shortRtfHeaderIsRejectedBeforeDecoding` checks truncated headers. |
| `boundedRtf` | (a) | Cap encoded bytes before reading external data or passing an inline body to the decoder. Validate the header before `LZFu.decode`. | `RealWorldInputTests.realPstEmptyRtfBodyRetainsTheNativeRtf` checks valid RTF preservation. `PstRtfLimitTests` checks inline and external encoded and decoded limits, rejection before reading external data, and decoding a body at both limits. |

The 0.9.3 APIs expose the RTF body after decoding and give no public
equivalent to these native-property lookups on existing PST objects.
Keep `checkRtfHeader` and `boundedRtf` in place as category (a) security
hardening. Prepare upstream changes for RTF header validation and bounded
PST RTF retrieval.

### Existing working-tree hardening

At the start of this review, the working copy of `EaPdfPstFile.java` had
uncommitted additions in three hunks relative to `17cfa21`. In a diff
against upstream, they extend the single new-file hunk to `+1,103`.

| Tracked hunk | Category | Change and reason | Test coverage |
| --- | --- | --- | --- |
| `-1,6` | (a) | Add imports that support preflight reads. | Exercised by the preflight test below. |
| `-14,6` | (a) | Validate the header on the open handle before invoking the library constructor. | `InputFormatHardeningTests.malformedPstHeaderAndIndexRootsFailWithFieldOffsets`, also uncommitted at review time. |
| `-22,6` | (a) | Validate signatures, supported versions, header lengths, both index roots and returned block extents before the associated reads. | The uncommitted test checks the version, a truncated header and both Unicode index root offsets. **Gap** for bad signatures, variant-specific malformed headers and out-of-bounds block entries. |

### Bundled dependency patch

[PSTNodeInputStream patch](../third_party/java-libpst/patches/0001-bound-pst-node-decoding.patch) ·
[Build recipe](../scripts/build_patched_libpst.py) ·
[PstNodeBudgetTests](../src/test/java/com/pff/PstNodeBudgetTests.java)

The eight hunks in the existing dependency patch are **(a)**. Hunk `-37,8`
updates imports for the bounded sink. Hunk `-106,67` bounds encoded and decoded
bytes and checks cancellation, including while inflating, and raises a
failure that propagates past library readers that catch `Exception`.
Hunks `-177,9` and `-196,7` bound allocations for file-backed blocks and the
declared internal-node length. Hunks `-214,8`, `-225,7` and `-234,9` validate
internal block headers, entry counts, nesting depth and child allocation sizes.
Hunk `-247,6` bounds individual and cumulative leaf sizes.

`PstNodeBudgetTests.compressedNodeRespectsConfiguredDecodedSize` checks
that a single zlib stream succeeds at the configured decoded-size limit
and fails above it. **Gap** for targeted multi-stream, file-backed block
size and traversal checks, malformed internal block structure, and decoder
cancellation. The attached-message fixture covers ordinary PST reading.
