from pathlib import Path
import importlib.util,json,subprocess,pymysql,time
r=Path('V:/it3180-SE02');w=r/'.worktrees/us022-vehicle-dao';out=r/'.tools/us015-ui-delta-review';private=Path('V:/bluemoon-tools/us022-live-private');private.mkdir(exist_ok=True)
spec=importlib.util.spec_from_file_location('provision',w/'tools/managed-export/provision.py');m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
ca=r/'.tools/us022-mysql/tls/ca.pem';results=[]
for v,port,b in [('84',33422,r/'.tools/mysql84/mysql-8.4.0-winx64/bin/mysql.exe'),('80',33423,r/'.tools/us022-mysql/mysql-8.0.46-winx64/bin/mysql.exe')]:
 db='us022_dev2_'+v+'_test'
 for attempt in range(20):
  try:root=pymysql.connect(host='127.0.0.1',port=port,user='root',database=db,autocommit=True,ssl={'ca':str(ca),'check_hostname':True});break
  except pymysql.MySQLError:
   if attempt==19:raise
   time.sleep(1)
 def migrate():
  p=subprocess.run([str(b),'--no-defaults','--protocol=TCP','--host=127.0.0.1','--port='+str(port),'-uroot','--batch'],input='USE '+db+';\n'+(w/'database/migrations/us022_vehicles.sql').read_text(encoding='utf-8-sig'),text=True,capture_output=True);assert p.returncode==0,p.stderr
 migrate()
 row={'version':v,'candidate':'4062c1d4b8f54980a9ec66a71293e82fc12de62d'}
 with root.cursor() as q:
  q.execute('SELECT VERSION()');row['mysql']=q.fetchone()[0]
  manifest=m.desktop_manifest(q,db,w);row['payload_sha256']=any('payload_sha256' in cols for rights in manifest['source_tables'].values() for cols in rights.values() if isinstance(cols,list));assert row['payload_sha256']
  expected={}
  for f in ['us003_resident_version.sql','us019_audit_log.sql','us022_vehicles.sql']:expected.update(m.extract_triggers((w/'database/migrations'/f).read_text()))
  row['required_triggers']=sorted(expected)
  for kind in ['missing','altered']:
   q.execute('DROP TRIGGER trg_vpk_immutable_update')
   if kind=='altered':q.execute('CREATE TRIGGER trg_vpk_immutable_update BEFORE UPDATE ON vehicle_plate_keys FOR EACH ROW SET NEW.canonical_plate=NEW.canonical_plate')
   try:
    try:m.provision_desktop('127.0.0.1',port,db,'us022_unused_'+v+'_test','u22bad'+kind+v,ca=ca);raise AssertionError('unsafe issuance accepted')
    except ValueError as e:row[kind+'_trigger_rejected']=str(e)
   finally:migrate()
  prefix='u22official'+v+'r2'
  provision=m.provision_desktop('127.0.0.1',port,db,'us022_unused_'+v+'_test',prefix,ca=ca)
  ident=provision['identities']['desktop'];row['official_provision']='PASS';row['effective_grants']=provision['grants']['desktop']
  (private/('official'+v+'.json')).write_text(json.dumps(provision),encoding='utf-8')
  (private/('official'+v+'.properties')).write_text('user='+ident['user']+'\npassword='+ident['password']+'\nsslMode=VERIFY_IDENTITY\ntrustCertificateKeyStoreUrl=file:///V:/it3180-SE02/.tools/us022-mysql/tls/truststore.p12\ntrustCertificateKeyStoreType=PKCS12\ntrustCertificateKeyStorePassword=synthetic-fixture\nconnectTimeout=5000\nsocketTimeout=5000\nconnectionTimeZone=UTC\n',encoding='utf-8')
  for key,sql in [('roles','SELECT COUNT(*) FROM mysql.role_edges WHERE TO_USER=%s'),('default_roles','SELECT COUNT(*) FROM mysql.default_roles WHERE USER=%s'),('proxy','SELECT COUNT(*) FROM mysql.proxies_priv WHERE User=%s')]:q.execute(sql,(ident['user'],));row[key]=q.fetchone()[0];assert row[key]==0
  with pymysql.connect(host='127.0.0.1',port=port,user=ident['user'],password=ident['password'],database=db,autocommit=False,ssl={'ca':str(ca),'check_hostname':True}) as c:
   with c.cursor() as s:
    row['positive']={}
    for name,sql in [('fence','SELECT mutations_enabled FROM billing_vehicle_fence WHERE id=1 FOR UPDATE'),('plate_insert',"INSERT INTO vehicle_plate_keys(canonical_plate) VALUES ('OFFICIAL"+v+"')"),('plate_lock',"SELECT canonical_plate FROM vehicle_plate_keys WHERE canonical_plate='OFFICIAL"+v+"' FOR UPDATE")]:s.execute(sql);row['positive'][name]='PASS'
    c.commit();row['negative']={}
    for name,sql in {'fence_id':'UPDATE billing_vehicle_fence SET id=2 WHERE id=1','fence_capability':'UPDATE billing_vehicle_fence SET mutations_enabled=0 WHERE id=1','plate_noop':"UPDATE vehicle_plate_keys SET canonical_plate=canonical_plate WHERE canonical_plate='OFFICIAL"+v+"'",'plate_delete':'DELETE FROM vehicle_plate_keys','vehicle_delete':'DELETE FROM vehicles','ledger_delete':'DELETE FROM vehicle_mutation_requests','config_update':'UPDATE vehicle_billing_config SET config_version=config_version','ledger_payload':"UPDATE vehicle_mutation_requests SET payload_sha256='UNSAFE'",'users_read':'SELECT * FROM users','sessions_read':'SELECT * FROM core_sessions','source_update':'UPDATE invoice_vehicle_line_sources SET vehicle_id=vehicle_id'}.items():
     try:s.execute(sql);raise AssertionError(name+' allowed')
     except pymysql.MySQLError as e:assert e.args[0] in [1142,1143,1644];row['negative'][name]=e.args[0]
     finally:c.rollback()
 root.close();results.append(row);(out/'official-provisioning.json').write_text(json.dumps(results,indent=2),encoding='utf-8');print(v,row['mysql'],row['official_provision'],len(expected),'triggers',len(row['negative']),'denials',flush=True)
