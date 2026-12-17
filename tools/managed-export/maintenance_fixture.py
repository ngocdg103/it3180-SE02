"""TEST only: rebuild the real tracked approved sample recipe, never fabricate BQT provenance."""
import hashlib,re,subprocess
from pathlib import Path
import operator_provision


def stage(admin,host,port,residence,tag,ca):
    repo=Path(__file__).resolve().parents[2];source='mo_src_'+tag+'_test';target='mo_dst_'+tag+'_test'
    entry='SAMPLE-TESTONLY-0900c5a'
    registry={line.split('=',1)[0]:line.split('=',1)[1].strip() for line in (repo/'database/test-env/approved-datasets.properties').read_text(encoding='utf-8').splitlines() if line and not line.startswith('#')}
    commit=registry[entry+'.source_commit'];recipe=registry[entry+'.recipe'].split(',')
    digest=hashlib.sha256(''.join(k+'='+registry[k]+'\n' for k in sorted(registry) if k.startswith(entry+'.')).encode()).hexdigest()
    def apply(q,script):
        for statement in re.sub(r'(?m)^\s*--.*$','',script).split(';'):
            if statement.strip():q.execute(statement)
    with admin.cursor() as q:
        for db in [source,target]:
            q.execute('CREATE DATABASE '+db+' CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci');q.execute('USE '+db)
            for path in recipe:
                if db==target and ('seed' in path or 'sample_users' in path):continue
                script=subprocess.check_output(['git','show',commit+':'+path],cwd=repo).decode('utf-8')
                apply(q,script)
            if db==source:
                q.execute('SET @manifest_id=%s,@source_commit=%s,@manifest_sha256=%s,@confirmed_by=%s',(entry,commit,digest,registry[entry+'.confirmed_by']))
            apply(q,(repo/('database/test-env/mark_sample.sql' if db==source else 'database/test-env/mark_restore_target.sql')).read_text(encoding='utf-8'))
    result=operator_provision.provision_operator(host,port,source,target,residence,'mo'+tag,ca)
    result['dataset_manifest']=entry;result['dataset_commit']=commit;result['dataset_sha256']=digest
    return result
