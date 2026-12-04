"""Exercise recommendation evidence and extraction faults on exact creator PDFs."""
import json
import os
from pathlib import Path
import subprocess
import sys

from build_eapdf_rule_fixtures import fixture_variant

ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT))

def main():
    output=Path(os.environ.get('EAPDF_RECOMMENDATION_FIXTURE_DIR',ROOT/'docs/improvement/batch-06-corpus')).resolve()
    output.mkdir(parents=True,exist_ok=True)
    fixtures=ROOT/'tests/fixtures/eapdf/batch06'
    config=output/'config.json'
    config.write_text(json.dumps(dict(branding=dict(enabled=False),premis=dict(enabled=False))))
    command=['java','-Djava.awt.headless=true','-Xmx256m','-cp',os.environ['EAPDF_GENERATOR_CLASSPATH'],
             'eapdf.EmailToPDFA','--out',str(output/'seed'),str(fixtures/'source.eml')]
    process=subprocess.run(command,cwd=ROOT,env=dict(os.environ,EAPDF_CONFIG=str(config)),
                           capture_output=True,text=True,timeout=90)
    (output/'generation.log').write_text(process.stdout+process.stderr)
    assert process.returncode==0,process.stdout+process.stderr
    seeds=list((output/'seed').glob('*.pdf'))
    assert len(seeds)==1,seeds
    for form in ('tagged','untagged'):
        fixture_variant(seeds[0],output/(form+'.pdf'),
                        dict(array_form=False,mutation=None,untagged=form=='untagged'))
if __name__=='__main__':
    main()
