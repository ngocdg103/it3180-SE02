"""Fresh isolated Auth TEST fixture; real scoped DAO, HTTPS, grants and retirement evidence.
Secrets remain in the explicitly selected private scratch directory, never in evidence/Git.
"""
import argparse,base64,hashlib,importlib.util,json,os,re,secrets,subprocess,time
from pathlib import Path
import xml.etree.ElementTree as ET
import pymysql
import provision
import retire_test_credentials as retirement
import desktop_bundle
import maintenance_fixture

p=argparse.ArgumentParser();p.add_argument('--port',type=int,required=True);p.add_argument('--ca',type=Path,required=True);p.add_argument('--scratch',type=Path,required=True);p.add_argument('--tools',type=Path,required=True);p.add_argument('--label',required=True);p.add_argument('--desktop-migration',action='store_true');p.add_argument('--maintenance-fixture',action='store_true');p.add_argument('--legacy-fixture-admin',action='store_true');p.add_argument('--export-binding',action='store_true');p.add_argument('--evidence-group',choices=['us013-trusted-auth','combined-security'],default='us013-trusted-auth');p.add_argument('--selector',default='Dev2TrustedAuthMySqlIT,TrustedAuthBackendAndRemoteTest');a=p.parse_args()
repo=Path(__file__).resolve().parents[2];a.scratch.mkdir(parents=True,exist_ok=False)
tag=secrets.token_hex(4);source='mep_src_'+tag+'_test';managed='mep_store_'+tag+'_test'
r=provision.provision('127.0.0.1',a.port,source,managed,'mp'+tag,True,a.ca)
if a.desktop_migration:
 old_scoped=r['identities']['desktop']
 replacement=provision.provision_desktop('127.0.0.1',a.port,source,managed,'mr'+tag,True,a.ca)
 r['identities']['desktop']=replacement['identities']['desktop'];r['grants']['desktop']=replacement['grants']['desktop']
 with pymysql.connect(host='127.0.0.1',port=a.port,user=os.environ.get('ME_ADMIN_USER','root'),password=os.environ.get('ME_ADMIN_PASSWORD',''),autocommit=True,ssl={'ca':str(a.ca),'check_hostname':True}) as c:
  with c.cursor() as q:q.execute("ALTER USER %s@'127.0.0.1' ACCOUNT LOCK",(old_scoped['user'],))
 staged=desktop_bundle.write_bundle(r,'https://127.0.0.1:8444',a.scratch/'desktop-bundle')
 contents=''.join(p.read_text() for p in (a.scratch/'desktop-bundle').iterdir())
 assert all(d['password'] not in contents for role,d in r['identities'].items() if role!='desktop')
 assert 'VERIFY_IDENTITY' in contents and 'BM_AUTH_ENDPOINT' in contents
ssl={'ca':str(a.ca),'check_hostname':True}
admin_args=dict(host='127.0.0.1',port=a.port,user=os.environ.get('ME_ADMIN_USER','root'),password=os.environ.get('ME_ADMIN_PASSWORD',''),autocommit=True,ssl=ssl)
evidence={'mysql':r['mysql'],'grants':r['grants'],'probes':[],'mysql_tls':'VERIFY_IDENTITY (SAN=127.0.0.1/localhost)','desktop_only_staging':a.desktop_migration,
          'manifest_sha256':hashlib.sha256((repo/'database/managed-export/desktop-grants.json').read_bytes()).hexdigest()}
with pymysql.connect(**admin_args) as c:
 if a.maintenance_fixture:
  maintenance=maintenance_fixture.stage(c,'127.0.0.1',a.port,source,tag,a.ca)
  for role,identity in maintenance['identities'].items():
   r['identities']['operator_'+role]=identity;r['grants']['operator_'+role]=maintenance['grants'][role]
  r['maintenance']={k:v for k,v in maintenance.items() if k not in ['identities','grants']}
  evidence['maintenance']=r['maintenance']
 with c.cursor() as q:
  legacy='bt_'+tag;role='bt_role_'+tag;password=secrets.token_urlsafe(24)
  q.execute("CREATE ROLE %s@'127.0.0.1'",(role,))
  for schema in [source,managed]:q.execute('GRANT ALL ON '+schema+".* TO %s@'127.0.0.1'",(role,))
  q.execute('CREATE SQL SECURITY DEFINER VIEW '+source+'.bt_user_view AS SELECT id,role,password_hash FROM '+source+'.users')
  q.execute('CREATE PROCEDURE '+source+'.bt_user_probe() SQL SECURITY DEFINER SELECT id,role,password_hash FROM '+source+'.users')
  for account_host in ['127.0.0.1','localhost','%']:
   q.execute("CREATE USER %s@%s IDENTIFIED BY %s REQUIRE SSL",(legacy,account_host,password))
   q.execute("GRANT %s@'127.0.0.1' TO %s@%s",(role,legacy,account_host));q.execute("SET DEFAULT ROLE ALL TO %s@%s",(legacy,account_host))
 old_args=dict(host='127.0.0.1',port=a.port,user=legacy,password=password,database=source,ssl=ssl,autocommit=True)
 manifest=dict(test_only=True,host='127.0.0.1',port=a.port,source=source,managed=managed,legacy=[dict(user=legacy,host=h) for h in ['127.0.0.1','localhost','%']])
 with pymysql.connect(**old_args) as old:
  with old.cursor() as q:
   q.execute('SELECT password_hash FROM users LIMIT 1');q.fetchall()
   q.execute('SELECT * FROM bt_user_view');q.fetchall()
   q.execute('CALL bt_user_probe()');q.fetchall()
   while q.nextset():pass
  incomplete=dict(manifest,legacy=manifest['legacy'][:1])
  try:retirement.inventory(c,incomplete);raise AssertionError('Incomplete host inventory accepted')
  except ValueError: evidence['probes'].append('omitted legacy host variant refused before DCL')
  evidence['inventory']=retirement.inventory(c,manifest)
  # Failure at first cutover boundary: locked principal with still-established pool.
  try:retirement.cutover(c,manifest,fail_after=1);raise AssertionError('Injected cutover did not interrupt')
  except retirement.CutoverInterrupted:evidence['probes'].append('actual cutover interrupted after first retired host; admission remains closed')
  interrupted=retirement.inventory(c,manifest)
  assert all(p['locked']=='Y' and not p['pools'] for p in interrupted)
  evidence['probes'].append('cutover failure: ALL alternate-host identities locked and pools terminated before rollback')
  evidence['cutover_failure_rollback']=retirement.safe_rollback(c,manifest)
  evidence['cutover']=retirement.cutover(c,manifest)
  try:
   with old.cursor() as q:q.execute('SELECT password_hash FROM users')
   raise AssertionError('Old pool survived retirement')
  except pymysql.Error as e:
   assert e.args[0] in [2006,2013,4031],e.args;evidence['probes'].append('established legacy pool terminated')
 # Durable rollback sentinel: preserve password/version/source audit while only reducing session authority.
 with c.cursor() as q:
  q.execute('INSERT INTO '+source+".users(id,username,password_hash,ho_ten,role,version) VALUES(9001,'rollback01','TEST_ROLLBACK_SENTINEL','Synthetic','RESIDENT',17)")
  q.execute('INSERT INTO '+source+".audit_logs(occurred_at,actor_user_id,actor_username,actor_role,action,object_type,object_id,outcome) VALUES(UTC_TIMESTAMP(),9001,'rollback01','RESIDENT','ACCOUNT_PASSWORD_CHANGE','ACCOUNT','9001','SUCCESS')")
  q.execute('INSERT INTO '+source+".core_sessions VALUES(REPEAT('0',64),UUID(),9001,'rollback01','RESIDENT',UUID(),1)")
 for phase in ['cutover','rollback','re-forward']:
  if phase=='rollback':retirement.safe_rollback(c,manifest)
  elif phase=='re-forward':retirement.cutover(c,manifest)
  for query in ['SELECT password_hash FROM users','SELECT * FROM '+managed+'.sessions','SET ROLE ALL','SELECT * FROM bt_user_view','CALL bt_user_probe()']:
   try:
    with pymysql.connect(**old_args) as retired:
     with retired.cursor() as old_query:old_query.execute(query)
    raise AssertionError('Retired credentials accepted')
   except pymysql.Error as e:
    assert e.args[0] in [1045,3118],e.args;evidence['probes'].append(dict(phase=phase,credential='legacy',sql=query,denied_at_login=e.args[0]))
  scoped=r['identities']['desktop']
  with pymysql.connect(**{**old_args,'user':scoped['user'],'password':scoped['password']}) as current:
   with current.cursor() as q:
    q.execute('SELECT COUNT(*) FROM fee_types');q.fetchone()
    try:q.execute('SELECT * FROM users');raise AssertionError('Scoped users read accepted')
    except pymysql.Error as e:assert e.args[0] in [1142,1143]
  evidence['probes'].append(phase+': replacement scoped credential works; users denied (admission remains maintenance)')
 with c.cursor() as q:
  q.execute('SELECT password_hash,version FROM '+source+'.users WHERE id=9001');assert q.fetchone()==('TEST_ROLLBACK_SENTINEL',17)
  q.execute('SELECT COUNT(*) FROM '+source+'.audit_logs WHERE actor_user_id=9001');assert q.fetchone()[0]==1
  q.execute('SELECT active FROM '+source+'.core_sessions WHERE actor_user_id=9001');assert q.fetchone()[0]==0
 evidence['probes'].append('rollback/re-forward preserves hash/version/audit; core fence remains revoked')
 # Repeat additive migration (no destructive rollback of protected account data).
 with c.cursor() as q:
  q.execute('USE '+source)
  for statement in re.sub(r'(?m)^\s*--.*$','',(repo/'database/migrations/us013_core_sessions.sql').read_text()).split(';'):
   if statement.strip():q.execute(statement)
 d=r['identities']['desktop'];args=dict(host='127.0.0.1',port=a.port,user=d['user'],password=d['password'],database=source,ssl=ssl,autocommit=True)
 for role,identity in r['identities'].items():
  try:
   with pymysql.connect(host='127.0.0.1',port=a.port,user=identity['user'],password=identity['password'],database=identity['schema'],ssl_disabled=True) as plain:
    raise AssertionError('Plaintext accepted: '+role)
  except pymysql.Error as e:
   assert e.args[0]==1045,e.args;evidence['probes'].append(role+': non-TLS login denied')
 try:pymysql.connect(**{k:v for k,v in args.items() if k!='ssl'},ssl_disabled=True);raise AssertionError('Desktop plaintext accepted')
 except pymysql.Error as e:
  assert e.args[0] == 1045,e.args;evidence['probes'].append('desktop non-TLS login denied')
 with pymysql.connect(**args) as desktop:
  with desktop.cursor() as q:
   q.execute("SHOW STATUS LIKE 'Ssl_cipher'");assert q.fetchone()[1]
   q.execute('SELECT * FROM fee_types');q.fetchall()
   protected=['SELECT * FROM users','SELECT ho_ten FROM users','SELECT password_hash FROM users',"UPDATE users SET role='ADMIN'", "UPDATE users SET password_hash='FORGED'",'SELECT * FROM core_sessions',"INSERT INTO core_sessions VALUES('fake','fake',1,'fake','ADMIN','fake',1)","INSERT INTO audit_logs(occurred_at,actor_user_id,actor_username,actor_role,action,object_type,outcome) VALUES(UTC_TIMESTAMP(),1,'fake','ADMIN','ACCOUNT_PASSWORD_CHANGE','ACCOUNT','SUCCESS')",'SET GLOBAL general_log=1',"CREATE USER 'bt_forged'@'127.0.0.1' IDENTIFIED BY 'test1234'"]
   with c.cursor() as tables:
    tables.execute('SHOW TABLES FROM '+managed)
    protected += ['SELECT * FROM '+managed+'.`'+row[0]+'`' for row in tables.fetchall()]
   protected += ["INSERT INTO "+managed+".sessions(token_hash,login_id,actor,role,credential_stamp,epoch,active,expires) VALUES(REPEAT('0',64),UUID(),1,'ADMIN',REPEAT('0',64),UUID(),1,UTC_TIMESTAMP())",'CREATE VIEW '+source+'.bt_bypass AS SELECT * FROM '+source+'.users','SELECT * FROM '+source+'.bt_user_view','CALL '+source+'.bt_user_probe()']
   for query in protected:
    try:q.execute(query);raise AssertionError('Protected SQL accepted: '+query)
    except pymysql.Error as e:
     assert e.args[0] in [1044,1142,1143,1227,1370],(query,e.args);evidence['probes'].append(dict(sql=query,denied=e.args[0]))
   q.execute('SET ROLE ALL')
   try:q.execute('SELECT * FROM users');raise AssertionError('Role escalation accepted')
   except pymysql.Error as e:assert e.args[0] in [1142,1143]
 # Validate provisioning rejects indirect authority on writable tables, including DEFINER triggers.
 with c.cursor() as q:
  q.execute('CREATE TRIGGER '+source+'.bt_unsafe BEFORE INSERT ON '+source+'.fee_types FOR EACH ROW SET @bt_leak=(SELECT password_hash FROM '+source+'.users LIMIT 1)')
  try:
   try:provision.desktop_manifest(q,source,repo);raise AssertionError('Unsafe DEFINER trigger accepted')
   except ValueError:evidence['probes'].append('provisioning refuses unreviewed writable DEFINER trigger')
  finally:q.execute('DROP TRIGGER '+source+'.bt_unsafe')
  q.execute('DROP PROCEDURE '+source+'.append_desktop_audit')
  q.execute('CREATE PROCEDURE '+source+'.append_desktop_audit() SQL SECURITY DEFINER SELECT password_hash FROM '+source+'.users')
  try:
   try:provision.desktop_manifest(q,source,repo);raise AssertionError('Unsafe DEFINER routine accepted')
   except ValueError:evidence['probes'].append('provisioning refuses changed DEFINER routine body')
  finally:
   q.execute('DROP PROCEDURE '+source+'.append_desktop_audit');q.execute('USE '+source)
   script=(repo/'database/migrations/us019_desktop_audit.sql').read_text(encoding='utf-8')
   q.execute('CREATE PROCEDURE '+script.split('CREATE PROCEDURE',1)[1].strip().rstrip(';'))
   provision.desktop_manifest(q,source,repo)
   for role in ['desktop','operator_residence']:
    if role in r['identities']:
     q.execute('GRANT EXECUTE ON PROCEDURE '+source+".append_desktop_audit TO %s@'127.0.0.1'",(r['identities'][role]['user'],))
 # Legacy credentials are disabled even if a copied binary tries to reconnect.
 # Record sanitized inventory only; generated secrets never leave scratch.
(a.scratch/'fixture.json').write_text(json.dumps(r,indent=2))
env=os.environ.copy();env['JAVA_HOME']=str(a.tools/'jdk17/jdk-17.0.17+10');env['PATH']=env['JAVA_HOME']+'/bin;'+env['PATH'];env['ME_MYSQL_TEST']='1';env['BLUEMOON_MYSQL_TEST']='1'
# CA verification for actual JDBC TEST connections. Production endpoint hostname verification is mandatory.
trust=a.scratch/'mysql-trust.p12';trustpass=secrets.token_urlsafe(24)
subprocess.run([env['JAVA_HOME']+'/bin/keytool.exe','-importcert','-noprompt','-alias','mysql-ca','-file',str(a.ca),'-keystore',str(trust),'-storetype','PKCS12','-storepass',trustpass],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.PIPE)
options='sslMode=VERIFY_IDENTITY&trustCertificateKeyStoreUrl='+trust.as_uri()+'&trustCertificateKeyStorePassword='+trustpass+'&trustCertificateKeyStoreType=PKCS12&useServerPrepStmts=true'
for role,d in r['identities'].items():
 prefix='ME_'+role.upper();env[prefix+'_URL']=f"jdbc:mysql://127.0.0.1:{a.port}/{d['schema']}?"+options;env[prefix+'_USER']=d['user'];env[prefix+'_PASSWORD']=d['password']
if a.maintenance_fixture:
 env['ME_OPERATOR_TARGET_URL']=f"jdbc:mysql://127.0.0.1:{a.port}/{r['maintenance']['target']}?"+options
# Isolated admin only for fixture setup; production DAO uses ME_CORE's limited grants.
env.update(BLUEMOON_DB_URL=f'jdbc:mysql://127.0.0.1:{a.port}/{source}?'+options,BLUEMOON_DB_USERNAME=admin_args['user'],BLUEMOON_DB_PASSWORD=admin_args['password'] or 'placeholder')
# DatabaseConfig disallows empty password; give isolated TEST operator a fresh dedicated password.
if not admin_args['password']:
 # use separate test operator below (no root secret rotation).
 operator='bt_operator_'+tag;operatorpass=secrets.token_urlsafe(32)
 with pymysql.connect(**admin_args) as c:
  with c.cursor() as q:
   q.execute("CREATE USER %s@'127.0.0.1' IDENTIFIED BY %s REQUIRE SSL",(operator,operatorpass))
   for schema in [source,managed]:q.execute('GRANT ALL ON '+schema+".* TO %s@'127.0.0.1'",(operator,))
   if a.legacy_fixture_admin:
    q.execute("GRANT ALL ON *.* TO %s@'127.0.0.1' WITH GRANT OPTION",(operator,))
    evidence['legacy_fixture_admin']='Explicit isolated TEST setup/teardown operator only; never desktop/runtime evidence'
 env['BLUEMOON_DB_USERNAME']=operator;env['BLUEMOON_DB_PASSWORD']=operatorpass
if a.export_binding:
 env.update(ME_TEST_SOURCE=source,ME_TEST_STORE=managed,ME_ADMIN_URL=env['BLUEMOON_DB_URL'],ME_ADMIN_USER=env['BLUEMOON_DB_USERNAME'],ME_ADMIN_PASSWORD=env['BLUEMOON_DB_PASSWORD'],ME_FINGERPRINT_KEY=base64.b64encode(secrets.token_bytes(32)).decode(),ME_TLS_KEYSTORE=str(a.scratch/'server.p12'),ME_TLS_PASSWORD=secrets.token_urlsafe(24),ME_JOURNAL_ROOT=str(a.scratch/'journals'),ME_LINKED_CORE_TEST='1')
 subprocess.run([env['JAVA_HOME']+'/bin/keytool.exe','-genkeypair','-alias','test','-keyalg','RSA','-keysize','2048','-storetype','PKCS12','-keystore',env['ME_TLS_KEYSTORE'],'-storepass',env['ME_TLS_PASSWORD'],'-dname','CN=localhost','-ext','SAN=dns:localhost,ip:127.0.0.1','-validity','2','-noprompt'],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.PIPE)
 evidence['export_auth_mode']='linked core/export; ME suite uses production core mint and durable fence'
(a.scratch/'environment.json').write_text(json.dumps(env,indent=2))
out=repo/'docs/verification/evidence'/a.evidence_group/a.label;out.mkdir(parents=True,exist_ok=False)
evidence.update(tested_head=subprocess.check_output(['git','rev-parse','HEAD'],text=True).strip(),tree=subprocess.check_output(['git','rev-parse','HEAD^{tree}'],text=True).strip(),dirty=bool(subprocess.check_output(['git','status','--porcelain','--','src','database','tools','pom.xml'],text=True).strip()),selector=a.selector)
start=time.time()
with (out/'maven.txt').open('w') as log:
 result=subprocess.run([str(a.tools/'maven/apache-maven-3.9.9/bin/mvn.cmd'),'-o','-Dtest='+a.selector,'-Dbluemoon.test.reportsDirectory='+str(a.scratch/'junit'),'-Dsurefire.useManifestOnlyJar=false','-DargLine=-Xmx256m','test'],env=env,cwd=repo,stdout=log,stderr=subprocess.STDOUT)
counts=dict(tests=0,failures=0,errors=0,skipped=0);cases=[]
for path in (a.scratch/'junit').glob('TEST-*.xml'):
 if path.stat().st_mtime < start:continue
 try:tree=ET.parse(path);suite=tree.getroot()
 except ET.ParseError:
  evidence.setdefault('unreadable_reports',[]).append(path.name);continue
 for k in counts:counts[k]+=int(suite.attrib.get(k,0))
 for case in suite.findall('testcase'):
  cases.append(dict(suite=suite.get('name'),name=case.get('name'),status='FAIL' if case.find('failure') is not None else 'ERROR' if case.find('error') is not None else 'SKIP' if case.find('skipped') is not None else 'PASS'))
 for props in suite.findall('properties'):suite.remove(props)
 tree.write(out/path.name,encoding='utf-8',xml_declaration=True)
evidence.update(exit=result.returncode or (1 if evidence.get('unreadable_reports') else 0),counts=counts,cases=cases,seconds=round(time.time()-start,2))
(out/'results.json').write_text(json.dumps(evidence,indent=2)+'\n')
# Disable generated identities after all test children exit. Leave schemas for inspection.
with pymysql.connect(**admin_args) as c:
 with c.cursor() as q:
  for d in r['identities'].values():q.execute("ALTER USER %s@'127.0.0.1' ACCOUNT LOCK",(d['user'],))
  if not admin_args['password']:q.execute("ALTER USER %s@'127.0.0.1' ACCOUNT LOCK",(operator,))
print(json.dumps({k:evidence[k] for k in ['mysql','exit','counts','seconds']}))
raise SystemExit(evidence['exit'])
