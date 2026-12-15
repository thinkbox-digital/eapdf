# EA-PDF Main

> [!NOTE]
> **This code was developed with AI.**

**Your email—complete, authentic, accessible, structured.**

[EA-PDF](https://pdfa.org/download-area/specifications/EA-PDF-v1.pdf) is a specification for archiving email in PDF/A. It supports individual messages, combined archives and collections, with attachments, email metadata and optional original source messages.

Turn saved emails and mailboxes into PDFs you can read, search and archive. Supports EML, MSG, PST, MBOX and Gmail.

[User manual](docs/manual/user-manual.html) · [PDF manual](docs/EA-PDF_User_Manual.pdf) · [EA-PDF Main 2.8.0-beta.2 downloads](https://github.com/thinkbox-digital/eapdf/releases/tag/v2.8.0-beta.2)

![EA-PDF Desktop Viewer displaying an email from the Planning Meeting 1c collection](docs/screenshots/readme-viewer-1c.png)

## Download
| Item | Use it to |
| --- | --- |
| [Creator](https://github.com/thinkbox-digital/eapdf/releases/download/v2.8.0-beta.2/emailtopdfa-2.8.0-beta.2-gui.jar) | Convert email to PDF in a desktop window. |
| [Validator](https://github.com/thinkbox-digital/eapdf/releases/download/v2.8.0-beta.2/eapdf-validator-2.8.0-beta.2.jar) | Check a PDF and save a report. |
| [Desktop Viewer 0.15.1](https://github.com/thinkbox-digital/eapdf/releases/download/v2.8.0-beta.2/eapdf-desktop-viewer-full-0.15.1.jar) | Open PDFs, browse email and attachments, and save files. |
| Full browser reader 1.23.0 for [Chromium](https://github.com/thinkbox-digital/eapdf/releases/download/v2.8.0-beta.2/eapdf-viewer-1.23.0-chromium.zip) and [Firefox](https://github.com/thinkbox-digital/eapdf/releases/download/v2.8.0-beta.2/eapdf-viewer-1.23.0-firefox.zip) | Read PDFs in your browser. |
| [Examples (ZIP)](https://thinkbox-digital.github.io/eapdf/ea-pdf-examples.zip) | Download sample EA-PDF messages, archives and collections. |

## Get started

Install a desktop version of Java 21 or later. Double-click the downloaded JAR to open the Creator, Desktop Viewer, and Validator. If an archive app opens, use **Open with** and choose Java.

Open the Creator, choose an email file or mailbox, and select where to save your PDFs.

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

## Project documentation

- Screenshots of the [Creator](docs/screenshots/creator.png), [Validator](docs/screenshots/validator.png), [Desktop Viewer](docs/screenshots/readme-viewer-1c.png), and [browser viewer](docs/screenshots/browser-viewer.png) using the [Planning Meeting 1c collection](examples/eml/eml_planning_meeting_archive_1c.pdf)
- [Software architecture diagram (PDF)](docs/EA-PDF_Software_Architecture.pdf)
- [Configuration guide](config/README.md)

Developers can use the [technical guide](TECHNICAL_GUIDE.md).

EA-PDF project code is licensed under the [Apache License 2.0](LICENSE). See the [third-party notices](THIRD_PARTY_NOTICES.md) and [Validator notices](validator-desktop/THIRD_PARTY_NOTICES.md) for bundled components.

<!-- Temporary README-only CI validation. -->
