"""Fresh owned TEST schemas, scoped identities, TLS, sanitized JUnit evidence. No production DB.
Usage: python tools/managed-export/run_tests.py --port 33480 --label mysql80 --tools V:/it3180-SE02/.tools --scratch <new private directory>
"""
import argparse
import base64
import importlib.util
import json
import os
from pathlib import Path
import secrets
import subprocess
import time
import xml.etree.ElementTree as ET
import pymysql

p=argparse.ArgumentParser();p.add_argument('--port',type=int,required=True);p.add_argument('--label',required=True);p.add_argument('--tools',type=Path,required=True);p.add_argument('--scratch',type=Path,required=True);p.add_argument('--ca',type=Path,required=True);p.add_argument('--selector',default='ManagedExportMySqlIT,ExportCodecTest');a=p.parse_args()
repo=Path(__file__).resolve().parents[2];a.scratch.mkdir(parents=True,exist_ok=False)
spec=importlib.util.spec_from_file_location('provision',Path(__file__).with_name('provision.py'));module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
tag=secrets.token_hex(4);source='mep_src_'+tag+'_test';managed='mep_store_'+tag+'_test'
r=module.provision('127.0.0.1',a.port,source,managed,'mp'+tag,True,a.ca)
env=os.environ.copy();env['JAVA_HOME']=str(a.tools/'jdk17/jdk-17.0.17+10');env['PATH']=env['JAVA_HOME']+'/bin;'+env['PATH'];env['ME_MYSQL_TEST']='1'
for role,values in r['identities'].items():
 prefix='ME_'+role.upper();env[prefix+'_URL']=f"jdbc:mysql://127.0.0.1:{a.port}/{values['schema']}?sslMode=REQUIRED&useServerPrepStmts=true&useStreamLengthsInPrepStmts=true"
 env[prefix+'_USER']=values['user'];env[prefix+'_PASSWORD']=values['password']
env.update(ME_TEST_SOURCE=source,ME_TEST_STORE=managed,ME_ADMIN_URL=f'jdbc:mysql://127.0.0.1:{a.port}/{source}?sslMode=REQUIRED',ME_ADMIN_USER=os.environ.get('ME_ADMIN_USER','root'),ME_ADMIN_PASSWORD=os.environ.get('ME_ADMIN_PASSWORD',''),ME_FINGERPRINT_KEY=base64.b64encode(secrets.token_bytes(32)).decode(),ME_TLS_KEYSTORE=str(a.scratch/'server.p12'),ME_TLS_PASSWORD=secrets.token_urlsafe(24),ME_JOURNAL_ROOT=str(a.scratch/'journals'))
# Private test configuration retained outside Git for exact reproduction; do not print it.
(a.scratch/'environment.json').write_text(json.dumps(env,indent=2))
cmd=[str(a.tools/'jdk17/jdk-17.0.17+10/bin/keytool.exe'),'-genkeypair','-alias','test','-keyalg','RSA','-keysize','2048','-storetype','PKCS12','-keystore',env['ME_TLS_KEYSTORE'],'-storepass',env['ME_TLS_PASSWORD'],'-dname','CN=localhost','-ext','SAN=dns:localhost,ip:127.0.0.1','-validity','2','-noprompt']
subprocess.run(cmd,stdout=subprocess.DEVNULL,stderr=subprocess.PIPE,check=True)
out=repo/'docs/verification/evidence/us021-production'/a.label;out.mkdir(parents=True,exist_ok=False)
tested_head=subprocess.check_output(['git','rev-parse','HEAD'],cwd=repo,text=True).strip()
code_tree=subprocess.check_output(['git','rev-parse','HEAD^{tree}'],cwd=repo,text=True).strip()
source_dirty=bool(subprocess.check_output(['git','status','--porcelain','--','src','database','tools/managed-export'],cwd=repo,text=True).strip())
start=time.time();selector=a.selector
cmd=[str(a.tools/'maven/apache-maven-3.9.9/bin/mvn.cmd'),'-o','-e','-Dtest='+selector,'-Dbluemoon.test.reportsDirectory='+str(a.scratch/'junit'),'-Dsurefire.useManifestOnlyJar=false','-DargLine=-Xmx256m','test']
with (out/'maven.txt').open('w') as f:result=subprocess.run(cmd,cwd=repo,env=env,stdout=f,stderr=subprocess.STDOUT)
counts=dict(tests=0,failures=0,errors=0,skipped=0);cases=[]
for path in (a.scratch/'junit').glob('TEST-*.xml'):
 if path.stat().st_mtime<start:continue
 tree=ET.parse(path);suite=tree.getroot()
 for key in counts:counts[key]+=int(suite.attrib.get(key,0))
 for props in suite.findall('properties'):suite.remove(props)
 for case in suite.findall('testcase'):
  issue=case.find('failure');error=case.find('error')
  cases.append(dict(name=case.attrib['name'],status='ERROR' if error is not None else 'FAIL' if issue is not None else 'SKIP' if case.find('skipped') is not None else 'PASS'))
 tree.write(out/path.name,encoding='utf-8',xml_declaration=True)
counts['pass']=counts['tests']-counts['failures']-counts['errors']-counts['skipped']
for path in [out/'maven.txt']:
 b=path.read_bytes()
 try:text=b.decode('utf-8')
 except UnicodeDecodeError:text=b.decode('cp1252')
 path.write_text('\n'.join(x.rstrip() for x in text.splitlines())+'\n',encoding='utf-8')
report=dict(tested_head=tested_head,integration_tree=code_tree,source_dirty=source_dirty,mysql=r['mysql'],selector=selector,source=source,managed=managed,exit=result.returncode,counts=counts,cases=cases,grants=r['grants'],seconds=round(time.time()-start,3))
(out/'results.json').write_text(json.dumps(report,indent=2)+'\n');print(json.dumps({k:report[k] for k in ['mysql','exit','counts','seconds']}))
# Keep schemas for inspection, but close all generated accounts after test processes finish.
with pymysql.connect(host='127.0.0.1',port=a.port,user=env['ME_ADMIN_USER'],password=env['ME_ADMIN_PASSWORD'],autocommit=True,ssl={'ca':str(a.ca),'check_hostname':False}) as c:
 with c.cursor() as q:
  for values in r['identities'].values():q.execute("ALTER USER %s@'127.0.0.1' ACCOUNT LOCK",(values['user'],))
raise SystemExit(result.returncode)
