"""Build small EA-PDF 1.0 controls directly as PDF objects with pikepdf/libqpdf.

The fixtures use synthetic empty-body messages and the structure, DPart, XMP,
and collection requirements in the bundled EA-PDF 1.0 specification.
"""
import hashlib
from pathlib import Path
from xml.sax.saxutils import escape

from pikepdf import Array, Dictionary, Name, NameTree, Pdf, String

ICC = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/sRGB.icc'
FONT = ICC.with_name('DejaVuSansMono.ttf')
PDF_DATE = "D:20261110100000+00'00'"


def guid(number):
    return f'uuid:00000000-0000-4000-8000-{number:012d}'


def message_id(number):
    return f'<fixture-{number}@example.invalid>'


def source(number):
    return (
        f'From: sender@example.invalid\r\nTo: reader@example.invalid\r\n'
        f'Date: Tue, 10 Nov 2026 10:00:00 +0000\r\n'
        f'Subject: Fixture {number}\r\nMessage-ID: {message_id(number)}\r\n'
        'Content-Type: text/plain\r\n\r\n'
    ).encode('ascii')


def xmp_record(fields):
    return ('<rdf:li rdf:parseType="Resource">' + ''.join(
        f'<mail:{name}>{escape(str(value))}</mail:{name}>' for name, value in fields.items()
    ) + '</rdf:li>')


def email_record(number):
    scalar = xmp_record({
        'Mail_GUID': guid(number), 'messageid': message_id(number), 'Subject': f'Fixture {number}',
        'Raw-From': 'sender@example.invalid', 'Raw-To': 'reader@example.invalid',
        'Sent': '2026-11-10T10:00:00Z', 'SizeInBytes': len(source(number)), 'NumberAttachments': 0,
    })
    addresses = ''.join(
        f'<mail:{field}><rdf:Seq><rdf:li><rdf:Description foaf:mbox="mailto:{address}@example.invalid"/>'
        f'</rdf:li></rdf:Seq></mail:{field}>'
        for field, address in [('From', 'sender'), ('To', 'reader')]
    )
    return scalar.removesuffix('</rdf:li>') + addresses + '</rdf:li>'


def metadata(profile, numbers):
    emails = ''.join(email_record(number) for number in numbers)
    assets = '' if profile.endswith('i') else ''.join(xmp_record({
        'Filename': f'source-{number}.eml', 'SizeInBytes': len(source(number)),
        'ContentType': 'message/rfc822', 'Checksum': hashlib.md5(source(number)).hexdigest(),
        'NumberMessages': 1,
    }) for number in numbers)
    return f'''<?xpacket begin="\ufeff" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/">
 <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
  <rdf:Description rdf:about=""
      xmlns:dc="http://purl.org/dc/elements/1.1/"
      xmlns:pdf="http://ns.adobe.com/pdf/1.3/"
      xmlns:xmp="http://ns.adobe.com/xap/1.0/"
      xmlns:pdfaid="http://www.aiim.org/pdfa/ns/id/"
      xmlns:pdfmail="http://www.pdfa.org/eapdf/"
      xmlns:pdfmailid="http://www.pdfa.org/eapdf/ns/id/"
      xmlns:pdfmailmeta="http://www.pdfa.org/eapdf/ns/meta/"
      xmlns:mail="http://www.pdfa.org/eapdf/ns/meta/"
      xmlns:foaf="http://xmlns.com/foaf/0.1/"
      xmlns:pdfd="http://pdfa.org/declarations/">
   <dc:format>application/pdf</dc:format>
   <dc:creator><rdf:Seq><rdf:li>Release fixture</rdf:li></rdf:Seq></dc:creator>
   <dc:title><rdf:Alt><rdf:li xml:lang="x-default">Release fixture</rdf:li></rdf:Alt></dc:title>
   <pdf:Producer>Independent release fixture</pdf:Producer>
   <pdf:Keywords>EA-PDF</pdf:Keywords>
   <xmp:CreateDate>2026-11-10T10:00:00Z</xmp:CreateDate>
   <xmp:MetadataDate>2026-11-10T10:00:00Z</xmp:MetadataDate>
   <pdfaid:part>4</pdfaid:part><pdfaid:rev>2020</pdfaid:rev><pdfaid:conformance>F</pdfaid:conformance>
   <pdfmailid:version>1</pdfmailid:version><pdfmailid:rev>2024</pdfmailid:rev>
   <pdfmailid:conformance>{profile}</pdfmailid:conformance>
   <pdfd:declarations><rdf:Bag><rdf:li rdf:parseType="Resource">
    <pdfd:conformsTo>https://pdfa.org/declarations#iso32005</pdfd:conformsTo>
    <pdfd:claimData><rdf:Bag><rdf:li rdf:parseType="Resource">
     <pdfd:claimBy>Release fixture</pdfd:claimBy><pdfd:claimDate>2026-11-10</pdfd:claimDate>
    </rdf:li></rdf:Bag></pdfd:claimData>
   </rdf:li></rdf:Bag></pdfd:declarations>
   <mail:email><rdf:Bag>{emails}</rdf:Bag></mail:email>
   <mail:assets><rdf:Bag>{assets}</rdf:Bag></mail:assets>
   <mail:attachments><rdf:Bag/></mail:attachments>
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>
<?xpacket end="w"?>'''.encode()


def file_spec(pdf, name, data, media_type, relationship):
    stream = pdf.make_stream(data)
    stream.Type = Name.EmbeddedFile
    stream.Subtype = Name('/' + media_type)
    stream.Params = Dictionary(Size=len(data), CheckSum=String(hashlib.md5(data).digest()),
                               ModDate=PDF_DATE)
    return pdf.make_indirect(Dictionary(Type=Name.Filespec, F=name, UF=name,
                                        AFRelationship=Name('/' + relationship),
                                        EF=Dictionary(F=stream, UF=stream)))


def structure_element(pdf, parent, role, namespace, **attributes):
    element = pdf.make_indirect(Dictionary(Type=Name.StructElem, S=Name('/' + role),
                                           P=parent, NS=namespace, K=Array()))
    if attributes:
        element.A = Dictionary(O=Name.UserProperties, P=Array(
            [Dictionary(N=key, V=value) for key, value in attributes.items()]))
    parent.K.append(element)
    return element


def dpart(pdf, parent, **properties):
    item = pdf.make_indirect(Dictionary(Type=Name.DPart, Parent=parent))
    if properties:
        item.DPM = Dictionary(**properties)
    return item


def fixture_font(pdf):
    # DejaVu Sans Mono uses a fixed 1233/2048 em advance for printable ASCII.
    data = FONT.read_bytes()
    font_file = pdf.make_stream(data)
    font_file.Length1 = len(data)
    descriptor = pdf.make_indirect(Dictionary(
        Type=Name.FontDescriptor, FontName=Name.DejaVuSansMono, Flags=33,
        FontBBox=Array([-559, -375, 718, 1028]), ItalicAngle=0, Ascent=928,
        Descent=-236, CapHeight=729, StemV=80, FontFile2=font_file,
    ))
    return pdf.make_indirect(Dictionary(
        Type=Name.Font, Subtype=Name.TrueType, BaseFont=Name.DejaVuSansMono,
        FirstChar=32, LastChar=126, Widths=Array([602] * 95), Encoding=Name.WinAnsiEncoding,
        FontDescriptor=descriptor,
    ))


def add_pages(pdf, numbers, container):
    root = pdf.Root
    standard = pdf.make_indirect(Dictionary(Type=Name.Namespace, NS='http://iso.org/pdf2/ssn'))
    legacy = pdf.make_indirect(Dictionary(Type=Name.Namespace, NS='http://iso.org/pdf/ssn'))
    roles = Dictionary(Mail_ContentSet=Array([Name.Art, legacy]),
                       Mail_Message=Array([Name.Document, standard]))
    mail = pdf.make_indirect(Dictionary(Type=Name.Namespace, NS='https://pdfa.org/ns/ea-pdf/mail-1',
                                       RoleMapNS=roles))
    tree = pdf.make_indirect(Dictionary(Type=Name.StructTreeRoot, K=Array(),
                                         Namespaces=Array([standard, legacy, mail])))
    root.StructTreeRoot = tree
    tree.RoleMap = Dictionary(Mail_Message=Name.Document, Mail_ContentSet=Name.Art)
    document = structure_element(pdf, tree, 'Document', standard)
    root.MarkInfo = Dictionary(Marked=True, UserProperties=True)
    root.DPartRoot = pdf.make_indirect(Dictionary(Type=Name.DPartRoot))
    top = dpart(pdf, root.DPartRoot)
    root.DPartRoot.DPartRootNode = top
    top.DParts = Array([Array()])
    parents = Array()
    font = fixture_font(pdf)
    with pdf.open_outline() as outlines:
        for index, number in enumerate([None] if container else numbers):
            page = pdf.add_blank_page()
            page.StructParents = index
            page.Tabs = Name.S
            outlines.add('Front matter' if container else f'Fixture {number}', index)
            content_type = 'FrontMatter' if container else 'BodyRendering'
            attributes = {'Mail_ContentSetType': content_type}
            part_attributes = {'Mail_ContentSetType': Name('/' + content_type),
                               'Mail_Desc': 'Collection front matter' if container else 'Message body'}
            struct_parent, part_parent = document, top
            if not container:
                message = {'Mail_GUID': guid(number), 'Mail_MessageID': message_id(number)}
                struct_parent = structure_element(pdf, document, 'Mail_Message', mail, **message)
                part_parent = dpart(pdf, top, **message)
                top.DParts[0].append(part_parent)
                part_parent.DParts = Array([Array()])
                attributes['Mail_Subtype'] = 'text/plain'
                part_attributes['Mail_Subtype'] = Name('/text/plain')
            leaf = dpart(pdf, part_parent, **part_attributes)
            part_parent.DParts[0].append(leaf)
            leaf.Start = page.obj
            page.DPart = leaf
            content = structure_element(pdf, struct_parent, 'Mail_ContentSet', mail, **attributes)
            paragraph = structure_element(pdf, content, 'P', standard)
            paragraph.K = 0
            paragraph.Pg = page.obj
            parents.extend([index, Array([paragraph])])
            lines = ['Collection front matter'] if container else [
                'From: sender@example.invalid', 'To: reader@example.invalid',
                f'Subject: Fixture {number}', f'Message-ID: {message_id(number)}',
                'Date: 2026-11-10T10:00:00Z',
            ]
            commands = '\n'.join(f'<{line.encode("ascii").hex()}> Tj T*' for line in lines)
            page.Resources = Dictionary(Font=Dictionary(Fixture=font))
            page.Contents = pdf.make_stream(
                f'/P <</MCID 0>> BDC BT /Fixture 10 Tf 14 TL 30 700 Td\n{commands}\nET EMC'.encode()
            )
    tree.ParentTree = pdf.make_indirect(Dictionary(Nums=parents))
    tree.ParentTreeNextKey = len(pdf.pages)


def build(path, profile, numbers, children=()):
    container = profile.startswith('c')
    with Pdf.new() as pdf:
        root = pdf.Root
        root.Lang = 'en'
        root.Metadata = pdf.make_stream(metadata(profile, numbers))
        root.Metadata.Type = Name.Metadata
        root.Metadata.Subtype = Name.XML
        intent = pdf.make_stream(ICC.read_bytes())
        intent.N = 3
        root.OutputIntents = Array([Dictionary(Type=Name.OutputIntent, S=Name.GTS_PDFA1,
                                               OutputConditionIdentifier='sRGB', DestOutputProfile=intent)])
        mode = Name.UseAttachments if container else Name.UseOutlines
        root.PageMode = mode
        root.ViewerPreferences = Dictionary(NonFullScreenPageMode=mode, DisplayDocTitle=True)
        add_pages(pdf, numbers, container)
        specs = {}
        if not profile.endswith('i'):
            for number in numbers:
                name = f'source-{number}.eml'
                specs[name] = file_spec(pdf, name, source(number), 'message/rfc822', 'Source')
        if container:
            schema = Dictionary({
                "/" + key: Dictionary(N=key, Subtype=Name('/' + subtype))
                for key, subtype in [('To', 'S'), ('From', 'S'), ('Sent', 'D'), ('Subject', 'S'),
                                     ('Message-ID', 'S'), ('Cc', 'S'), ('Bcc', 'S'),
                                     ('Size', 'Size'), ('Attachments', 'N')]
            })
            root.Collection = Dictionary(Type=Name.Collection, View=Name.T, Schema=schema)
            for number, child in zip(numbers, children, strict=True):
                name = f'child-{number}.pdf'
                spec = file_spec(pdf, name, child.read_bytes(), 'application/pdf', 'Data')
                spec.CI = Dictionary(Type=Name.CollectionItem)
                specs[name] = spec
        names = NameTree.new(pdf)
        names.obj.Names = Array()
        for name, spec in sorted(specs.items()):
            names[name] = spec
        root.Names = Dictionary(EmbeddedFiles=names.obj)
        if specs:
            root.AF = Array(list(specs.values()))
        save(pdf, path)


def save(pdf, path):
    pdf.save(path, force_version='2.0', fix_metadata_version=False, deterministic_id=True)


def build_controls(directory):
    for profile in ('s', 'si'):
        for number in (1, 2):
            build(directory / f'{profile}-{number}.pdf', profile, (number,))
    for profile in ('m', 'mi'):
        build(directory / f'{profile}.pdf', profile, (1, 2))
    for profile in ('c', 'ci'):
        child_profile = 's' + profile[1:]
        build(directory / f'{profile}.pdf', profile, (1, 2),
              [directory / f'{child_profile}-{number}.pdf' for number in (1, 2)])


def change_xmp(pdf, old, new):
    packet = pdf.Root.Metadata.read_bytes()
    if packet.count(old) != 1:
        raise ValueError(f'Expected one XMP mutation target: {old!r}')
    pdf.Root.Metadata.write(packet.replace(old, new))


def replace_member(pdf, spec, data):
    replacement = file_spec(pdf, str(spec.UF), data, 'application/pdf', 'Data')
    spec.EF = replacement.EF


def build_corruptions(directory):
    with Pdf.open(directory / 's-1.pdf') as pdf:
        change_xmp(pdf, b'<pdfmailid:conformance>s</pdfmailid:conformance>',
                   b'<pdfmailid:conformance rdf:resource="s"/>')
        save(pdf, directory / 's-invalid-declaration.pdf')
    with Pdf.open(directory / 's-1.pdf') as pdf:
        del pdf.Root.AF
        save(pdf, directory / 's-missing-source-association.pdf')
    with Pdf.open(directory / 'm.pdf') as pdf:
        del NameTree(pdf.Root.Names.EmbeddedFiles)['source-1.eml']
        save(pdf, directory / 'm-missing-name-tree-entry.pdf')
    with Pdf.open(directory / 'ci.pdf') as pdf:
        names = NameTree(pdf.Root.Names.EmbeddedFiles)
        removed = names['child-1.pdf'].objgen
        del names['child-1.pdf']
        pdf.Root.AF = Array([spec for spec in pdf.Root.AF if spec.objgen != removed])
        save(pdf, directory / 'ci-missing-member.pdf')
    with Pdf.open(directory / 'si-1.pdf') as pdf:
        change_xmp(pdf, b'<pdfmailid:version>1</pdfmailid:version>',
                   b'<pdfmailid:version>2</pdfmailid:version>')
        save(pdf, directory / 'wrong-type-child.pdf')
    with Pdf.open(directory / 'si-1.pdf') as pdf:
        pdf.Root.ViewerPreferences.DisplayDocTitle = False
        save(pdf, directory / 'invalid-child.pdf')
    for variant in ('wrong-type', 'invalid'):
        with Pdf.open(directory / 'ci.pdf') as pdf:
            spec = NameTree(pdf.Root.Names.EmbeddedFiles)['child-1.pdf']
            replace_member(pdf, spec, (directory / f'{variant}-child.pdf').read_bytes())
            save(pdf, directory / f'ci-{variant}-child.pdf')
