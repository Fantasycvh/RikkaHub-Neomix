"""Prepare byte-checked Linux prototype assets for the disposable device host only."""
from pathlib import Path, PurePosixPath
import urllib.request, json, hashlib, tarfile, io, gzip, stat, shutil
source=Path(__file__).resolve().parent
repo=source.parents[2]
base=repo/'build/group-linux-probe'
assets=base/'assets/linux-probe'; assets.mkdir(parents=True,exist_ok=True)
cache=base/'downloads';cache.mkdir(exist_ok=True)
lock=json.loads((source/'sources.lock.json').read_text(encoding='utf-8'))
def fetch(name):
    record=lock['downloads'][name];path=cache/name
    if path.exists(): data=path.read_bytes()
    else:
        print('Downloading',name,flush=True)
        with urllib.request.urlopen(record['url'],timeout=120) as response: data=response.read(record['bytes']+1)
    if len(data)!=record['bytes'] or hashlib.sha256(data).hexdigest()!=record['sha256']:
        raise RuntimeError('Locked size/hash mismatch: '+name)
    if not path.exists(): path.write_bytes(data)
    return data
version=lock['v86']
pkg=fetch(f'v86-{version}.tgz')
with tarfile.open(fileobj=io.BytesIO(pkg),mode='r:gz') as tar:
    for member in tar:
        name=PurePosixPath(member.name).name
        if name in ['libv86.js','v86.wasm','LICENSE']:
            (assets/name).write_bytes(tar.extractfile(member).read())
for name in ['seabios.bin','vgabios.bin','bzimage.bin']:(assets/name).write_bytes(fetch(name))
root=fetch(next(name for name in lock['downloads'] if name.startswith('alpine-minirootfs-')))
files={}
def overlay(data):
    with tarfile.open(fileobj=io.BytesIO(data),mode='r:gz',ignore_zeros=True) as t:
        for m in t:
            name=m.name.removeprefix('./').rstrip('/')
            if not name or name.startswith('.') or '..' in PurePosixPath(name).parts: continue
            name=name.lstrip('/')
            if m.isfile() or m.islnk(): files[name]=(stat.S_IFREG|m.mode,t.extractfile(m).read(),0,0)
            elif m.issym(): files[name]=(stat.S_IFLNK|0o777,m.linkname.encode(),0,0)
            elif m.isdir(): files[name]=(stat.S_IFDIR|m.mode,b'',0,0)
overlay(root)
for package in lock['packages']:
    overlay(fetch(package['P']+'-'+package['V']+'.apk'))

init=b'''#!/bin/sh
export PATH=/usr/sbin:/usr/bin:/sbin:/bin
mount -t proc proc /proc
mount -t sysfs sys /sys
mount -t devtmpfs dev /dev
mkdir -p /dev/pts /tmp /workspace
mount -t devpts devpts /dev/pts
stty -F /dev/ttyS0 raw -echo
exec /usr/bin/python3 -u /guest-agent.py </dev/ttyS0 >/dev/ttyS0 2>&1
'''
init=init.replace(b'stty -F',b'ip link set lo up\nip link set eth0 up\nip addr add 192.168.86.100/24 dev eth0\nip route add default via 192.168.86.1\nstty -F')
agent = b'''import sys,json,subprocess
print("LOCAL_LINUX_READY",flush=True)
for line in sys.stdin:
    if len(line)>16384: continue
    try:
        req=json.loads(line)
        result=subprocess.call(["/bin/sh","-c",req["command"]],stdin=subprocess.DEVNULL)
        print("\\nCOMMAND_EXIT_"+str(result),flush=True)
    except Exception as exc:
        print("AGENT_ERROR:"+str(exc),flush=True)
'''
files['guest-agent.py']=(stat.S_IFREG|0o644,agent,0,0)
files['init']=(stat.S_IFREG|0o755,init,0,0)
files['etc/hosts']=(stat.S_IFREG|0o644,b'127.0.0.1 localhost\n192.0.2.1 fixture.invalid\n192.0.2.2 example.com\n',0,0)
certs=[data for name,(mode,data,major,minor) in files.items() if name.startswith('usr/share/ca-certificates/') and name.endswith('.crt')]
assert len(certs)>100
bundle=b'\n'.join(certs)
for name in ['etc/ssl/cert.pem','etc/ssl/certs/ca-certificates.crt']: files[name]=(stat.S_IFREG|0o644,bundle,0,0)

files['etc/resolv.conf']=(stat.S_IFREG|0o644,b'nameserver 192.168.86.1\n',0,0)
for path,major,minor in [('dev/console',5,1),('dev/ttyS0',4,64),('dev/null',1,3)]: files[path]=(stat.S_IFCHR|0o600,b'',major,minor)
for path in list(files):
    for parent in PurePosixPath(path).parents:
        if str(parent)!='.':files.setdefault(str(parent),(stat.S_IFDIR|0o755,b'',0,0))
out=bytearray()
def entry(name,mode,data,major=0,minor=0):
    encoded=name.encode()+b'\0'
    values=[len(out)//4+1,mode,0,0,1,0,len(data),0,0,major,minor,len(encoded),0]
    out.extend(b'070701'+''.join(f'{n:08x}' for n in values).encode()+encoded)
    out.extend(b'\0'*((-len(out))%4));out.extend(data);out.extend(b'\0'*((-len(out))%4))
for path,(mode,data,major,minor) in sorted(files.items()):entry(path,mode,data,major,minor)
entry('TRAILER!!!',0,b'')
(assets/'initrd.bin').write_bytes(gzip.compress(bytes(out),compresslevel=6,mtime=0))
for name,record in lock['outputs'].items():
    data=(assets/name).read_bytes()
    if len(data)!=record['bytes'] or hashlib.sha256(data).hexdigest()!=record['sha256']:
        raise RuntimeError('Generated asset differs from locked image: '+name)
for name in ['index.html','runner.js']:shutil.copyfile(source/name,assets/name)
print('Prepared verified prototype assets:',assets,flush=True)
