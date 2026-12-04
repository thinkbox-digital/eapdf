"""Ordered source-header evidence with independently declared expected outcomes."""
import json
import os
from pathlib import Path
import subprocess

from build_eapdf_header_inventory_fixtures import ROOT, variant


def main():
    output=Path(os.environ.get('EAPDF_HEADER_OCCURRENCE_FIXTURE_DIR',ROOT/'docs/improvement/batch-09-corpus')).resolve()
    output.mkdir(parents=True,exist_ok=True)
    inputs=ROOT/'tests/fixtures/eapdf/batch09'
    cases=json.loads((inputs/'cases.json').read_text())
    config=output/'config.json'
    config.write_text(json.dumps(dict(branding=dict(enabled=False),premis=dict(enabled=False),findingAid=dict(pdfEnabled=False))))
    seeds={}
    for kind,profile in sorted({(case['source'],case['profile']) for case in cases}):
        path=output/'seed'/kind/profile/'archive.pdf'
        command=['java','-Djava.awt.headless=true','-Xmx256m','-cp',os.environ['EAPDF_GENERATOR_CLASSPATH'],
                 'eapdf.EmailToPDFA','--out',str(path.parent),'--archive-profile',profile,'--archive-output',str(path),str(inputs/kind)]
        process=subprocess.run(command,cwd=ROOT,env=dict(os.environ,EAPDF_CONFIG=str(config)),capture_output=True,text=True,timeout=90)
        (output/f'generation-{kind}-{profile}.log').write_text(process.stdout+process.stderr)
        assert process.returncode==0,process.stdout+process.stderr
        seeds[kind,profile]=path
    for case in cases:
        pdf=output/(case['id']+'.pdf')
        variant(seeds[case['source'],case['profile']],pdf,case)
        print(pdf.name, flush=True)


if __name__=='__main__':main()
