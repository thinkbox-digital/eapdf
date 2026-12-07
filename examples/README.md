# EA-PDF examples

These PDFs were regenerated on 2026-12-05 with EA-PDF Creator and Validator
`2.7.0-beta.7`. The 24 primary examples pass PDF/A, EA-PDF, and selected ISO
structure checks. The standalone Java validator also checks collection
children. The regeneration keeps PDF/UA features, embedded search indexes,
signing, and PREMIS off.

Filenames use the input type, input filename stem and profile. Multiple-input
examples add `_archive` after the first input name; their manifests list every
input. For example, `mbox_enron-sample_1m.pdf` comes from `enron-sample.mbox`.
Normal conversions also retain the input stem; `auriza.mbox` produces
`auriza_1m.pdf` in archive mode or `auriza__subject_000001.pdf` per message.

| Input | Single | Isolated single | Archive | Isolated archive | Collection | Isolated collection |
| --- | --- | --- | --- | --- | --- | --- |
| EML | [1s](eml/eml_Agenda_and_timeline_slides_1s.pdf) | [1si](eml/eml_Agenda_and_timeline_slides_1si.pdf) | [1m](eml/eml_Agenda_and_timeline_slides_archive_1m.pdf) | [1mi](eml/eml_Agenda_and_timeline_slides_archive_1mi.pdf) | [1c](eml/eml_Agenda_and_timeline_slides_archive_1c.pdf) | [1ci](eml/eml_Agenda_and_timeline_slides_archive_1ci.pdf) |
| MSG | [1s](msg/msg_TxtSampleEmailWithAttachment_1s.pdf) | [1si](msg/msg_TxtSampleEmailWithAttachment_1si.pdf) | [1m](msg/msg_TxtSampleEmailWithAttachment_archive_1m.pdf) | [1mi](msg/msg_TxtSampleEmailWithAttachment_archive_1mi.pdf) | [1c](msg/msg_TxtSampleEmailWithAttachment_archive_1c.pdf) | [1ci](msg/msg_TxtSampleEmailWithAttachment_archive_1ci.pdf) |
| PST | [1s](pst/pst_quality-attached-message_1s.pdf) | [1si](pst/pst_quality-attached-message_1si.pdf) | [1m](pst/pst_quality-attached-message_1m.pdf) | [1mi](pst/pst_quality-attached-message_1mi.pdf) | [1c](pst/pst_quality-attached-message_1c.pdf) | [1ci](pst/pst_quality-attached-message_1ci.pdf) |
| MBOX | [1s](mbox/mbox_enron-sample_1s.pdf) | [1si](mbox/mbox_enron-sample_1si.pdf) | [1m](mbox/mbox_enron-sample_1m.pdf) | [1mi](mbox/mbox_enron-sample_1mi.pdf) | [1c](mbox/mbox_enron-sample_1c.pdf) | [1ci](mbox/mbox_enron-sample_1ci.pdf) |

## Supplemental examples

- [Enron archive](mbox/mbox_enron_1m.pdf) contains all 1,433 messages from
  `in/enron.mbox` in 1,841 pages and embeds the complete original mailbox.
  It passes PDF/A, EA-PDF, and selected ISO structure checks.
- [Missing-Date example](eml/eml_missing_date_1s.pdf) uses the Agenda source
  with only its top-level Date header removed. PDF/A and selected ISO
  structure checks pass. The standalone validator reports the intended
  EA-PDF failure, `MESSAGE_SENT_XMP`.
- The [seating archive](eml/eml_seating_archive_1m.pdf) contains two anonymized
  messages from a public email corpus and passes the same checks as the
  primary set.
- The [Planning Meeting collection](eml/eml_planning_meeting_archive_1c.pdf)
  contains the two fictional messages used in the Main README screenshots.

## Source files

- EML: `in/Agenda and timeline slides.eml`, `in/eml_01_403.eml`.
- MSG: `in/TxtSampleEmailWithAttachment.msg`, `in/test.MSG`.
- PST: `in/quality-attached-message.pst`.
- MBOX: `in/enron-sample.mbox`, plus `in/enron.mbox` for the additional archive.

PST and MBOX single-message examples are unchanged copies of one message child
from the corresponding collection. Their manifests identify that child.
Retained-source PST and MBOX archives and collections embed the complete
original mailbox. Isolated profiles omit the source bytes. The small PST
contains seven messages.

Each format’s `manifest.json` records hashes, inputs, creator/validator builds,
configuration, processing limits and validation results. Original input hashes
were checked before and after regeneration. The PDF creator identity is
Thinkbox.DIGITAL.

Conversion logs and standalone Java reports are retained in local verification
records. These automated checks do not constitute independent certification.
The [historical Arlington results](../docs/ARLINGTON_VALIDATION.md) refer to
earlier generated PDFs.

Use `scripts/regenerate_email_samples.py` for the 24 primary examples. Set
`EAPDF_CONFIG` to a configuration with the optional features listed above off.
The retained EML archive contains a byte-for-byte copy of `eml_01_403.eml`.
Verify that input against the EML manifest before running the generator.
The script stages work in `/tmp` and replaces the primary set after validation.
