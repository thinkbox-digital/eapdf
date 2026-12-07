# EA-PDF Main

Turn saved emails and mailboxes into PDFs you can read, search, and archive. The Creator supports EML, MSG, PST, MBOX, and Gmail. [EA-PDF](https://pdfa.org/download-area/specifications/EA-PDF-v1.pdf) is a specification for archiving email in PDF/A.

## Convert your first email { #get-started }

1. [Download the Creator, Validator, and Desktop Viewer](downloads.md). Install a desktop version of Java 21 or later and double-click each downloaded JAR to open it. See [installation help](manual/installation.md) if a JAR opens as an archive.
2. In the Creator's **Local Email** tab, choose one `.eml` file and a writable output folder. Keep **One PDF per email** selected, then click **Convert Local Input**. When it finishes, click **Open output folder**.
3. In the Validator, click **Browse…** and select the PDF. Check the overall result and use **Save Report…** to keep a copy.
4. In Desktop Viewer, click **Open PDF…** and select the same file. Select the email in **Messages** and use the **Files** pane to browse any attachments.

[Work from the command line](manual/command-line.md) · [Download sample PDFs](ea-pdf-examples.zip)

![EA-PDF Desktop Viewer showing an email in the Planning Meeting 1c collection](screenshots/readme-viewer-1c.png)

## Download

Find the [desktop apps and browser readers](downloads.md), or try the Desktop Viewer with the [Planning Meeting 1c collection](examples/eml/eml_planning_meeting_archive_1c.pdf).

## Choose an output

| Format | Result |
| --- | --- |
| **1s** | One PDF per message, with its source and attachments. |
| **1m** | Two or more messages in one continuous PDF. |
| **1c** | A collection containing separately openable message PDFs. |
| **1si / 1mi / 1ci** | The same layouts with source emails and native attachment contents omitted. |

Names, addresses, message text, metadata, and inline images can remain in isolated outputs. For PST, MBOX, and Gmail, retained sources are exported messages. Keep the original mailbox separately. See the [output guide](manual/basics.md) for details.

## Project documentation

[User manual](manual/user-manual.html) · [PDF manual](EA-PDF_User_Manual.pdf) · [Technical guide](https://github.com/thinkbox-digital/eapdf/blob/main/TECHNICAL_GUIDE.md)

- Screenshots of the [Creator](screenshots/creator.png), [Validator](screenshots/validator.png), [Desktop Viewer](screenshots/readme-viewer-1c.png), and [browser viewer](screenshots/browser-viewer.png)
- [Software architecture diagram (PDF)](EA-PDF_Software_Architecture.pdf)
- [Apache License 2.0](https://github.com/thinkbox-digital/eapdf/blob/main/LICENSE)
