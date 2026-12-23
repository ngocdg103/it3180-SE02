from pathlib import Path
import json,pymysql
r=Path('V:/it3180-SE02');o=r/'.tools/us015-ui-delta-review';manifest=json.loads((r/'.worktrees/us022-vehicle-dao/database/managed-export/desktop-grants.json').read_text());rows=[]
for v in ['84','80']:
 p=json.loads(Path('V:/bluemoon-tools/us022-live-private/official'+v+'.json').read_text());ident=p['identities']['desktop'];user=ident['user'];db=p['source'];grantee="'"+user+"'@'127.0.0.1'"
 c=pymysql.connect(host='127.0.0.1',port=p['port'],user='root',autocommit=True,ssl={'ca':str(r/'.tools/us022-mysql/tls/ca.pem'),'check_hostname':True})
 with c.cursor() as q:
  expected_tables=set();expected_columns=set()
  for table,rights in manifest['source_tables'].items():
   for privilege,cols in rights.items():
    if cols is True:expected_tables.add((db,table,privilege,'NO'))
    else:expected_columns.update((db,table,col,privilege,'NO') for col in cols)
  q.execute('SELECT TABLE_SCHEMA,TABLE_NAME,PRIVILEGE_TYPE,IS_GRANTABLE FROM information_schema.TABLE_PRIVILEGES WHERE GRANTEE=%s',(grantee,));assert set(q.fetchall())==expected_tables
  q.execute('SELECT TABLE_SCHEMA,TABLE_NAME,COLUMN_NAME,PRIVILEGE_TYPE,IS_GRANTABLE FROM information_schema.COLUMN_PRIVILEGES WHERE GRANTEE=%s',(grantee,));assert set(q.fetchall())==expected_columns
  q.execute('SELECT PRIVILEGE_TYPE FROM information_schema.USER_PRIVILEGES WHERE GRANTEE=%s',(grantee,));assert set(q.fetchall())<={('USAGE',)}
  q.execute('SELECT COUNT(*) FROM information_schema.SCHEMA_PRIVILEGES WHERE GRANTEE=%s',(grantee,));assert q.fetchone()[0]==0
  q.execute('SELECT Db,Routine_name,Routine_type,Proc_priv FROM mysql.procs_priv WHERE User=%s',(user,));assert q.fetchall()==((db,'append_desktop_audit','PROCEDURE','Execute'),)
  q.execute('SELECT @@mandatory_roles');assert q.fetchone()[0]==''
 c.close();rows.append({'engine':p['mysql'],'manifest_table_privileges':len(expected_tables),'manifest_column_privileges':len(expected_columns),'exact_manifest':'PASS','schema_global_grant_option':'NONE','routine':'append_desktop_audit EXECUTE only'})
(o/'effective-grants-exact.json').write_text(json.dumps(rows,indent=2),encoding='utf-8');print(rows)
