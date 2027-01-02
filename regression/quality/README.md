# Public conversion acceptance corpus

These cases use already tracked real inputs under `in/`. Source expectations were retained from the independently reviewed November 2,
2026 corpus. The gate never updates source expectations or visual baselines.

On November 7, all seven raster pages were compared against the prior baselines.
Two attachment pages were byte-identical. Five pages changed with accessibility
enabled (including bold Folder labels and small header-layout changes) and the
beta.17 version banner. Source headers, complete MBOX bodies, attachment bytes,
page counts and Java validation passed unchanged. The reviewed current images
are the public baseline; the prior suite used accessibility disabled. This is
visual regression evidence, not an accessibility certification.

For beta.18, the two attachment-page baselines were reviewed again: the
user-requested removal of the "Original email attachments are available from"
sentence moves the retained source notice and attachment links upward by one
line. Attachment names/bytes and source expectations are unchanged. This gate
explicitly enables finding-aid pages to retain that existing regression coverage;
normal conversion defaults remain disabled. No visual threshold was relaxed.

- EML: Python email parsing checks headers, original bytes, attachment hashes and body text.
- MSG: independent olefile parsing checks transport/native fields and attachment bytes.
- MBOX: Python mailbox and email parsing checks both Enron messages, their RFC822 copies, and the retained original mailbox bytes.
- Java validation must establish both EA-PDF and PDF/A PASS; source hashes and publication receipts must agree.
- Existing raster baselines use the pinned PyMuPDF version. A difference requires review.

This subset does not restore private corpus or PST visual acceptance. Synthetic
security regressions live separately in `regression/`. Conversion uses accessibility
features, disables optional PREMIS, and bounds processing to two jobs.

On November 14, PyMuPDF 2.1 was checked against 1.25.5 using the same six
baseline PDF pages. Every pixel matched, so the existing reference images and
comparison threshold are unchanged. The renderer pin and supported import were updated.

On November 21, the bundled DejaVu Sans change was reviewed on all six pages.
The new font changes text widths and some header wrapping, with 0.889% to
9.286% of pixels differing at the gate's per-pixel threshold. Page counts,
source and attachment checks, and Java EA-PDF and PDF/A validation passed.
The reviewed DejaVu Sans images are the new reference pages. The rasterizer,
visual threshold, and source expectations stay the same.

For EA-PDF Main 2.4.0-beta.6, the EML and MSG first pages and both MBOX
pages were reviewed side by side. Header spacing and line wrapping changed,
with 2.144% to 7.085% of pixels differing. The two attachment pages had no
changes at the comparison threshold. All source and attachment fidelity,
page-count, and standalone Java validation checks passed. The four reviewed
reference images use the existing rasterizer and comparison threshold.

For EA-PDF Main 2.7.0-beta.7, PyMuPDF 2.2 rendered the public six-page suite.
The compact conversion notice changed 7.766% of the first MSG page. The
second page and the EML and MBOX pages matched the existing images at the
gate’s per-pixel threshold. The reviewed MSG first page is the updated
baseline. The page counts and original email, mailbox, and attachment bytes
passed their separate checks.

On January 1, 2027, PyMuPDF 2.1, 2.2, and 2.3 produced identical pixels on
all six pages of the retained EA-PDF Main 2.8.0-beta.3 acceptance PDFs.
