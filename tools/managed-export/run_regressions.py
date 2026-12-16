"""Run existing regressions in independently created local TEST schemas; restore temporary trigger setting."""
import argparse,json,os,secrets,subprocess,time
from pathlib import Path
import xml.etree.ElementTree as ET
import pymysql
p=argparse.ArgumentParser();p.add_argument('--port',type=int,required=True);p.add_argument('--tools',type=Path,required=True);p.add_argument('--label',required=True);a=p.parse_args()
repo=Path(__file__).resolve().parents[2];out=repo/'docs/verification/evidence/us021-production'/a.label;out.mkdir(parents=True,exist_ok=False)
env=os.environ.copy();env['JAVA_HOME']=str(a.tools/'jdk17/jdk-17.0.17+10');env['PATH']=env['JAVA_HOME']+'/bin;'+env['PATH']
for key in ['ME_MYSQL_TEST','BLUEMOON_MYSQL_TEST','BLUEMOON_DB_CONFIG','BLUEMOON_DB_URL','BLUEMOON_DB_USERNAME','BLUEMOON_DB_PASSWORD']:env.pop(key,None)
c=pymysql.connect(host='127.0.0.1',port=a.port,user=os.environ.get('ME_ADMIN_USER','root'),password=os.environ.get('ME_ADMIN_PASSWORD',''),autocommit=True)
suites=['*Test','FeeTypeMySqlIT','FeeRateMySqlIT','FeeRateServiceMySqlIT','FeeCategoryCompletionUiMySqlIT','InitialFeeRateUiMySqlIT','AuthMySqlIT','AuditLogMySqlIT','AuditLogUiMySqlIT','ProductionNavigationMySqlIT'];results=[]
head=subprocess.check_output(['git','rev-parse','HEAD'],cwd=repo,text=True).strip()
with c.cursor() as q:
 q.execute('SELECT VERSION(),@@GLOBAL.log_bin_trust_function_creators');version,previous=q.fetchone();q.execute('SET GLOBAL log_bin_trust_function_creators=1')
try:
 for selector in suites:
  schema='reg_me_'+secrets.token_hex(4)+'_test';user='reg_'+secrets.token_hex(4);password=secrets.token_urlsafe(32);local=env.copy()
  if selector!='*Test':
   with c.cursor() as q:
    q.execute('CREATE DATABASE '+schema+' CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci');q.execute("CREATE USER %s@'127.0.0.1' IDENTIFIED BY %s",(user,password));q.execute('GRANT ALL ON '+schema+".* TO %s@'127.0.0.1'",(user,))
   local.update(BLUEMOON_MYSQL_TEST='1',BLUEMOON_DB_URL=f'jdbc:mysql://127.0.0.1:{a.port}/{schema}?sslMode=DISABLED&allowPublicKeyRetrieval=true',BLUEMOON_DB_USERNAME=user,BLUEMOON_DB_PASSWORD=password)
  folder=out/('unit' if selector=='*Test' else selector);folder.mkdir();start=time.time()
  try:
   with (folder/'maven.txt').open('w') as f:run=subprocess.run([str(a.tools/'maven/apache-maven-3.9.9/bin/mvn.cmd'),'-o','-Dtest='+selector,'-Dsurefire.useManifestOnlyJar=false','test'],cwd=repo,env=local,stdout=f,stderr=subprocess.STDOUT)
  finally:
   if selector!='*Test':
    with c.cursor() as q:q.execute("ALTER USER %s@'127.0.0.1' ACCOUNT LOCK",(user,))
  counts=dict(tests=0,failures=0,errors=0,skipped=0);cases=[]
  for path in (repo/'target/surefire-reports').glob('TEST-*.xml'):
   if path.stat().st_mtime<start:continue
   tree=ET.parse(path);suite=tree.getroot()
   for key in counts:counts[key]+=int(suite.attrib.get(key,0))
   for props in suite.findall('properties'):suite.remove(props)
   for case in suite.findall('testcase'):cases.append(dict(suite=suite.attrib['name'],name=case.attrib['name'],status='FAIL' if case.find('failure') is not None else 'ERROR' if case.find('error') is not None else 'SKIP' if case.find('skipped') is not None else 'PASS'))
   tree.write(folder/path.name,encoding='utf-8',xml_declaration=True)
  counts['pass']=counts['tests']-counts['failures']-counts['errors']-counts['skipped'];report=dict(selector=selector,mysql=version,tested_head=head,exit=run.returncode,counts=counts,cases=cases,seconds=round(time.time()-start,3))
  (folder/'results.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8');results.append({k:v for k,v in report.items() if k!='cases'});print(json.dumps(results[-1]),flush=True)
finally:
 with c.cursor() as q:q.execute('SET GLOBAL log_bin_trust_function_creators=%s',(previous,))
 c.close()
(out/'results.json').write_text(json.dumps(results,indent=2)+'\n',encoding='utf-8')
raise SystemExit(any(r['exit'] for r in results))
