"""Isolated TEST-only operator DCL failure checks on a real verified-TLS MySQL server.
Run explicitly with ME_OPERATOR_PROVISION_TEST=1, ME_OPERATOR_TEST_PORT and ME_OPERATOR_TEST_CA.
No installed principals are changed; generated fixtures stay locked for inspection.
"""
import os,secrets,tempfile,unittest
from pathlib import Path
from unittest.mock import patch
import pymysql
import provision,maintenance_fixture,operator_provision

@unittest.skipUnless(os.environ.get('ME_OPERATOR_PROVISION_TEST')=='1','Explicit isolated TEST invocation required')
class OperatorProvisionMySqlTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.port=int(os.environ['ME_OPERATOR_TEST_PORT']);cls.ca=Path(os.environ['ME_OPERATOR_TEST_CA'])
        cls.args=dict(host='127.0.0.1',port=cls.port,user=os.environ.get('ME_ADMIN_USER','root'),password=os.environ.get('ME_ADMIN_PASSWORD',''),autocommit=True,ssl={'ca':str(cls.ca),'check_hostname':True})
        cls.admin=pymysql.connect(**cls.args);tag=secrets.token_hex(4)
        cls.base=provision.provision('127.0.0.1',cls.port,'mep_src_'+tag+'_test','mep_store_'+tag+'_test','mp'+tag,True,cls.ca)
        cls.fixture=maintenance_fixture.stage(cls.admin,'127.0.0.1',cls.port,cls.base['source'],tag,cls.ca)
        cls.prefixes=[]
    @classmethod
    def tearDownClass(cls):
        with cls.admin.cursor() as q:
            users=[x['user'] for f in [cls.base,cls.fixture] for x in f['identities'].values()]
            for prefix in cls.prefixes:
                q.execute('SELECT user FROM mysql.user WHERE user IN (%s,%s)',(prefix+'_backup',prefix+'_residence'));users.extend(x[0] for x in q.fetchall())
            for user in users:q.execute("ALTER USER %s@'127.0.0.1' ACCOUNT LOCK",(user,))
        cls.admin.close()
    def prefix(self):
        p='of'+secrets.token_hex(4);self.prefixes.append(p);return p
    def provision(self,p,**kwargs):
        f=self.fixture
        return operator_provision.provision_operator('127.0.0.1',self.port,f['source'],f['target'],f['residence'],p,self.ca,**kwargs)
    def locked(self,p,expected):
        with self.admin.cursor() as q:
            q.execute('SELECT user,account_locked FROM mysql.user WHERE user IN (%s,%s) ORDER BY user',(p+'_backup',p+'_residence'))
            self.assertEqual(expected,[x[1] for x in q.fetchall()])
    def test_second_principal_collision_leaves_first_locked_and_existing_unchanged(self):
        p=self.prefix()
        with self.admin.cursor() as q:q.execute("CREATE USER %s@'127.0.0.1' ACCOUNT LOCK",(p+'_residence',))
        with self.assertRaises(ValueError):self.provision(p)
        self.locked(p,['Y','Y'])
        with self.admin.cursor() as q:
            q.execute("SHOW GRANTS FOR %s@'127.0.0.1'",(p+'_residence',));self.assertEqual(1,len(q.fetchall()))
    def test_secret_publication_failure_keeps_both_locked(self):
        p=self.prefix()
        with tempfile.TemporaryDirectory() as d:
            f=Path(d)/'existing.json';f.write_text('sentinel')
            with self.assertRaises(FileExistsError):self.provision(p,secrets_path=f)
            self.assertEqual('sentinel',f.read_text())
        self.locked(p,['Y','Y'])
    def test_failure_after_first_unlock_relocks_both(self):
        p=self.prefix();real_connect=pymysql.connect
        class Cursor:
            def __init__(self,q):self.q=q
            def __enter__(self):self.q.__enter__();return self
            def __exit__(self,*a):return self.q.__exit__(*a)
            def __getattr__(self,k):return getattr(self.q,k)
            def execute(self,sql,args=None):
                if 'ACCOUNT UNLOCK' in sql and args[0]==p+'_residence':raise RuntimeError('Injected second unlock failure')
                return self.q.execute(sql,args)
        class Connection:
            def __init__(self,*a,**kw):self.c=real_connect(*a,**kw)
            def __enter__(self):self.c.__enter__();return self
            def __exit__(self,*a):return self.c.__exit__(*a)
            def cursor(self):return Cursor(self.c.cursor())
        with patch.object(operator_provision.pymysql,'connect',Connection):
            with self.assertRaisesRegex(RuntimeError,'Injected'):self.provision(p)
        self.locked(p,['Y','Y'])
    def test_success_publishes_then_unlocks_scoped_tls_credentials(self):
        p=self.prefix()
        with tempfile.TemporaryDirectory() as d:
            f=Path(d)/'operator.json';r=self.provision(p,secrets_path=f);self.assertTrue(f.is_file())
        self.locked(p,['N','N'])
        for role,identity in r['identities'].items():
            args={**self.args,'user':identity['user'],'password':identity['password'],'database':identity['schema']}
            with pymysql.connect(**args) as c:
                with c.cursor() as q:
                    q.execute("SHOW STATUS LIKE 'Ssl_cipher'");self.assertTrue(q.fetchone()[1])
                    for sql in ['SELECT * FROM '+self.base['managed']+'.sessions','CREATE TABLE bypass(id INT)']:
                        with self.assertRaises(pymysql.Error) as failure:q.execute(sql)
                        self.assertIn(failure.exception.args[0],[1044,1142,1227])
            args.pop('ssl');args['ssl_disabled']=True
            with self.assertRaises(pymysql.Error) as failure:pymysql.connect(**args)
            self.assertEqual(1045,failure.exception.args[0])
    def test_missing_verified_ca_refused_before_connect(self):
        f=self.fixture
        with patch.object(operator_provision.pymysql,'connect') as connect:
            with self.assertRaises(ValueError):operator_provision.provision_operator('127.0.0.1',self.port,f['source'],f['target'],f['residence'],self.prefix(),None)
            connect.assert_not_called()

if __name__=='__main__':unittest.main(verbosity=2)
