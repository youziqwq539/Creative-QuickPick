"""Exercise the release JAR over loopback TCP with two isolated dev clients.

Requires a local Minecraft 26.3 vanilla server JAR and an initialized, dedicated
test directory. Never accepts the license or connects to an external server.
"""
import hashlib
import json
import os
import re
import socket
import subprocess
import time
import uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
VERSION = re.search(r"(?m)^mod_version=(.+)$", (ROOT / 'gradle.properties').read_text()).group(1).strip()
BASE = ROOT / 'run' / 'fabric-26.3' / VERSION / 'network'
SERVER = BASE / 'vanilla'
JAR = Path.home() / '.gradle/caches/fabric-loom/26.3/minecraft-server.jar'
JAVA = Path(os.environ['JAVA_HOME']) / 'bin' / ('java.exe' if os.name == 'nt' else 'java')
WRAPPER = ROOT / ('gradlew.bat' if os.name == 'nt' else 'gradlew')
SESSION = 'local-' + uuid.uuid4().hex[:10]
RUN = BASE / SESSION
CONTROL = RUN / 'control'
QUIET = getattr(subprocess, 'CREATE_NO_WINDOW', 0)
TESTER = 'QPTester'
PEER = 'QPObserver'

def configure(port):
    if hashlib.sha1(JAR.read_bytes()).hexdigest() != '33680f5f2ac32864d6d7cf5e56a705fdb3e05f4c':
        raise RuntimeError('Expected the original 26.3 server.jar')
    if not (SERVER / 'eula.txt').is_file() or 'eula=true' not in (SERVER / 'eula.txt').read_text().splitlines():
        raise RuntimeError('An authorized, initialized vanilla test server is required')
    if SERVER.is_symlink() or SERVER.resolve() != SERVER or (SERVER / 'mods').exists() or (SERVER / 'plugins').exists():
        raise RuntimeError('Expected isolated vanilla working directory')
    if (SERVER / 'ops.json').exists() and json.loads((SERVER / 'ops.json').read_text()):
        raise RuntimeError('Operators are not expected on this test instance')
    if (SERVER / SESSION).exists():
        raise RuntimeError('Existing test world')
    CONTROL.mkdir(parents=True)
    for role in ('peer', 'tester'):
        client = RUN / role
        client.mkdir()
        # The observer only needs a few frames to confirm the other player's held item.
        fps = 20 if role == 'peer' else 60
        (client/'options.txt').write_text(f'pauseOnLostFocus:false\nguiScale:2\nrenderDistance:5\nmaxFps:{fps}\nsoundCategory_master:0.0\n')
    props = {
        'server-ip': '127.0.0.1', 'server-port': port, 'max-players': 2, 'online-mode': 'false',
        'white-list': 'true', 'enforce-whitelist': 'true', 'enforce-secure-profile': 'false',
        'enable-query': 'false', 'enable-rcon': 'false', 'enable-status': 'false',
        'level-name': SESSION, 'level-type': 'minecraft:flat', 'generate-structures': 'false',
        'generator-settings': json.dumps({'biome': 'minecraft:plains', 'layers': [
            {'block':'minecraft:bedrock','height':1}, {'block':'minecraft:dirt','height':2},
            {'block':'minecraft:grass_block','height':1}]}),
        'level-seed': '20261213', 'difficulty': 'peaceful', 'gamemode': 'creative',
        'view-distance': 4, 'simulation-distance': 4, 'spawn-protection': 0,
        'spawn-animals': 'false', 'spawn-monsters': 'false', 'spawn-npcs': 'false',
        'allow-flight': 'true', 'sync-chunk-writes': 'true', 'motd': 'QuickPick loopback checks'
    }
    (SERVER/'server.properties').write_text(''.join(f'{k}={v}\n' for k,v in props.items()),encoding='ascii')
    players = []
    for name in (TESTER,PEER):
        offline_id = uuid.UUID(bytes=hashlib.md5(('OfflinePlayer:'+name).encode()).digest(),version=3)
        players.append({'uuid':str(offline_id),'name':name})
    (SERVER/'whitelist.json').write_text(json.dumps(players))

def read_log(role):
    file = RUN / (role+'.log')
    return file.read_text(encoding='utf-8', errors='replace') if file.exists() else ''

def launch(role,args,cwd):
    with (RUN / (role+'.log')).open('wb') as out:
        return subprocess.Popen(args, cwd=cwd, stdin=subprocess.PIPE if role=='server' else subprocess.DEVNULL,
            stdout=out, stderr=subprocess.STDOUT, creationflags=QUIET)

def stack_value(stack):
    item = re.search(r'\bid:\s*"minecraft:([^"]+)"', stack).group(1)
    count = re.search(r'\bcount:\s*(\d+)', stack)
    return item, int(count.group(1)) if count else 1

def inventory_slots(raw):
    # These checks use plain stacks only. Armor and offhand are stored in equipment in 26.3.
    slots = {}
    for stack in re.findall(r'\{([^{}]+)\}', raw):
        number = int(re.search(r'\bSlot:\s*(\d+)b?', stack).group(1))
        slots[number] = stack_value(stack)
    return slots

def run():
    with socket.socket() as reserved:
        reserved.bind(('127.0.0.1',0))
        port = reserved.getsockname()[1]
        configure(port)
    print('Session:',SESSION,'on 127.0.0.1',port,flush=True)
    clients = {}
    server = launch('server',[JAVA,'-Xmx1500m','-XX:ActiveProcessorCount=4','-jar',JAR,'nogui'], SERVER)
    def command(text):
        server.stdin.write((text+'\n').encode('ascii'))
        server.stdin.flush()
    def wait_for(check,description,timeout=75):
        deadline = time.monotonic()+timeout
        while not check():
            if server.poll() is not None:
                raise RuntimeError('Server exited: '+read_log('server')[-700:])
            for name,proc in clients.items():
                if proc.poll() is not None or (CONTROL/'tester-failed').exists() or re.search(r'\[QP-(?:NET|PEER)\] (?:FAIL|Refusing)',read_log(name)):
                    raise RuntimeError('Failure awaiting '+description+', inspect '+str(RUN))
            if time.monotonic()>=deadline:
                raise TimeoutError(description)
            time.sleep(.16)
        print('OK',description,flush=True)
    def mark(name):
        (CONTROL/name).write_text('ok')
    def sync(name,timeout=65):
        wait_for(lambda: (CONTROL/name).exists(),name,timeout)
    def query(text,needle):
        start = len(read_log('server'))
        command(text)
        def matches():
            return [line for line in read_log('server')[start:].splitlines() if needle in line]
        wait_for(matches,text,10)
        line = matches()[-1]
        print(line,flush=True)
        return line.split(needle,1)[1].strip()
    def inventory(name,expected):
        raw = query('data get entity '+name+' Inventory',name+' has the following entity data:')
        actual = inventory_slots(raw)
        if actual != expected or (not expected and raw != '[]'):
            raise AssertionError(f'{name} expected {expected}, got {raw}')
    def equipment(name):
        raw = query('data get entity '+name+' equipment',name+' has the following entity data:')
        actual = {slot: stack_value(stack)
                  for slot, stack in re.findall(r'(\w+):\s*\{([^{}]+)\}', raw)}
        if actual != {'head': ('diamond_helmet', 1), 'offhand': ('torch', 1)}:
            raise AssertionError(f'{name} unexpected equipment: {raw}')
    ok=False
    try:
        wait_for(lambda:'Done (' in read_log('server'),'Vanilla server online',80)
        if f'127.0.0.1:{port}' not in read_log('server'):
            raise RuntimeError('Missing loopback bind confirmation')
        command('gamerule minecraft:spawn_mobs false')
        command('gamerule minecraft:advance_time false')
        command('time set noon')
        for role in ('peer','tester'):
            # Gradle tracks the previous compileJava outputs per project cache.
            # Sharing it across two concurrent roles can purge the other client's classes.
            clients[role]=launch(role,[WRAPPER,'--offline','--project-cache-dir',ROOT/'build'/('cache-'+role),
                f'-PnetRole={role}',f'-PnetSession={SESSION}',
                f'-PnetPort={port}','runClient'], ROOT)
            # Let the observer finish its handshake before starting the heavier tester.
            sync(role+'-ready',155)
        connected=query('list','players online:')
        if not all(name in connected for name in (PEER,TESTER)):
            raise RuntimeError('Expected two players')
        command('tp QPObserver 0.5 -60 0.5 -90 0')
        command('tp QPTester 4.0 -60 0.5 90 0')
        time.sleep(1.5)
        inventory(TESTER,{})
        inventory(PEER,{})
        mark('start')
        sync('first-done')
        sync('peer-saw-pickaxe',25)
        time.sleep(.5)
        items={0:('diamond_pickaxe',1),2:('stone',64)}
        inventory(TESTER,items)
        inventory(PEER,{})
        mark('first-ok')
        sync('equipped')
        items[8] = ('oak_log', 1)
        inventory(TESTER,items)
        equipment(TESTER)
        inventory(PEER,{})
        command('save-all flush')
        time.sleep(.6)
        mark('reconnect')
        sync('rejoined')
        if read_log('server').count('QPTester joined the game')!=2:
            raise AssertionError('Expected an actual second login')
        inventory(TESTER,items)
        equipment(TESTER)
        inventory(PEER,{})
        command('gamemode survival QPTester')
        sync('survival-ok')
        inventory(TESTER,items)
        equipment(TESTER)
        command('gamemode creative QPTester')
        sync('tester-ok')
        inventory(TESTER,items)
        equipment(TESTER)
        inventory(PEER,{})
        mark('finish')
        for name,p in clients.items():
            if p.wait(timeout=45)!=0: raise RuntimeError(name+' failed to exit')
        if '[QP-PEER] Finished with 0 failure(s)' not in read_log('peer'):
            raise RuntimeError('Observer evidence missing')
        ok=True
    finally:
        mark('finish')
        if not ok: mark('abort')
        if server.poll() is None:
            command('stop')
            try: server.wait(timeout=40)
            except subprocess.TimeoutExpired: server.terminate()
        for p in clients.values():
            if p.poll() is None:
                try: p.wait(timeout=30)
                except subprocess.TimeoutExpired: p.terminate()
    if server.returncode!=0: raise RuntimeError('Unclean shutdown')
    print('PASS',SESSION,'server and clients stopped',flush=True)

if __name__=='__main__':
    run()
