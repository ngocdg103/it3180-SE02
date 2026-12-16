"""Run original 15 Java prototype ITs against a fresh schema on a dedicated TEST instance.
Usage: python run.py --port 33480 --label before80 --tools V:/it3180-SE02/.tools
Root password from ME_TEST_ROOT_PASSWORD; no secrets included in evidence.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import secrets
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import pymysql

p=argparse.ArgumentParser()
p.add_argument('--port',type=int,required=True)
p.add_argument('--label',required=True)
p.add_argument('--tools',type=Path,required=True)
p.add_argument('--collation',default='utf8mb4_0900_ai_ci',choices=['utf8mb4_0900_ai_ci','utf8mb4_unicode_ci'])
a=p.parse_args()
assert a.label.replace('-','').isalnum()
w=Path(__file__).resolve().parents[2]
out=w/'docs/verification/evidence/us021-compat'/a.label
out.mkdir(parents=True,exist_ok=False)
suffix=secrets.token_hex(5)
schema='bm_us021svc_compat_'+suffix+'_test'
user='compat_'+suffix
password=secrets.token_hex(24)
root=pymysql.connect(host='127.0.0.1',port=a.port,user='root',password=os.environ.get('ME_TEST_ROOT_PASSWORD',''),autocommit=True)
with root.cursor() as q:
    q.execute('SELECT VERSION(),@@version_comment,@@sql_mode,@@character_set_server,@@collation_server,@@max_allowed_packet,@@transaction_isolation,@@log_bin,@@log_bin_trust_function_creators')
    settings=q.fetchone()
    assert settings[0].startswith('8.')
    q.execute(f'CREATE DATABASE {schema} CHARACTER SET utf8mb4 COLLATE {a.collation}')
    q.execute("CREATE USER %s@'127.0.0.1' IDENTIFIED BY %s",(user,password))
    q.execute(f"GRANT ALL ON {schema}.* TO %s@'127.0.0.1'",(user,))
env=os.environ.copy()
env['JAVA_HOME']=str(a.tools/'jdk17/jdk-17.0.17+10')
env['PATH']=env['JAVA_HOME']+'/bin;'+env['PATH']
env.update(BLUEMOON_MYSQL_TEST='1',BLUEMOON_DB_URL=f'jdbc:mysql://127.0.0.1:{a.port}/{schema}?useSSL=false&allowPublicKeyRetrieval=true',BLUEMOON_DB_USERNAME=user,BLUEMOON_DB_PASSWORD=password,BLUEMOON_CATALOG_SERVICE_TEST_DB=schema)
selector='ManagedFeeCatalogExportPrototypeMySqlIT'
cmd=[str(a.tools/'maven/apache-maven-3.9.9/bin/mvn.cmd'),'-o','-Dtest='+selector,'-Dsurefire.useManifestOnlyJar=false','test']
start=time.time()
try:
    with (out/'maven.txt').open('w',encoding='utf-8') as f:
        result=subprocess.run(cmd,cwd=w,env=env,stdout=f,stderr=subprocess.STDOUT)
    tests=[]
    for original in (w/'target/surefire-reports').glob('TEST-*.xml'):
        if original.stat().st_mtime<start:continue
        tree=ET.parse(original)
        suite=tree.getroot()
        for prop in suite.findall('properties'):suite.remove(prop)
        for case in suite.findall('testcase'):
            issue=case.find('failure')
            if issue is None:issue=case.find('error')
            tests.append(dict(name=case.attrib['name'],status='ERROR' if case.find('error') is not None else 'FAIL' if issue is not None else 'SKIP' if case.find('skipped') is not None else 'PASS',message=issue.attrib.get('message') if issue is not None else None))
        tree.write(out/original.name,encoding='utf-8',xml_declaration=True)
    with root.cursor() as q:
        q.execute('SELECT TABLE_NAME,COLUMN_NAME,CHARACTER_SET_NAME,COLLATION_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=%s AND TABLE_NAME IN (\'fee_catalog_export_prototype\',\'audit_logs\') AND COLLATION_NAME IS NOT NULL ORDER BY TABLE_NAME,ORDINAL_POSITION',(schema,))
        columns=q.fetchall()
        diagnostic=[]
        for expr in ['a.object_id=e.request_id','CAST(a.object_id AS BINARY)=CAST(e.request_id AS BINARY)']:
            try:
                q.execute(f'SELECT COUNT(*) FROM {schema}.audit_logs a JOIN {schema}.fee_catalog_export_prototype e ON {expr}')
                diagnostic.append(dict(expression=expr,result=q.fetchone()[0]))
            except pymysql.MySQLError as e:
                diagnostic.append(dict(expression=expr,error_code=e.args[0],message=e.args[1]))
        q.execute("SELECT CAST('a' AS BINARY)=CAST('A' AS BINARY),CAST('a' AS BINARY)=CAST('a ' AS BINARY)")
        assert q.fetchone()==(0,0), 'Exact UUID equality must not fold case or padding'
    report=dict(source_head=subprocess.check_output(['git','rev-parse','HEAD'],cwd=w,text=True).strip(),
        prototype_sha256=hashlib.sha256((w/'src/test/java/com/bluemoon/services/ManagedFeeCatalogExportPrototype.java').read_bytes()).hexdigest(),
        selector=selector,port=a.port,schema=schema,schema_collation=a.collation,mysql=settings,
        connector='mysql-connector-j 8.4.0',jdk='17.0.17+10',exit=result.returncode,seconds=round(time.time()-start,3),
        counts={s:sum(t['status']==s for t in tests) for s in ['PASS','FAIL','ERROR','SKIP']},tests=tests,columns=columns,sql_diagnostic=diagnostic)
    (out/'results.json').write_text(json.dumps(report,indent=2)+'\n')
    print(json.dumps({k:report[k] for k in ['port','schema_collation','exit','counts','seconds']}))
finally:
    with root.cursor() as q:q.execute("ALTER USER %s@'127.0.0.1' ACCOUNT LOCK",(user,))
    root.close()
sys.exit(result.returncode if result.returncode else (0 if len(tests)==15 else 1))
