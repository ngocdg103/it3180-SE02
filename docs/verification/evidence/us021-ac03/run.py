import os,subprocess,pathlib,json,secrets,time,xml.etree.ElementTree as ET
r=pathlib.Path('V:/it3180-SE02');o=r/'.tools/us021-ac03';w=pathlib.Path('V:/us021-service')
env=os.environ.copy();env['JAVA_HOME']=str(r/'.tools/jdk17/jdk-17.0.17+10');env['PATH']=env['JAVA_HOME']+'/bin;'+env['PATH'];env['BLUEMOON_MYSQL_TEST']='1';env['BLUEMOON_AC03_EVIDENCE']=str(o)
mysql=[str(r/'.tools/mysql84/mysql-8.4.0-winx64/bin/mysql.exe'),'--protocol=TCP','--host=127.0.0.1','--port=33334','--user=root']
suites=[('red','FeeCatalogAc03MySqlIT'),('proof','FeeCatalogAuditFirstProofMySqlIT'),('units','FeeCatalogTest,FeeCatalogCsvTest,FeeCatalogServiceTest,FeeCatalogUiTest,AuthServiceTest,AuthenticationContractTest,RoleBasedAuthorizationServiceTest,PersonalAccountServiceTest,SessionAuditTrailTest,FeeTypeDAOTest,FeeTypeServiceTest,FeeRateDAOTest,FeeRateServiceTest,AuditLogControllerTest'),('dao','FeeCatalogMySqlIT'),('e2e','FeeCatalogServiceMySqlIT'),('auth','AuthMySqlIT'),('us005','FeeTypeMySqlIT'),('us006','FeeRateMySqlIT')]
results=[]
for label,selector in suites:
 schema=('bm_us021svc_' if label in ['red','proof','e2e'] else 'bm_us021_')+'ac03_'+label+'_test';pw=secrets.token_hex(24)
 sql=f"CREATE DATABASE `{schema}` CHARACTER SET utf8mb4; CREATE USER IF NOT EXISTS 'ac03_dev2'@'127.0.0.1' IDENTIFIED BY '{pw}'; ALTER USER 'ac03_dev2'@'127.0.0.1' IDENTIFIED BY '{pw}'; GRANT ALL ON `{schema}`.* TO 'ac03_dev2'@'127.0.0.1';"
 p=subprocess.run(mysql,input=sql,text=True,capture_output=True);assert p.returncode==0,p.stderr
 env.update(BLUEMOON_DB_URL=f'jdbc:mysql://127.0.0.1:33334/{schema}?useSSL=false&allowPublicKeyRetrieval=true',BLUEMOON_DB_USERNAME='ac03_dev2',BLUEMOON_DB_PASSWORD=pw,BLUEMOON_CATALOG_SERVICE_TEST_DB=schema,BLUEMOON_CATALOG_TEST_DB=schema)
 d=o/label;d.mkdir(exist_ok=True);files=o/'files';files.mkdir(exist_ok=True);start=time.time()
 cmd=[str(r/'.tools/maven/apache-maven-3.9.9/bin/mvn.cmd'),'-o','-Dtest='+selector,'-Dsurefire.useManifestOnlyJar=false','-Djava.io.tmpdir='+str(files),'test']
 with (d/'maven.log').open('w') as f:p=subprocess.run(cmd,cwd=w,env=env,stdout=f,stderr=subprocess.STDOUT)
 counts=dict(tests=0,failures=0,errors=0,skipped=0)
 for original in (w/'target/surefire-reports').glob('TEST-*.xml'):
  if original.stat().st_mtime<start:continue
  tree=ET.parse(original);e=tree.getroot()
  for k in counts:counts[k]+=int(e.attrib.get(k,0))
  for v in e.findall('properties'):e.remove(v)
  tree.write(d/original.name,encoding='utf-8',xml_declaration=True)
 counts['pass']=counts['tests']-counts['failures']-counts['errors']-counts['skipped']
 item=dict(label=label,selector=selector,schema=schema,exit=p.returncode,counts=counts);results.append(item);(o/'results.json').write_text(json.dumps(results,indent=2));print(json.dumps(item),flush=True)
 if label=='red':assert counts['tests']==4 and counts['failures']==4 and counts['errors']==0 and counts['skipped']==0
 else:assert p.returncode==0 and counts['tests']>0 and not any(counts[k] for k in ['failures','errors','skipped'])
