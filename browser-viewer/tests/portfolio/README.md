# Portfolio classification corpus

`npm run test:portfolio` discovers every PDF in this directory. The shared
Chromium and Firefox check compares the discovered filenames with
[manifest.json](manifest.json), opens each file through the viewer, and asserts
its classification. It also opens the two existing EA-PDFs referenced in the
manifest. It logs each assertion and records the results in
`test-results/portfolio-additional-chromium.json` or
`test-results/portfolio-additional-firefox.json`. Required samples are local
and the tests use the checked-in bytes. Firefox runs the check with `M5_UI=1`.

## Catalog inspection

The following results were checked with pikepdf 10.18.2 by resolving the PDF
trailer’s catalog, examining collection and file dictionaries and reading the
identification metadata. The browser uses its own PDF.js parser.

| Fixture | PDF version | Expected | Catalog and file evidence |
| --- | --- | --- | --- |
| `adobe-acrobat-8-package.pdf` | 1.7 | `portfolio` | Catalog `/Collection` with tiled view, schema, sort by `/Index`, and initial member `PDF1.pdf`. Two embedded files. |
| `collection-pdf20.pdf` | 2.0 | `portfolio` | Indirect catalog `/Collection` with numeric `/Score` schema, descending sort, and initial member `alpha.txt`. Two embedded files. |
| `embedded-attachment.pdf` | 1.7 | `pdf` | `/Names /EmbeddedFiles` contains `note.txt`. Catalog has no `/Collection` or `/AF`. |
| `page-only-collection.pdf` | 1.7 | `pdf` | The page contains a `/Collection` entry. The catalog has no such entry. |
| `pdf-association-cheat-sheets.pdf` | 1.7 | `portfolio` | Catalog `/Collection` with tiled view, folders, navigator, schema, sort, and initial member `<0>Basics.pdf`. Nine embedded files. |
| `plain.pdf` | 1.7 | `pdf` | One blank page. No catalog `/Collection`, embedded-file name tree, or associated files. |
| `Portfolio-in-name-and-title.pdf` | 1.7 | `pdf` | The filename and document information title contain “Portfolio”. The catalog has no `/Collection`. |
| `verapdf-4f-associated.pdf` | 2.0 | `pdf` | PDF/A identification declares part 4 and conformance F. The catalog has `/AF` and an embedded-file name tree, with no `/Collection`. |
| `eml_sample_1s.pdf` | 2.0 | `eapdf` | EA-PDF 1, revision 2024, profile `s`. A preserved email source and a native attachment. No catalog `/Collection`. |
| `eml_sample_1c.pdf` | 2.0 | `eapdf` | EA-PDF 1, revision 2024, profile `c`. Catalog `/Collection`, two member EA-PDFs and their source messages. EA-PDF wins classification and opens in email navigation. |

The EA-PDF collection expectation follows the documented Full viewer routing.
[Architecture guide](../../../docs/ARCHITECTURE.md)

Regenerate the five synthetic PDFs with
`python3 -B tests/portfolio/make-controls.py` from `browser-viewer/`, using
pikepdf from [the reference requirements](../../reference/requirements.txt).
The generator uses fixed inputs and deterministic PDF IDs.

## External fixtures

Each sample is included byte for byte. The manifest records source URLs,
producers where known, redistribution terms, byte sizes and SHA-256 checksums.

- **Apache PDFBox `testPDFPackage.pdf`** was authored in Adobe Acrobat 8.1.
  Distributed with Apache PDFBox under Apache 2.0. Copyright 2014 The Apache
  Software Foundation. This product includes software developed at The Apache
  Software Foundation. See the [repository license](../../../LICENSE) and the
  [upstream PDFBox notice](https://github.com/apache/pdfbox/blob/2eae811cdaa762e897b2b9c15bb5fe4cabcb3e2a/NOTICE.txt).
- **PDF Cheat Sheets portable collection** by the PDF Association is covered by
  the site’s CC BY 4.0 terms. The copy was already available as an optional local
  sample. [Publisher release](https://pdfa.org/new-and-updated-pdf-cheat-sheets/),
  [site terms](https://pdfa.org/imprint/),
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
- **veraPDF test suite 6-9-t01-pass-a.pdf** is a PDF/A-4f conformance fixture
  from the veraPDF Corpus, distributed under CC BY 4.0.
  [Corpus license](https://github.com/veraPDF/veraPDF-corpus/blob/bb75f4f0073d9350dfd058c0162a367e6fadf25e/README.md),
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

The checked-in external Portfolios are PDF 1.7. PDF 2.0 Portfolio coverage is
synthetic. Foxit and Nitro Portfolios can still run through the optional local
sample checks. Their redistribution terms were unavailable for this corpus.
