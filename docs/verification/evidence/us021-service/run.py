import os,subprocess,pathlib,json,sys,secrets,time,shutil,xml.etree.ElementTree as ET
root=pathlib.Path('V:/it3180-SE02'); out=root/'.tools/us021-complete'; wt=pathlib.Path(sys.argv[2] if len(sys.argv)>2 else 'V:/us021-service');phase=sys.argv[1]
env=os.environ.copy();env['JAVA_HOME']=str(root/'.tools/jdk17/jdk-17.0.17+10');env['PATH']=env['JAVA_HOME']+'/bin;'+env['PATH'];env['BLUEMOON_MYSQL_TEST']='1'
mysql=[str(root/'.tools/mysql84/mysql-8.4.0-winx64/bin/mysql.exe'),'--protocol=TCP','--host=127.0.0.1','--port=33330','--user=root']
suites=[('units','FeeCatalogTest,FeeCatalogCsvTest,FeeCatalogServiceTest,FeeCatalogUiTest,AuthServiceTest,AuthenticationContractTest,RoleBasedAuthorizationServiceTest,PersonalAccountServiceTest,SessionAuditTrailTest,FeeTypeDAOTest,FeeTypeServiceTest,FeeRateDAOTest,FeeRateServiceTest,AuditLogControllerTest'),('catalog_dao','FeeCatalogMySqlIT'),('catalog_e2e','FeeCatalogServiceMySqlIT'),('auth','AuthMySqlIT'),('us005','FeeTypeMySqlIT'),('us006','FeeRateMySqlIT')]
if phase=='dry':suites=suites[:3]
results=[]
for label,selector in suites:
 schema=('bm_us021svc_' if label=='catalog_e2e' else 'bm_us021_')+phase+'_'+label+'_test'
 pw=secrets.token_hex(20)
 sql=f"CREATE DATABASE `{schema}` CHARACTER SET utf8mb4; CREATE USER IF NOT EXISTS 'lead021'@'127.0.0.1' IDENTIFIED BY '{pw}'; ALTER USER 'lead021'@'127.0.0.1' IDENTIFIED BY '{pw}'; GRANT ALL ON `{schema}`.* TO 'lead021'@'127.0.0.1';"
 r=subprocess.run(mysql,input=sql,text=True,capture_output=True);assert r.returncode==0,r.stderr
 env.update(BLUEMOON_DB_URL=f'jdbc:mysql://127.0.0.1:33330/{schema}?useSSL=false&allowPublicKeyRetrieval=true',BLUEMOON_DB_USERNAME='lead021',BLUEMOON_DB_PASSWORD=pw,BLUEMOON_CATALOG_TEST_DB=schema,BLUEMOON_CATALOG_SERVICE_TEST_DB=schema)
 dest=out/phase/label;dest.mkdir(parents=True,exist_ok=True);started=time.time()
 cmd=[str(root/'.tools/maven/apache-maven-3.9.9/bin/mvn.cmd'),'-o','-Dtest='+selector,'-Dsurefire.useManifestOnlyJar=false','-Djava.io.tmpdir='+str(out/'file-test'),'test']
 (out/'file-test').mkdir(exist_ok=True)
 with (dest/'maven.log').open('w') as f:r=subprocess.run(cmd,cwd=wt,env=env,stdout=f,stderr=subprocess.STDOUT)
 counts=dict(tests=0,failures=0,errors=0,skipped=0)
 for original in (wt/'target/surefire-reports').glob('TEST-*.xml'):
  if original.stat().st_mtime<started:continue
  p=dest/original.name;shutil.copy2(original,p);tree=ET.parse(p);e=tree.getroot()
  for k in counts:counts[k]+=int(e.attrib.get(k,0))
  for v in e.findall('properties'):e.remove(v)
  tree.write(p,encoding='utf-8',xml_declaration=True)
 counts['pass']=counts['tests']-counts['failures']-counts['errors']-counts['skipped']
 item=dict(label=label,selector=selector,schema=schema,exit=r.returncode,counts=counts);results.append(item);(out/(phase+'-results.json')).write_text(json.dumps(results,indent=2));print(json.dumps(item),flush=True)
 if r.returncode or not counts['tests'] or any(counts[k] for k in ['failures','errors','skipped']):sys.exit(1)
