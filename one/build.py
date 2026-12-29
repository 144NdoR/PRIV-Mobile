"""The one app for players: WinHub 2.0 (work/winhub, its official release) with our first-start screen, downloader and private server in it.
Changes: our code beside WinHub's (one/src), a manifest that opens our screen, an own package name, icon, name and fewer permissions.
python one/build.py [test]   test: adb may look into the app's own folder (run-as)."""
import io, os, shutil, struct, subprocess, sys, zipfile, zlib
from pathlib import Path
HERE = Path(__file__).resolve().parent; ROOT = HERE.parent; sys.path.insert(0, str(HERE)); import axml
from axml import BOOL, HEX, INT, REF, STRING, Element
TEST = 'test' in sys.argv; OLD, NEW = 'com.winhub.hernandez', 'com.phantom.parade'
VERSION, NAME = 18, '1.1'
SDK = Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk'; BT, LIB = SDK / 'build-tools/36.0.0', SDK / 'platforms/android-37.0/android.jar'
J = Path('C:/Program Files/Android/openjdk/jdk-21.0.8/bin'); XZ = 'C:/Program Files/Android/Android Studio/lib/intellij.libraries.xz.jar'
HUB, OUT = ROOT / 'work/winhub/winhub-2.0-standard.apk', HERE / 'out'
run = lambda *a: subprocess.run([str(x) for x in a], check=True)


def code() -> bytes:
    shutil.rmtree(OUT / 'c', ignore_errors=True); (OUT / 'c').mkdir(parents=True); (OUT / 'd').mkdir(exist_ok=True)
    run(J / 'javac.exe', '-nowarn', '-Xlint:-options', '-source', '11', '-target', '11', '-encoding', 'UTF-8', '-cp', f'{LIB};{XZ}', '-d', OUT / 'c', *HERE.glob('src/**/*.java'), *HERE.glob('stubs/**/*.java'))
    run(J / 'java.exe', '-cp', BT / 'lib/d8.jar', 'com.android.tools.r8.D8', '--release', '--min-api', '26', '--lib', LIB, '--classpath', XZ, '--classpath', OUT / 'c', '--output', OUT / 'd', *(OUT / 'c/com/phantom').rglob('*.class'))
    return (OUT / 'd/classes.dex').read_bytes()


def manifest(raw: bytes) -> bytes:
    top = axml.read(raw); app = next(c for c in top.children if c.name == 'application'); N = 0x01010003
    assert axml.read(axml.write(top)).get('package') == OLD
    top.put('package', None, STRING, NEW); top.put('versionCode', 0x0101021B, INT, VERSION); top.put('versionName', 0x0101021C, STRING, NAME)
    for e in top.all():
        if (a := e.get('authorities')): e.put('authorities', 0x01010018, STRING, a.replace(OLD, NEW))
        if e.name in ('permission', 'uses-permission') and e.get('name').startswith(OLD): e.put('name', N, STRING, e.get('name').replace(OLD, NEW))
    away = {'MANAGE_EXTERNAL_STORAGE', 'READ_EXTERNAL_STORAGE', 'WRITE_EXTERNAL_STORAGE', 'RECORD_AUDIO', 'REQUEST_INSTALL_PACKAGES', 'INSTALL_SHORTCUT', 'BLUETOOTH_CONNECT'}
    top.children = [c for c in top.children if not (c.name == 'uses-permission' and c.get('name').rsplit('.', 1)[-1] in away)]
    app.children = [c for c in app.children if c.name != 'activity-alias']                       # WinHub's own ways in
    app.put('label', 0x01010001, STRING, 'JJKPP'); app.drop('roundIcon')
    if TEST: app.put('debuggable', 0x0101000F, BOOL, 0xFFFFFFFF)
    named = lambda tag, name: Element(tag, [('name', N, STRING, name)])
    app.children.append(Element('activity', [('name', N, STRING, 'com.phantom.jjkpp.Setup'), ('exported', 0x01010010, BOOL, 0xFFFFFFFF), ('theme', 0x01010000, REF, 0x01030237),      # Theme.Material.NoActionBar
        ('launchMode', 0x0101001D, INT, 1), ('configChanges', 0x0101001F, HEX, 0x1DF0)],
        [Element('intent-filter', (), [named('action', 'android.intent.action.MAIN'), named('category', 'android.intent.category.LAUNCHER')])]))
    app.children.append(Element('service', [('name', N, STRING, 'com.phantom.jjkpp.Work'), ('exported', 0x01010010, BOOL, 0), ('foregroundServiceType', 0x01010599, HEX, 1)]))
    app.children.append(Element('provider', [('name', N, STRING, 'com.phantom.jjkpp.First'), ('exported', 0x01010010, BOOL, 0), ('authorities', 0x01010018, STRING, NEW + '.first'), ('initOrder', 0x0101001A, INT, 1000)]))
    return axml.write(top)


def table(raw: bytes) -> bytes:
    """resources.arsc: its package's name, which WinHub's code looks its own texts up by."""
    old = OLD.encode('utf-16le').ljust(256, b'\0'); assert raw.count(old) == 1
    return raw.replace(old, NEW.encode('utf-16le').ljust(256, b'\0'))


def icons(z) -> dict:
    from PIL import Image
    listing = subprocess.run([str(BT / 'aapt2.exe'), 'dump', 'resources', str(HUB)], capture_output=True, text=True, encoding='utf-8').stdout
    art, layer, out = Image.open(ROOT / 'jjkpp/icon.png').convert('RGBA'), Image.open(ROOT / 'jjkpp/res/mipmap-xxxhdpi/art.png').convert('RGBA'), {}
    for which, picture in (('ic_launcher', art), ('ic_launcher_foreground', layer), ('ic_launcher_background', layer)):         # the last two: the layers phones cut their own shape from
        for line in listing.split(f' mipmap/{which}\n')[1].split('resource 0x')[0].splitlines():
            if '(file)' in line and line.rstrip().endswith('type=PNG'):
                name = line.split('(file) ')[1].split()[0]; b = io.BytesIO(); picture.resize(Image.open(io.BytesIO(z.read(name))).size, Image.LANCZOS).save(b, 'PNG'); out[name] = b.getvalue()
    for name in z.namelist():                               # the loading screen's wall of other games' covers
        if name.startswith('assets/covers/') and name.endswith('.jpg'):
            tile = Image.new('RGB', (300, 450)); n = zlib.crc32(name.encode()) % 40
            tile.putdata([(18 + n // 2 + y // 14, 11 + y // 40, 28 + n + y // 6) for y in range(450) for _x in range(300)]); face = art.resize((210, 210), Image.LANCZOS); tile.paste(face, (45, 120), face)
            b = io.BytesIO(); tile.save(b, 'JPEG', quality=80); out[name] = b.getvalue()
    b = io.BytesIO(); art.resize((288, 288), Image.LANCZOS).save(b, 'PNG'); out['assets/jjkpp/icon.png'] = b.getvalue(); return out


def server() -> Path:
    """work/phone without anything of a player and without the kept gateway answer: the server asks for that itself."""
    to, phone = OUT / 'phantom.zip', ROOT / 'work/phone'; no = ('phantom/app/private-server/account', 'phantom/app/private-server/gateway.json', 'phantom/app/private-server/app/')
    newest = max(p.stat().st_mtime for p in phone.rglob('*') if p.is_file())
    if not to.exists() or to.stat().st_mtime < newest:
        with zipfile.ZipFile(to, 'w', zipfile.ZIP_DEFLATED, compresslevel=6) as z:
            for p in sorted(phone.rglob('*')):
                if p.is_file() and not (r := p.relative_to(phone).as_posix()).startswith(no) and not r.endswith('.log'): z.write(p, r)
    return to


def build():
    OUT.mkdir(exist_ok=True); raw = OUT / 'raw.apk'
    with zipfile.ZipFile(HUB) as z, open(HUB, 'rb') as hub, open(raw, 'wb') as out:
        change = {'AndroidManifest.xml': manifest(z.read('AndroidManifest.xml')), 'resources.arsc': table(z.read('resources.arsc')), **icons(z), 'assets/jjkpp/needed.gz': (HERE / 'raw/needed.gz').read_bytes(), 'assets/jjkpp/client.gz': (HERE / 'raw/client.gz').read_bytes(),
            **{f'assets/jjkpp/licences/{p.name}': p.read_bytes() for p in (ROOT / 'LICENSE', *sorted((ROOT / 'licences').iterdir()))}}
        count = sum(i.filename.startswith('classes') and i.filename.endswith('.dex') for i in z.infolist()); change[f'classes{count + 1}.dex'] = code()
        index = []

        def put(name, method, crc, packed, size, copy):     # an entry, its data at a multiple of four (of a page for libraries kept as they are)
            step = 16384 if name.endswith('.so') and method == 0 else 4; n = name.encode(); extra = b'\0' * (-(out.tell() + 30 + len(n)) % step)
            index.append((n, method, crc, packed, size, out.tell())); out.write(struct.pack('<4sHHHHHIIIHH', b'PK\3\4', 20, 0x800, method, 0, 0x21, crc, packed, size, len(n), len(extra)) + n + extra); copy()
        for i in z.infolist():
            if i.filename in change or i.filename.startswith('META-INF/') and i.filename.endswith(('.SF', '.RSA', '.DSA', '.EC', 'MANIFEST.MF')): continue

            def copy():
                hub.seek(i.header_offset + 26); a, b = struct.unpack('<HH', hub.read(4)); hub.seek(a + b, 1); left = i.compress_size
                while left: d = hub.read(min(left, 1 << 20)); out.write(d); left -= len(d)
            put(i.filename, i.compress_type, i.CRC, i.compress_size, i.file_size, copy)
        for name, data in change.items(): put(name, 0, zlib.crc32(data), len(data), len(data), lambda: out.write(data))
        ours = server(); crc = 0
        with open(ours, 'rb') as f:
            while d := f.read(1 << 20): crc = zlib.crc32(d, crc)
        with open(ours, 'rb') as f: put('assets/jjkpp/phantom.zip', 0, crc, ours.stat().st_size, ours.stat().st_size, lambda: shutil.copyfileobj(f, out, 1 << 20))
        start = out.tell()
        for n, method, crc, packed, size, at in index: out.write(struct.pack('<4sHHHHHHIIIHHHHHII', b'PK\1\2', 20, 20, 0x800, method, 0, 0x21, crc, packed, size, len(n), 0, 0, 0, 0, 0, at) + n)
        out.write(struct.pack('<4sHHHHIIH', b'PK\5\6', 0, 0, len(index), len(index), out.tell() - start, start, 0))
    apk = OUT / ('JJKPP-test.apk' if TEST else f'JJKPP-Mobile-V{NAME}.apk')
    run(J / 'java.exe', '-jar', BT / 'lib/apksigner.jar', 'sign', '--ks', ROOT / 'jjkpp/jjkpp.keystore', '--ks-pass', f'file:{ROOT / "jjkpp/keystore-pass.txt"}', '--alignment-preserved', 'true', '--out', apk, raw); raw.unlink()
    print(apk, apk.stat().st_size >> 20, 'MB')


build()
