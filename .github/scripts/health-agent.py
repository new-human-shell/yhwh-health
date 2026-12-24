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
        expected='a66d24b6e81f8b54a547b07bccb206d44b5de853bbaf9c192c6005baf9d7af3c'
        for trial in range(6):
            sp.check_call(['curl','-fsSL','--retry','3','--max-time','90','-H','Cache-Control: no-cache','https://'+host+'/yhwh/android/yhwh-health.apk','-o',str(path)])
            actual=hashlib.sha256(path.read_bytes()).hexdigest()
            print(host,actual,flush=True)
            if actual==expected:break
            time.sleep(6)
        assert actual==expected
    assert signer in sp.check_output([tool,'verify','--print-certs',str(path)]).decode()
    with zipfile.ZipFile(path) as z:
        assert hashlib.sha256(z.read('assets/agent/workshop.js')).hexdigest()=='d1ea885f77a386847b20cf7d435d8cbe9f6ddc87b724c32b153a1567674bc775'
        assert not any(b'SignInFixture' in z.read(f) for f in z.namelist() if f.endswith('.dex'))
    print('Both signed releases and Health workshop confirmed.')
    sys.exit(0)

assert sys.argv[1]=='device'
def adb(*args):
    return sp.check_output(['adb','-e',*args],timeout=25,stderr=sp.STDOUT).decode(errors='replace')
assert adb('shell','getprop','ro.kernel.qemu').strip()=='1' or adb('shell','getprop','ro.boot.qemu').strip()=='1'
w,h=map(int,re.findall(r'(\d+)x(\d+)',adb('shell','wm','size'))[-1])
def window():
    adb('shell','uiautomator','dump','/data/local/tmp/check.xml')
    tree=ET.fromstring(adb('exec-out','cat','/data/local/tmp/check.xml'))
    result=[]
    for node in tree.iter('node'):
        x,y,r,b=map(int,re.findall(r'-?\d+',node.get('bounds')))
        if x>=r or y>=b or b<=0 or y>=h: continue
        label=' '.join((node.get('content-desc','') or node.get('text','')).split())
        result.append((node.get('package'),node.get('resource-id','').split('/')[-1],label,x,y,r,b))
    return result

def tap(row):
    _,_,_,x,y,r,b=row
    adb('shell','input','tap',str((x+r)//2),str((y+b)//2))

def look(label,hit=False,scroll=False):
    rows=[]
    for trial in range(12):
        time.sleep(.6)
        try:
            rows=window()
        except (sp.SubprocessError,ET.ParseError):
            continue
        own=[v for v in rows if v[0]==pkg]
        if not own:
            # A cold emulator may display an Android system dialog over the app.
            print('Overlay',[(v[0],v[1],v[2][:70]) for v in rows if v[2]][:12],flush=True)
            buttons=[v for v in rows if v[0]=='android' and v[2].lower() in ('ok','close','wait','got it','dismiss')]
            if buttons: tap(buttons[0])
            elif trial in (2,5):
                adb('shell','input','keyevent','KEYCODE_BACK')
                start()
            continue
        matches=[v for v in own if (v[1]==label[1:] if label.startswith('#') else
            v[2].lower()==label.lower() or len(label)>6 and label.lower() in v[2].lower())]
        if matches:
            m=min(matches,key=lambda v:len(v[2]))
            y=(m[4]+m[6])/2
            if scroll and hit and trial<8 and not h*.14<y<h*.83:
                end=.38 if y>h*.83 else .78
                adb('shell','input','swipe',str(w//2),str(h*58//100),str(w//2),str(int(h*end)),'450')
                continue
            if hit:tap(m)
            print('Tapped' if hit else 'Found',label,flush=True)
            return m
        if trial in (1,5):print('Looking for',label,[(v[1],v[2][:35]) for v in own if v[2]][:30],flush=True)
        if scroll and trial>=1:
            adb('shell','input','swipe',str(w//2),str(h*75//100),str(w//2),str(h*51//100),'550')
        if label=='Agent workshop' and trial in (2,6) and any(v[1]=='health_agent' for v in own):
            tap(next(v for v in own if v[1]=='health_agent'))
    print(adb('shell','logcat','-d','-b','crash','-t','40')[-3200:],flush=True)
    raise AssertionError(label)

def check_order(history_first):
    look('#walk_today_details')
    today=look('#walk_today_details')[4]
    history=look('#open_step_history')[4]
    assert (history<today)==history_first,(today,history)
    print('Native history order verified',history_first,flush=True)

def start():
    adb('shell','input','keyevent','KEYCODE_WAKEUP')
    adb('shell','wm','dismiss-keyguard')
    adb('shell','am','force-stop',pkg)
    assert 'Status: ok' in adb('shell','am','start','-W','-n',activity)
    time.sleep(2)

adb('shell','wm','density','285')
time.sleep(2)
assert 'Success' in adb('install','health.apk')
start()
check_order(False)
look('#walk_today_details',True)
look('Hourly')
look('Zoom in',True)
look('30 min')
look('Values listed below',True)
look('See minutes',True,True)
look('1 min')
look('Sleep',True)
look('Overlay',True)
look('Sleep above')
look('Week',True)
look('Sleep above')
look('Steps',True)
look('Month',True)
look('Daily')
print('PASS signed Health charts, zoom, minute detail, sleep and both overlays',flush=True)
start()
look('#health_agent',True)
look('Agent workshop')
look('Continue with ChatGPT')
look('Moonlit walks',True,True)
look('Add to YHWH Health',True,True)
look('saved and checked')
look('Done',True)
check_order(True)
start()
check_order(True)
look('#health_agent',True)
look('Agent workshop')
look('Undo',True,True)
look('Restored')
look('Done',True)
look('Done',True)
start()
check_order(False)
print('PASS saved native changes, cold launch persistence and undo',flush=True)
