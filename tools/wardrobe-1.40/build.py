"""Build with Python 3, JDK 17 and the matching Forge 47.4.10 compile classpath."""
import os,subprocess,zipfile,hashlib,sys,io
from pathlib import Path
root=Path(__file__).resolve().parent
base=root/'src/main'
javac=os.environ.get('JAVAC','javac')
import tempfile,atexit
binaries=tempfile.TemporaryDirectory()
atexit.register(binaries.cleanup)
out=Path(binaries.name)
out.mkdir(exist_ok=True)
production=Path(sys.argv[1])
assert hashlib.sha256(production.read_bytes()).hexdigest()=='d0a3c29d5ee942b3be620651f0b6e3fc04c454ac81911c003f82a70f5c6b8c21'
args=['-encoding','UTF-8','-proc:none','--release','17','-d',str(out),'-classpath',str(production)+os.pathsep+os.environ['WARDROBE_CLASS_PATH']]
subprocess.run([javac,*args,*[str(p) for p in sorted((base/'java').rglob('*.java'))]],check=True)
def archive(path,files):
 with zipfile.ZipFile(path,'w',zipfile.ZIP_DEFLATED) as z:
  for n,raw in files.items():
   item=zipfile.ZipInfo(n,(2026,12,22,0,0,0))
   z.writestr(item,raw,compress_type=zipfile.ZIP_DEFLATED,compresslevel=9)
 with zipfile.ZipFile(path) as z:assert not z.testzip()
 print(path.name,path.stat().st_size,hashlib.sha256(path.read_bytes()).hexdigest())
jar='Blacklight-Wardrobe-Fix-1.0.0-MC1.20.1-Forge'
files={'META-INF/MANIFEST.MF':b'Manifest-Version: 1.0\r\nMixinConfigs: blacklight_wardrobe_fix.mixins.json\r\n\r\n'}
for top in [out,base/'resources']:
 for f in sorted(top.rglob('*')):
  if f.is_file():files[f.relative_to(top).as_posix()]=f.read_bytes()
assert len([n for n in files if n.endswith('.class')])==2
files['LICENSE']=(root/'LICENSE').read_bytes()
files['README.txt']=(root/'README.txt').read_bytes()
for f in sorted((base/'java').rglob('*.java')):files['source/'+f.relative_to(base/'java').as_posix()]=f.read_bytes()
files['source/build.py']=Path(__file__).read_bytes()
archive(root/(jar+'.jar'),files)
src={f.relative_to(root).as_posix():f.read_bytes() for f in sorted(base.rglob('*')) if f.is_file()}
src.update({f:(root/f).read_bytes()for f in ['LICENSE','README.txt','build.py']})
archive(root/(jar+'-source.zip'),src)
