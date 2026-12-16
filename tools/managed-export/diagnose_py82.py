import sys,time,struct,pathlib,os,traceback,json
import pymysql
import argparse
p=argparse.ArgumentParser(description='TEST-only instrumented replay of #82 through eight commits, not acceptance')
p.add_argument('--prototype-directory',type=pathlib.Path,required=True);p.add_argument('--port',type=int,required=True);p.add_argument('--mode',choices=['original','timeout60','no-tracing'],required=True);p.add_argument('--isolated-test-instance',action='store_true',required=True);a=p.parse_args()
base=a.prototype_directory.resolve()
sys.path.insert(0,str(base))
os.environ['ME_PORT']=str(a.port)
original=pymysql.connections.Connection._read_bytes
auth=pymysql.connections.Connection._request_authentication
def read(self,n):
 data=original(self,n)
 if n==4 and getattr(self,'diagnostic_auth',False):
  size=int.from_bytes(data[:3],'little');seq=data[3]
  if seq!=self._next_seq_id and size<4096:
   body=original(self,size)
   code=int.from_bytes(body[1:3],'little') if body and body[0]==255 else None
   print(json.dumps(dict(auth_packet_error=code,sequence=seq,expected=self._next_seq_id,seconds=round(time.monotonic()-self.diagnostic_start,3))),flush=True)
 return data
def authenticate(self):
 self.diagnostic_auth=True;self.diagnostic_start=time.monotonic()
 try:return auth(self)
 finally:self.diagnostic_auth=False
pymysql.connections.Connection._read_bytes=read
pymysql.connections.Connection._request_authentication=authenticate
source=(base/'test_mysql.py').read_text()
source=source.replace("    case('eight_concurrent_real_4MiB_commits_memory_sample',eight_payloads)","    case('eight_concurrent_real_4MiB_commits_memory_sample',eight_payloads)\n    raise SystemExit('DIAGNOSTIC_STOP_AFTER_EIGHT_COMMITS')")
if a.mode=='no-tracing':
 import tracemalloc
 tracemalloc.start=lambda:None;tracemalloc.stop=lambda:None;tracemalloc.get_traced_memory=lambda:(0,0)
c=pymysql.connect(host='127.0.0.1',port=a.port,user='root',password=os.environ.get('ME_TEST_ROOT_PASSWORD',''),autocommit=True)
with c.cursor() as q:q.execute('SELECT @@GLOBAL.connect_timeout');previous=q.fetchone()[0]
try:
 if a.mode=='timeout60':
  with c.cursor() as q:q.execute('SET GLOBAL connect_timeout=60')
 exec(compile(source,str(base/'test_mysql.py'),'exec'),{'__name__':'__main__','__file__':str(base/'test_mysql.py')})
finally:
 if a.mode=='timeout60':
  with c.cursor() as q:q.execute('SET GLOBAL connect_timeout=%s',(previous,))
 c.close()

