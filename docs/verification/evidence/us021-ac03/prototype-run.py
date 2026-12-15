import os,subprocess,pathlib,secrets,json,time,xml.etree.ElementTree as ET
r=pathlib.Path('V:/it3180-SE02');o=r/'.tools/us021-ac03';w=pathlib.Path('V:/us021-service');d=o/'prototype';d.mkdir(exist_ok=True)
schema='bm_us021svc_gateway_final_test';pw=secrets.token_hex(24)
mysql=[str(r/'.tools/mysql84/mysql-8.4.0-winx64/bin/mysql.exe'),'--protocol=TCP','--host=127.0.0.1','--port=33334','--user=root']
sql=f"CREATE DATABASE {schema} CHARACTER SET utf8mb4; CREATE USER 'ac03_proto_final'@'127.0.0.1' IDENTIFIED BY '{pw}'; GRANT ALL ON {schema}.* TO 'ac03_proto_final'@'127.0.0.1';"
p=subprocess.run(mysql,input=sql,text=True,capture_output=True);assert p.returncode==0,p.stderr
env=os.environ.copy();env['JAVA_HOME']=str(r/'.tools/jdk17/jdk-17.0.17+10');env['PATH']=env['JAVA_HOME']+'/bin;'+env['PATH'];env.update(BLUEMOON_MYSQL_TEST='1',BLUEMOON_DB_URL=f'jdbc:mysql://127.0.0.1:33334/{schema}?useSSL=false&allowPublicKeyRetrieval=true',BLUEMOON_DB_USERNAME='ac03_proto_final',BLUEMOON_DB_PASSWORD=pw,BLUEMOON_CATALOG_SERVICE_TEST_DB=schema)
start=time.time();cmd=[str(r/'.tools/maven/apache-maven-3.9.9/bin/mvn.cmd'),'-o','-Dtest=ManagedFeeCatalogExportPrototypeMySqlIT','-Dsurefire.useManifestOnlyJar=false','-Djava.io.tmpdir='+str(o/'files'),'test']
with (d/'maven.log').open('w') as f:p=subprocess.run(cmd,cwd=w,env=env,stdout=f,stderr=subprocess.STDOUT)
counts={k:0 for k in ['tests','failures','errors','skipped']}
for original in (w/'target/surefire-reports').glob('TEST-*.xml'):
 if original.stat().st_mtime<start:continue
 tree=ET.parse(original);e=tree.getroot()
 for k in counts:counts[k]+=int(e.attrib.get(k,0))
 for prop in e.findall('properties'):e.remove(prop)
 tree.write(d/original.name,encoding='utf-8',xml_declaration=True)
counts['pass']=counts['tests']-sum(counts[k] for k in ['failures','errors','skipped'])
item=dict(selector='ManagedFeeCatalogExportPrototypeMySqlIT',schema=schema,exit=p.returncode,counts=counts);(o/'prototype-results.json').write_text(json.dumps(item,indent=2));print(json.dumps(item))
