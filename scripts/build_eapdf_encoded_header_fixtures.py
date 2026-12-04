"""Expected source decoding failures remain local recommendation evidence."""
import json
import os
from pathlib import Path
import subprocess

import pikepdf
from build_eapdf_header_inventory_fixtures import ROOT, variant, structure_elements, properties


def main():
    output=Path(os.environ.get('EAPDF_ENCODED_HEADER_FIXTURE_DIR',ROOT/'docs/improvement/batch-10-corpus')).resolve()
    output.mkdir(parents=True,exist_ok=True)
    inputs=ROOT/'tests/fixtures/eapdf/batch10'
    config=output/'config.json'
    config.write_text(json.dumps(dict(branding=dict(enabled=False),premis=dict(enabled=False),findingAid=dict(pdfEnabled=False))))
    for case in json.loads((inputs/'cases.json').read_text()):
        seed=output/'seed'/case['id']/'archive.pdf'
        command=['java','-Djava.awt.headless=true','-Xmx256m','-cp',os.environ['EAPDF_GENERATOR_CLASSPATH'],
                 'eapdf.EmailToPDFA','--out',str(seed.parent),'--archive-profile',case['profile'],
                 '--archive-output',str(seed),str(inputs/case['id'])]
        process=subprocess.run(command,cwd=ROOT,env=dict(os.environ,EAPDF_CONFIG=str(config)),capture_output=True,text=True,timeout=90)
        (output/f"generation-{case['id']}.log").write_text(process.stdout+process.stderr)
        assert process.returncode==0,process.stdout+process.stderr
        staged=output/(case['id']+'-staged.pdf')
        guids=variant(seed,staged,dict(mutation='none'))
        pdf=output/(case['id']+'.pdf')
        with pikepdf.Pdf.open(staged) as document:
            if 'value' in case:
                owner=next(element for element in structure_elements(document) if str(element.S)=='/Mail_Message' and
                    any(str(prop.N)=='Mail_GUID' and str(prop.V)==guids['Inventory Alpha'] for prop in properties(element)))
                properties(owner).append(pikepdf.Dictionary(N='Mail_X-Project',V=case['value']))
            document.save(pdf)
        staged.unlink()
        print(pdf.name, flush=True)


if __name__=='__main__':main()
