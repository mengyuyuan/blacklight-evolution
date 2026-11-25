"""Replay two ordinary network clients over a clean dedicated restart; requires existing local QA launch specs."""
from pathlib import Path
import json,sys,shutil,os,subprocess,hashlib,time
repo=Path.cwd();qa=repo.parent/'blacklight-swarm-qa';cfg=json.loads((qa/'field-duo/launch.json').read_text('utf8'));run=Path(sys.argv[1]).resolve();run.mkdir(exist_ok=False);classes=run/'qa-classes';classes.mkdir()
version=next(line.partition('=')[2] for line in (repo/'gradle.properties').read_text('utf8').splitlines() if line.startswith('mod_version='))
jar,=(repo/'build/libs').glob('*'+version+'-bundled.jar');port=25797 if '--soak' in sys.argv else 25796
lib=lambda spec:[p for p in spec['classpath'].split(';') if p.endswith('.jar') and not Path(p).name.startswith('xz-')];java=Path(cfg['client']['java']);subprocess.run([java.with_name('javac.exe'),'-encoding','UTF-8','-proc:none','-d',classes,*list((repo/'src/civicDuo/java').rglob('*.java'))],env={**os.environ,'CLASSPATH':';'.join([str(jar.resolve()),*lib(cfg['client'])])},check=True)
dirs=('server','Commander','Observer');[(run/n).mkdir() for n in dirs];shutil.copy2(qa/'field-duo/session-02-fixed/server/eula.txt',run/'server/eula.txt');(run/'server/server.properties').write_text(f'server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\nenforce-secure-profile=false\nview-distance=4\nsimulation-distance=4\nspawn-protection=0\nmax-tick-time=-1\nlevel-type=minecraft\\:flat\nlevel-seed=7716\ngenerate-structures=false\ndifficulty=normal\nspawn-monsters=false\n','ascii');
for n in dirs[1:]:
    (run/n/'config').mkdir();(run/n/'config/fml.toml').write_text('earlyWindowControl=false\nversionCheck=false\n');(run/n/'options.txt').write_text('version:3955\nlang:zh_cn\nsoundCategory_master:0.0\nonboardAccessibility:false\npauseOnLostFocus:false\nrenderDistance:4\nsimulationDistance:4\nmaxFps:20\nguiScale:2\ntutorialStep:none\n')
(run/'tested.json').write_text(json.dumps({'sha256':hashlib.sha256(jar.read_bytes()).hexdigest(),'jar':jar.name}),'utf8')
def launch(phase,name):
    server=name=='server';key='server' if server else 'client';spec=cfg[key];base=qa/'build/moddev' if server else repo/'build/siege-probe/moddev';legacy=run/(key+'Legacy.txt');legacy.write_text('\n'.join(p for p in (base/(key+'LegacyClasspath.txt')).read_text('utf8').splitlines() if not Path(p).name.startswith('xz-'))+'\n','utf8');cmd=[java,'-Dfml.modFolders=blacklight%%'+str(classes)+';blacklight%%'+str(jar.resolve()),'@'+str((base/(key+'RunVmArgs.txt')).resolve()),'-DlegacyClassPath.file='+str(legacy),'-Xmx1800m','-XX:ActiveProcessorCount=3','-Dfile.encoding=UTF-8','-Dduo.phase='+phase,'-Dduo.output='+str(run),'-cp',';'.join(lib(spec)),spec['main'],'@'+str((base/(key+'RunProgramArgs.txt')).resolve())];
    if '--soak' in sys.argv:cmd.insert(1,'-Dduo.soak=true')
    if not server:cmd+=['--quickPlayMultiplayer',f'127.0.0.1:{port}','--username',name,'--width','800','--height','480']
    with (run/(phase+'-'+name+'.log')).open('wb') as f:return subprocess.Popen(cmd,cwd=run/name,stdin=subprocess.PIPE if server else subprocess.DEVNULL,stdout=f,stderr=subprocess.STDOUT)
def wait(predicate,ps,seconds):
    until=time.monotonic()+seconds
    while not predicate():
        if (run/'FAILED').exists() or any(p.poll() is not None for p in ps) or time.monotonic()>until:raise RuntimeError(str(run)+' '+((run/'FAILED').read_text() if (run/'FAILED').exists() else 'process stopped or timeout'))
        time.sleep(1)
for phase in ('first','reload'):
    ps=[]
    try:
        server=launch(phase,'server');ps.append(server);wait(lambda:b'For help, type "help"' in (run/(phase+'-server.log')).read_bytes(),ps,160)
        for n in dirs[1:]:ps.append(launch(phase,n))
        wait(lambda:(run/(phase+'.complete')).is_file(),ps,530);server.stdin.write(b'stop\n');server.stdin.flush();[p.wait(timeout=60) for p in ps];print((run/(phase+'-civic.txt')).read_text(),flush=True)
    finally:
        for p in ps:
            if p.poll() is None:p.terminate();p.wait(timeout=20)
