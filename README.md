# EA-PDF Main

> [!NOTE]
> **This code was developed with AI.**

**Your email—complete, authentic, accessible, structured.**

[EA-PDF](https://pdfa.org/download-area/specifications/EA-PDF-v1.pdf) is a specification for archiving email in PDF/A. It supports individual messages, combined archives and collections, with attachments, email metadata and optional original source messages.

Turn saved emails and mailboxes into PDFs you can read, search and archive. Supports EML, MSG, PST, MBOX and Gmail.

[User manual](docs/manual/user-manual.html) · [PDF manual](docs/EA-PDF_User_Manual.pdf) · [EA-PDF Main 2.8.0-beta.4 downloads](https://github.com/thinkbox-digital/eapdf/releases/tag/v2.8.0-beta.4)

![EA-PDF Desktop Viewer displaying an email from the Planning Meeting 1c collection](docs/screenshots/readme-viewer-1c.png)

## Download
| Item | Use it to |
| --- | --- |
| [Creator](https://github.com/thinkbox-digital/eapdf/releases/download/v2.8.0-beta.4/emailtopdfa-2.8.0-beta.4-gui.jar) | Convert email to PDF in a desktop window. |
| [Validator](https://github.com/thinkbox-digital/eapdf/releases/download/v2.8.0-beta.4/eapdf-validator-2.8.0-beta.4.jar) | Check a PDF and save a report. |
| [Desktop Viewer 0.15.3](https://github.com/thinkbox-digital/eapdf/releases/download/v2.8.0-beta.4/eapdf-desktop-viewer-full-0.15.3.jar) | Open PDFs, browse email and attachments, and save files. |
| Full browser reader 1.25.0 for [Chromium](https://github.com/thinkbox-digital/eapdf/releases/download/v2.8.0-beta.4/eapdf-viewer-1.25.0-chromium.zip) and [Firefox](https://github.com/thinkbox-digital/eapdf/releases/download/v2.8.0-beta.4/eapdf-viewer-1.25.0-firefox.zip) | Read PDFs in your browser. |
| [Examples (ZIP)](https://thinkbox-digital.github.io/eapdf/ea-pdf-examples.zip) | Download sample EA-PDF messages, archives and collections. |

## Get started

Install a desktop version of Java 21 or later. Double-click the downloaded JAR to open the Creator, Desktop Viewer, and Validator. If an archive app opens, use **Open with** and choose Java.

Open the Creator, choose an email file or mailbox, and select where to save your PDFs. The optional **Accessibility (PDF/UA-2)** setting adds accessibility features targeting [ISO 14289-2:2024](https://www.iso.org/standard/82278.html).

To read a PDF, double-click the Desktop Viewer JAR, then choose **Open PDF…** or drag the PDF into the window. To check it, open the Validator and select the PDF.

## Choose an Output

| Format | Result |
| --- | --- |
| **1s** | One PDF per message, with its source and attachments. |
| **1m** | Two or more messages in one continuous PDF. |
| **1c** | A collection containing separately openable message PDFs. |
| **1si / 1mi / 1ci** | The same layouts with original sources and native attachment contents omitted. |

Visible text, addresses, metadata and inline images can remain in the isolated formats. Review the PDF before sharing it.
For PST, MBOX and Gmail, retained sources are exported messages. For PST and MBOX conversions to 1m or 1c, select **Embed source mailbox** or pass `--embed-source-mailbox` to include the complete original mailbox. The Creator also retains the mailbox when recovering from conversion problems. The resulting PDF may be extremely large.

All formats use PDF 2.0 / PDF/A-4f. See the [format guide](docs/manual/user-manual.html#basics).

> [!NOTE]
> EA-PDF also permits PDF 1.7 with PDF/A-3a or PDF/A-3u. Both PDF/A-3 and PDF/A-4f can embed original emails and attachments. In Main's PDF 2.0 output, the Creator links embedded files directly to the document part (`DPart`) for their email. This identifies which message owns a file even when filenames repeat. PDF/A-3 permits document-part metadata in EA-PDF, but its allowed locations for Associated Files exclude `DPart`. [EA-PDF specification §9.1](https://pdfa.org/download-area/specifications/EA-PDF-v1.pdf#page=68) · [Associated Files application note](https://pdfa.org/download-area/publications/PDF20_AN002-AF.pdf#page=7)
>
> PDF/A-4 makes XMP extension schemas optional for custom email metadata, and PDF 2.0 supports Main's optional PDF/UA-2 accessibility target. PDF/A-3 can give older tools access to basic document properties through the PDF Info dictionary. [EA-PDF specification §7.1.1](https://pdfa.org/download-area/specifications/EA-PDF-v1.pdf#page=31) · [PDF/A and PDF/UA compatibility guide](https://pdfa.org/download-area/publications/Conforming-to-both-PDFA-%26-PDFUA.pdf#page=4)

## Project documentation

- Screenshots of the [Creator](docs/screenshots/creator.png), [Validator](docs/screenshots/validator.png), [Desktop Viewer](docs/screenshots/readme-viewer-1c.png), and [browser viewer](docs/screenshots/browser-viewer.png) using the [Planning Meeting 1c collection](examples/eml/eml_planning_meeting_archive_1c.pdf)
- [Software architecture diagram (PDF)](docs/EA-PDF_Software_Architecture.pdf)
- [Configuration guide](config/README.md)

Developers can use the [technical guide](TECHNICAL_GUIDE.md).

EA-PDF project code is licensed under the [Apache License 2.0](LICENSE). See the [third-party notices](THIRD_PARTY_NOTICES.md) and [Validator notices](validator-desktop/THIRD_PARTY_NOTICES.md) for bundled components.
