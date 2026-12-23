"""Exercise only the signed Health release on a clean Android emulator."""
import hashlib, os, pathlib, re, subprocess as sp, sys, time, zipfile
import xml.etree.ElementTree as ET

pkg='com.thedynamiclinker.yhwh.health.mobile'
activity=pkg+'/com.thedynamiclinker.yhwh.health.MainActivity'
if sys.argv[1]=='download':
    signer='84d701e4a2c03b2dce1496a2733ba51f662e91d8601574cc72e4a9b8e1461467'
    tool=os.environ['ANDROID_HOME']+'/build-tools/35.0.0/apksigner'
    path=pathlib.Path('health.apk')
    for host in ('ld0.org','thedynamiclinker.com'):
        sp.check_call(['curl','-fsSL','--retry','3','--max-time','90','https://'+host+'/yhwh/android/yhwh-health-2.apk','-o',str(path)])
        assert hashlib.sha256(path.read_bytes()).hexdigest()=='fbed8b488a4591f6a21b1f0964130b2a4d054a93272da02b4abd83115d757907'
    assert signer in sp.check_output([tool,'verify','--print-certs',str(path)]).decode()
    with zipfile.ZipFile(path) as z:
        assert hashlib.sha256(z.read('assets/agent/workshop.js')).hexdigest()=='065d39057b848662fa942c1883ddfe34ca3604bce14d97afbd6b10e87f143123'
        assert not any(b'SignInFixture' in z.read(f) for f in z.namelist() if f.endswith('.dex'))
    print('Both signed releases and Health workshop confirmed.')
    sys.exit(0)

assert sys.argv[1]=='device'
def adb(*args):
    return sp.check_output(['adb','-e',*args],timeout=25,stderr=sp.STDOUT).decode(errors='replace')
assert adb('shell','getprop','ro.kernel.qemu').strip()=='1' or adb('shell','getprop','ro.boot.qemu').strip()=='1'
w,h=map(int,re.findall(r'(\d+)x(\d+)',adb('shell','wm','size'))[-1])
def look(label,hit=False,swipe=False):
    for trial in range(12):
        time.sleep(.8)
        try:
            adb('shell','uiautomator','dump','/data/local/tmp/check.xml')
            xml=ET.fromstring(adb('exec-out','cat','/data/local/tmp/check.xml'))
        except (sp.SubprocessError,ET.ParseError):continue
        rows=[]
        if trial in (2,5,9):
            print('Visible packages',sorted(set(n.get('package','') for n in xml.iter('node'))),flush=True)
        for node in xml.iter('node'):
            if node.get('package')!=pkg:continue
            line=' '.join((node.get('text','')+' '+node.get('content-desc','')).split()).lower()
            x,y,r,b=map(int,re.findall(r'-?\d+',node.get('bounds')))
            if line and x<r and y<b and b>0 and y<h:rows.append((line,node.get('class',''),x,y,r,b))
        matches=[s for s in rows if label.lower() in s[0]]
        if not matches and label=='Connect agent': matches=[s for s in rows if s[0] in ('agent','connectagent')]
        matches.sort(key=lambda s:(not s[1].endswith('Button'),len(s[0])))
        if matches:
            line,_,x,y,r,b=matches[0]
            print('Bounds',label,x,y,r,b,h,flush=True)
            if swipe and hit and label!='Connect agent' and trial<9 and ((y+b)/2>h*.79 or (y+b)/2<h*.19):
                end=.37 if (y+b)/2>h*.79 else .81
                adb('shell','input','swipe',str(w//2),str(h*59//100),str(w//2),str(int(h*end)),'580')
                time.sleep(.45)
                continue
            if hit:adb('shell','input','tap',str((x+r)//2),str((y+b)//2))
            print('Tapped' if hit else 'Found',label,flush=True)
            return
        if not rows and trial in (2,5) and label=='Big Dark Terror':
            print('Empty app window after startup. Checking device state.',flush=True)
            start()
            continue
        if label=='Agent workshop' and trial in (1,4,7) and any(r[0] in ('connect agent','agent','connectagent') for r in rows):
            print('Waiting for WebView input',flush=True)
            look('Connect agent',True)
        if trial in (0,1,3,6):
            print('Looking for',label,[r[0][:30] for r in rows][:22],flush=True)
        if label=='Add to YHWH Health' and trial in (2,6) and any('moonlit walks' in x[0] for x in rows):
            look('Moonlit walks',True,True)
            continue
        if swipe and trial>=1:adb('shell','input','swipe',str(w//2),str(h*76//100),str(w//2),str(h*52//100),'610')
    print('Bundled controls seen on clean emulator:',[s[0][:40] for s in rows][:35],flush=True)
    print(adb('shell','logcat','-d','-b','crash','-t','70')[:4800], flush=True)
    raise AssertionError(label)
# Ensure examples are fully within the WebView for accessibility taps.
adb('shell','wm','density','285')
time.sleep(2)

print(adb('install','health.apk'),flush=True)
def start():
    adb('shell','input','keyevent','KEYCODE_WAKEUP')
    adb('shell','wm','dismiss-keyguard')
    adb('shell','am','force-stop',pkg)
    print(adb('shell','am','start','-W','-n',activity),flush=True)
    time.sleep(3)
start()
look('Big Dark Terror')
look('Connect agent',True)
look('Agent workshop')
look('Continue with ChatGPT')
look('Moonlit walks',True,True)
look('Add to YHWH Health',True,True)
look('saved and checked')
look('Done',True)
look('Sleep')
start()
look('Sleep')
look('Connect agent',True)
look('Agent workshop')
look('Undo',True,True)
look('Restored')
look('Done',True)
look('Done',True)
start()
look('Big Dark Terror')
print('PASS: installed agent control, verified native changes, cold launch persistence and undo')
