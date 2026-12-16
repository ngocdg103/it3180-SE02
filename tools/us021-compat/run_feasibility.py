"""Run unmodified #82 sources from a scratch copy; retain failed invocations too."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

p=argparse.ArgumentParser()
p.add_argument('--port',type=int,required=True)
p.add_argument('--source',type=Path,required=True)
p.add_argument('--scratch',type=Path,required=True)
p.add_argument('--label',required=True)
a=p.parse_args()
assert a.label.replace('-','').isalnum()
w=Path(__file__).resolve().parents[2]
out=w/'docs/verification/evidence/us021-compat'/a.label
out.mkdir(parents=True,exist_ok=False)
a.scratch.mkdir(parents=True,exist_ok=False)
hashes={}
for name in ['gateway.py','schema.sql','test_mysql.py']:
    original=a.source/name
    shutil.copyfile(original,a.scratch/name)
    hashes[name]=hashlib.sha256(original.read_bytes()).hexdigest()
env=os.environ.copy()
env['ME_PORT']=str(a.port)
with (out/'run.txt').open('w',encoding='utf-8') as log:
    r=subprocess.run([sys.executable,'test_mysql.py'],cwd=a.scratch,env=env,stdout=log,stderr=subprocess.STDOUT)
report=dict(source_head='1bea0a8a21bbb52a151455a30916b5245a6d0e25',source_hashes=hashes,port=a.port,exit=r.returncode,
            passed_scenarios=[x[:-5] for x in (out/'run.txt').read_text().splitlines() if x.endswith(' PASS')])
if (a.scratch/'results.json').exists():
    shutil.copyfile(a.scratch/'results.json',out/'results.json')
(out/'invocation.json').write_text(json.dumps(report,indent=2)+'\n')
print(json.dumps(dict(label=a.label,exit=r.returncode,passed=len(report['passed_scenarios']))))
sys.exit(r.returncode)
