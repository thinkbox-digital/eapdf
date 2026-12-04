"""Read PDF objects and metadata in local fixture builders."""

from hashlib import md5
from io import BytesIO
from xml.etree import ElementTree as ET

import pikepdf

NS_RDF = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#'
NS_DC = 'http://purl.org/dc/elements/1.1/'
NS_PDF = 'http://ns.adobe.com/pdf/1.3/'
NS_XMP = 'http://ns.adobe.com/xap/1.0/'
NS_PDFMAIL = 'http://www.pdfa.org/eapdf/'
NS_PDFMAILID = 'http://www.pdfa.org/eapdf/ns/id/'
NS_PDFMAILMETA = 'http://www.pdfa.org/eapdf/ns/meta/'
NS_PDFD = 'http://pdfa.org/declarations/'
ISO32005_IDENTIFIER = 'https://pdfa.org/declarations#iso32005'


def qn(namespace, tag):
    return f'{{{namespace}}}{tag}'


def local(tag):
    return tag.rsplit('}', 1)[-1]


def safe_name(value):
    return str(value).removeprefix('/') if value is not None else ''


def objgen(value):
    return value.objgen if value is not None else None


def md5hex(data):
    return md5(data).hexdigest()


def read_metadata_stream(pdf):
    return pdf.Root.Metadata.read_bytes()


def parse_xmp(data):
    events = ET.iterparse(BytesIO(data), events=('start-ns',))
    namespaces = dict(value for _, value in events)
    return events.root, namespaces


def xmp_descriptions(root):
    return root.findall('.//' + qn(NS_RDF, 'RDF') + '/' + qn(NS_RDF, 'Description')) or root.findall(qn(NS_RDF, 'Description'))


def xmp_records(root, property_name):
    path = './/' + qn(NS_PDFMAILMETA, property_name) + '/' + qn(NS_RDF, 'Bag') + '/' + qn(NS_RDF, 'li')
    for record in root.findall(path):
        description = record.find(qn(NS_RDF, 'Description'))
        fields = record if description is None else description
        yield {local(key): value for key, value in fields.attrib.items()} | {
            local(field.tag): field.text for field in fields
        }


def flatten_email_records(root):
    emails = list(xmp_records(root, 'email'))
    for email in emails:
        if 'Message-ID' in email:
            email.setdefault('messageid', email['Message-ID'])
    return emails


def flatten_attachments(root):
    return list(xmp_records(root, 'attachments'))


def array_members(value):
    if isinstance(value, pikepdf.Array):
        for item in value:
            yield from array_members(item)
    elif value is not None:
        yield value


def get_dpart_nodes(pdf):
    root = pdf.Root.get('/DPartRoot')
    top = root.get('/DPartRootNode') if root is not None else None
    nodes = []

    def visit(node, parent):
        children = list(array_members(node.get('/DParts')))
        nodes.append(dict(node=node, objgen=objgen(node), parent=parent, parent_objgen=objgen(parent),
                          dpm={safe_name(key): value for key, value in node.get('/DPM', {}).items()},
                          start=node.get('/Start'), end=node.get('/End'), child_count=len(children)))
        for child in children:
            visit(child, node)

    if top is not None:
        visit(top, None)
    return root, top, nodes


def struct_children(element):
    return [child for child in array_members(element.get('/K'))
            if isinstance(child, pikepdf.Dictionary) and '/S' in child]


def structure_elements(element):
    yield element
    for child in struct_children(element):
        yield from structure_elements(child)


def user_properties(element):
    for attributes in array_members(element.get('/A')):
        if isinstance(attributes, pikepdf.Dictionary) and attributes.get('/O') == pikepdf.Name.UserProperties:
            yield from attributes.get('/P', [])


def file_spec(spec):
    variants = spec.get('/EF', {})
    stream = next((variants[key] for key in ('/UF', '/F', '/Unix', '/DOS', '/Mac') if key in variants), None)
    data = stream.read_bytes() if stream is not None else b''
    return dict(objgen=objgen(spec), ef_objgen=objgen(stream), bytes=data, size=len(data), md5=md5hex(data),
                filename=str(spec.get('/F', '')), ufilename=str(spec.get('/UF', '')),
                afrelationship=safe_name(spec.get('/AFRelationship')),
                subtype=safe_name(stream.get('/Subtype')) if stream is not None else '',
                media_type_parameters=str(stream.get('/Mail_MediaTypeParameters', '')) if stream is not None else '')


def get_embedded_files(pdf):
    tree = pdf.Root.get('/Names', {}).get('/EmbeddedFiles')
    return [file_spec(spec) for _, spec in pikepdf.NameTree(tree).items()] if tree is not None else []


def get_af_specs(pdf):
    return [file_spec(spec) for spec in pdf.Root.get('/AF', [])]


def collect_file_attachment_annotations(pdf):
    return [dict(objgen=objgen(annotation), fs_objgen=objgen(annotation.FS), file=file_spec(annotation.FS))
            for page in pdf.pages for annotation in page.get('/Annots', [])
            if annotation.get('/Subtype') == pikepdf.Name.FileAttachment and '/FS' in annotation]


def embedded_file_candidates(pdf, embedded, catalog_af):
    by_spec = {}
    for item in embedded + catalog_af:
        by_spec.setdefault(item['objgen'], item)
    for annotation in collect_file_attachment_annotations(pdf):
        item = annotation['file']
        by_spec.setdefault(item['objgen'], item)
    pending = [pdf.Root]
    seen = set()
    while pending:
        obj = pending.pop()
        if not isinstance(obj, (pikepdf.Dictionary, pikepdf.Stream, pikepdf.Array)):
            continue
        if obj.is_indirect:
            if obj.objgen in seen:
                continue
            seen.add(obj.objgen)
        if isinstance(obj, pikepdf.Array):
            pending.extend(obj)
        else:
            files = obj.get('/AF')
            if isinstance(files, pikepdf.Array):
                for spec in files:
                    if isinstance(spec, pikepdf.Dictionary) and spec.objgen not in by_spec:
                        by_spec[spec.objgen] = file_spec(spec)
            pending.extend(obj.values())
    return list(by_spec.values())
