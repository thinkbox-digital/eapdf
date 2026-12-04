"""Regenerate the small synthetic PDFs in the Portfolio regression corpus."""

from pathlib import Path

from pikepdf import AttachedFileSpec, Dictionary, Name, Pdf, String


HERE = Path(__file__).resolve().parent


def make(name, *, version="1.7", title=None, attachment=False, page_collection=False,
         portfolio=False):
    with Pdf.new() as pdf:
        page = pdf.add_blank_page(page_size=(320, 240))
        if title is not None:
            pdf.docinfo["/Title"] = String(title)
        if page_collection:
            page.obj["/Collection"] = Dictionary(Type=Name.Collection, View=Name.D)
        if attachment:
            spec = AttachedFileSpec(
                pdf, b"Ordinary PDF attachment\n", filename="note.txt", mime_type="text/plain",
            )
            pdf.attachments["note.txt"] = spec
            # Keep the PDF 1.7 attachment solely in the EmbeddedFiles name tree.
            del pdf.Root["/AF"]
            del spec.obj["/AFRelationship"]
        if portfolio:
            for filename, score in (("alpha.txt", 2), ("zeta.txt", 10)):
                spec = AttachedFileSpec(
                    pdf, f"{filename} attachment\n".encode("ascii"),
                    filename=filename, mime_type="text/plain",
                )
                spec.obj["/CI"] = Dictionary(Type=Name.CollectionItem, Score=score)
                pdf.attachments[filename] = spec
            pdf.Root["/Collection"] = pdf.make_indirect(Dictionary(
                Type=Name.Collection, View=Name.D, D=String("alpha.txt"),
                Schema=Dictionary(
                    Type=Name.CollectionSchema,
                    Score=Dictionary(Type=Name.CollectionField, N=String("Score"), Subtype=Name.N),
                ),
                Sort=Dictionary(Type=Name.CollectionSort, S=Name.Score, A=False),
            ))
        pdf.save(HERE / name, force_version=version, deterministic_id=True)


if __name__ == "__main__":
    make("collection-pdf20.pdf", version="2.0", portfolio=True)
    make("embedded-attachment.pdf", attachment=True)
    make("page-only-collection.pdf", page_collection=True)
    make("plain.pdf")
    make("Portfolio-in-name-and-title.pdf", title="Portfolio planning notes")
