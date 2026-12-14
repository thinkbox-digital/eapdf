# EA-PDF Desktop Viewer

Open a local PDF with **Open PDF…**, drag a file onto the window, or pass a path
at launch. The desktop interface follows the Full extension's header, page
toolbar, adjustable panes, search panel, and footer. It uses system interface
fonts and renders PDF text at the visible size and display pixel density.
File open and save use KDialog on KDE, the desktop portal on other Linux
desktops when available, and the platform file chooser elsewhere.

When **Opening EA-PDF** appears during a slow open, click **Cancel** or press
Esc to stop. You can open another file after the viewer finishes cleaning up.

## Read and navigate

- Browse messages, expand **PDF bookmarks**, or switch to Conversations in
  the navigation pane. Messages appear oldest first, with unavailable sent
  dates at the end. Sibling folders appear alphabetically.
  Drag a divider or focus it and use Left and Right.
  Fresh layouts give each sidebar 27% of the width, matching the Full
  extension. Use **Show messages** and **Show files** to restore either
  hidden pane.
- Select a message to jump to its body pages and see its associated files.
  Use Up and Down in the message pane to open adjacent rows. In the PDF pane,
  Up and Down scroll the document. Filter by subject, sender or date using
  whole words. Click **×** to clear the filter.
  Collection rows show the sender and sent date when the collection records
  them. The filter also checks member filenames.
  **All files** restores the full file list.
- Open a collection member in the same window. Folders start collapsed.
  Opening a member reveals its containing folders while keeping the collection
  tree in place. Use **Parent** or the header path to return to the containing
  PDF at its previous scroll position. Wheel gestures at a document boundary
  can open a sibling in the same verified folder.
- Use the page number, page arrows, Fit page, Fit width or zoom percentages.
  Continuous scrolling updates the page number and active message.
  The app remembers the window bounds, pane layout, and zoom. Opening or
  saving a PDF keeps a maximized window in place.
- Open embedded PDFs, preview supported images or inert text, and save the
  original bytes of any readable asset with the eye and download icons.
  The viewer can open embedded PDFs up to 64 MiB each.
  PNG, JPEG, and GIF previews use size-limited thumbnails. GIF previews show
  the first frame. If an image cannot be previewed, use **Save Original**.
  Text previews show up to 1,000,000 bytes; use the download icon to retain
  the complete original file.
  File cards show the size in parentheses after the filename. Files with
  multiple stream variants show the size beside each variant. The card lists
  the known message subject and file description below the filename. Select a page
  number on the card to visit a recorded attachment page. Internal links can
  jump to a page or open an embedded file.
- In a PDF Portfolio, browse the file list and the selected PDF together. The reader opens the configured PDF member
  at its initial page when the Portfolio specifies one.
  Use **Details**, **Tiles**, **Folder tree**, **Filmstrip**, or **Preview and
  details**. Filter by filename and metadata, use the folder history and path,
  or move to the previous or next file. **Cover page** returns to the
  container. **Read PDF** hides the Portfolio pane.
- The left side of the status bar shows the active PDF and page, PDF format
  and version, declared profiles, and archive totals. Opening an embedded PDF
  shows separate format labels for the outer container and the member. Hover
  over a format label to see its PRONOM PUID. The right side shows the desktop
  build version. The viewer uses the PDF 1.0–1.7, PDF 2.0, PDF Portfolio, and
  PDF/UA signatures in The
  National Archives' [PRONOM DROID Signature File V125](https://pronom.nationalarchives.gov.uk/signatures/DROID_SignatureFile_V125.xml)
  ([Open Government Licence v3.0](https://www.nationalarchives.gov.uk/doc/open-government-licence/version/3/)).
  PDF/A labels and their PUIDs use the declared catalog XMP profile. An
  incrementally saved PDF can retain its original signature version.
- **Print…** opens the print dialog for the active PDF. When no printer is
  configured, it offers to save a copy of the PDF.

## Search and export

- **Search** searches this PDF or follows embedded collection PDFs under
  **All files**. Click once to open a result, or use Up and Down to open
  adjacent results. Scroll within the results to see more matches. When a
  supported embedded full-text index passes validation, the reader can use
  it for archive search.
- **Download this message** saves a standalone message or its verified body
  pages. **Export metadata…** offers configurable CSV and original XMP.
- **Export original XMP…** saves the active PDF's document metadata as an XMP
  file. Open a collection member first to export that member's metadata.
- In **Browse and export XMP streams…**, select a row to read its wrapped,
  indented XML. **Preview** opens it in a larger window. Press Esc to
  close either window. **Save ZIP…** exports the selected streams in
  their original form.
- Protected PDFs prompt for a password. PDFViewFX renders a private temporary
  working copy when a password is needed. Closing the PDF deletes that copy.

The desktop reader supports the v3 positional full-text index and falls back
to live PDF text extraction for other indexes. The extension's accessible tag
tree and specialized large-archive loading still differ.
