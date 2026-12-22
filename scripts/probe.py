"""Exploratory UI captures, only on the fresh emulator started by qa-release.sh."""
from pathlib import Path
from xml.etree import ElementTree as ET
import re, subprocess as sp, sys, time, json
out=Path(sys.argv[1])
case=sys.argv[2]
pkg='io.github.xnicolas99.zeiterfassung'
log=out/'events.jsonl'
seq=0
nodes=None
def event(action,**data):
    row=json.dumps(dict(action=action,elapsed=round(time.monotonic()-origin,1),**data),ensure_ascii=False)
    print(row)
    with log.open('a') as f: print(row,file=f)
def adb(*args, binary=False):
    data=sp.check_output(['adb','-s','emulator-5580',*map(str,args)],timeout=35)
    return data if binary else data.decode().strip()
def sh(*args): return adb('shell',*args)
def pause(delay=.65):
    global nodes
    nodes=None
    time.sleep(delay)
def bounds(n): return tuple(map(int,re.findall('-?\\d+',n.get('bounds'))))
def tree():
    global nodes
    if nodes is not None: return nodes
    for _ in range(3):
        try:
            path='/sdcard/qa-tree.xml'
            if 'dumped to' not in sh('uiautomator','dump',path): continue
            root=ET.fromstring(adb('exec-out','cat',path))
            if any(n.get('package')=='android' and 'Pixel Launcher isn' in n.get('text','') for n in root.iter('node')):
                close=next((n for n in root.iter('node') if n.get('package')=='android' and n.get('text')=='Close app'),None)
                if close is not None:
                    event('launcher_anr')
                    click_node(close)
                    pause(1)
                    continue
            nodes=[n for n in root.iter('node') if n.get('package')==pkg]
            if nodes: return nodes
        except (ET.ParseError,sp.SubprocessError): pass
        pause(1)
    return []
def shot(label,xml=True):
    global seq
    seq+=1
    stem=f'{seq:02d}-{label}'
    if xml:
        allnodes=tree()
        data=[dict(b=bounds(n),t=n.get('text'),c=n.get('content-desc'),kind=n.get('class').split('.')[-1],
                 tap=n.get('clickable')=='true',on=n.get('checked')=='true',sel=n.get('selected')=='true',
                 enabled=n.get('enabled')=='true') for n in allnodes]
        (out/(stem+'.json')).write_text(json.dumps(data,ensure_ascii=False))
    png=adb('exec-out','screencap','-p',binary=True)
    (out/(stem+'.png')).write_bytes(png)
    event('shot',name=stem)
def tap(x,y):
    sh('input','tap',int(x),int(y));pause()
def click_node(n):
    l,t,r,b=bounds(n)
    tap((l+r)/2,(t+b)/2)
def swipe(down=True):
    y1,y2=(.75,.31) if down else (.32,.74)
    if case=='compact': y1,y2=(.63,.32) if down else (.32,.63)
    sh('input','swipe',width//2,int(height*y1),width//2,int(height*y2),410)
    pause(.65)
def key(k):
    sh('input','keyevent',k);pause()
def find(label,scroll=0):
    for i in range(scroll+1):
        for n in tree():
            t=n.get('text') or ''
            if t==label or label==n.get('content-desc') or (label.endswith('*') and t.startswith(label[:-1])):
                l,y,r,z=bounds(n)
                if z-y>8 and r-l>6: return n
        if i<scroll: swipe()
    raise RuntimeError('Missing '+label)
def press(label,scroll=0):
    n=find(label,scroll)
    event('press',label=label)
    click_node(n)
def edit(value,idx=0,clear=False):
    arr=[n for n in tree() if n.get('class').endswith('.EditText') and bounds(n)[3]-bounds(n)[1]>15]
    if len(arr)<=idx: raise RuntimeError('Missing field '+str(idx))
    click_node(arr[idx])
    if clear:
        sh('input','keyevent','KEYCODE_MOVE_END')
        sh('input','keyevent',*['KEYCODE_DEL']*9)
    sh('input','text',value);pause(.6)
    if 'mInputShown=true' in sh('dumpsys','input_method'): key(4)
    event('edit',value=value)
def open_app():
    sh('am','force-stop',pkg)
    sh('am','start','-W','-n',pkg+'/.MainActivity');pause(2.2)
def rotate(i):
    global width,height
    sh('settings','put','system','accelerometer_rotation',0)
    sh('settings','put','system','user_rotation',i)
    pause(1.7)
    width,height=(h,w) if i else (w,h)
def scenario(label,fn):
    try:
        event('start',case=label)
        open_app()
        fn()
        event('done',case=label)
    except Exception as e:
        event('unresolved',case=label,reason=str(e)[:160])
        try: shot(label+'-stopped')
        except Exception: pass
    finally:
        if width!=w: rotate(0)
def view(label,name,scroll=0):
    press(label,scroll);shot(name)
def settings(dest,name,scroll=4):
    press('Optionen');view(dest,name,scroll)
def payout():
    settings('Zeitkonto & Überträge','account-start')
    press('Übertrag')
    press('Auszahlung')
    edit('2')
    edit('Beispiel',1)
    shot('payout-before')
    rotate(1)
    shot('payout-landscape')
    rotate(0)
    shot('payout-after');find('Auszahlung');find('−02:00')
    press('Buchen',4)
    pause(1.7)
    shot('payout-booked');find('−02:00',3);find('Stornieren',3)
    swipe()
    shot('payout-bottom')
def profile():
    def company(letter):
        settings('Unternehmen & Arbeitsart','profile-'+letter)
        edit('Firma'+letter,0,True)
        edit('Ort'+letter,1,True)
        press('Als Vorgabe speichern')
        pause(1.3)
        press('Heute')
    company('A')
    press('Arbeit beginnen');pause(1.2)
    shot('start-company')
    company('B')
    press('Pause beginnen');pause(1.2)
    shot('pause-company')
    press('Pause beenden');pause(1.2)
    press('Feierabend');pause(1.2)
    press('Zeitachse')
    shot('timeline-companies')
def picker(match):
    for i in range(3):
        path='/sdcard/qa-tree.xml'
        if 'dumped to' not in sh('uiautomator','dump',path): continue
        root=ET.fromstring(adb('exec-out','cat',path))
        for n in root.iter('node'):
            if n.get('package') in ('com.android.documentsui','com.google.android.documentsui') and match((n.get('text') or '').lower()):
                click_node(n)
                pause(3.2)
                return
        pause(1)
    raise RuntimeError('No matching picker action')
def save_doc():
    picker(lambda s:s in ('save','speichern'))
def secret(value,idx=0):
    arr=[n for n in tree() if n.get('class').endswith('EditText')]
    click_node(arr[idx])
    try: sh('input','text',value)
    except Exception: raise RuntimeError('Input failed') from None
    pause(1.6)
    if 'mInputShown=true' in sh('dumpsys','input_method'): key(4)
def adjust_reminders():
    settings('Erinnerungen','reminders-rc')
    swipe()
    for _ in range(3):
        controls=[n for n in tree() if n.get('class').endswith('SeekBar')]
        if len(controls)>=2:
            for n,x in zip(controls,[.24,.66]):
                l,t,r,b=bounds(n)
                tap(l+(r-l)*x,(t+b)/2)
            shot('reminders-changed')
            return
        swipe()
def csv():
    press('Export')
    press('Tageswerte · CSV',3)
    view('Jahr','csv-year',3)
    press('CSV speichern',4);pause(2)
    shot('csv-picker',False)
    save_doc()
    shot('csv-saved')
    event('csv',files=sh('ls','-l','/sdcard/Download/'))
def open_pdf():
    press('Export')
    press('PDF speichern',5);pause(2)
    shot('pdf-picker',False)
    save_doc()
    shot('pdf-saved')
    event('pdf',files=sh('ls','-l','/sdcard/Download/'))
def upgrade():
    press('Arbeit beginnen',3)
    pause(1.5)
    find('In Arbeit')
    shot('before-upgrade')
    adb('install','-r',sys.argv[3])
    pause(1.5)
    open_app()
    shot('after-upgrade')
    find('In Arbeit')
    settings('Updates','new-version',6)
    find('Installiert · 1.0.1 (5)')
    press('Heute')
    press('Pause beginnen',3);pause(1.2)
    find('In Pause')
    press('Pause beenden',3);pause(1.2)
    press('Feierabend',3);pause(1.2)
    press('Zeitachse')
    shot('all-events')
    for s in ['Arbeitsbeginn','Pausenbeginn','Weiterarbeit','Feierabend']: find(s)
    open_app()
    settings('Zeitkonto & Überträge','no-adjustments')
    find('Saldo buchen')
def compact():
    shot('home')
    view('Kalender','calendar')
    view('Jahr','annual')
    find('Januar',2)
    view('Statistik','week')
    view('Jahr','annual-stats')
    press('Heute')
    press('Arbeit beginnen',5);pause(1.2)
    find('Pause beginnen',6)
    for attempt in range(4):
        visible={n.get('text') for n in tree() if bounds(n)[3]-bounds(n)[1]>41}
        if {'Pause beginnen','Feierabend'}.issubset(visible): break
        sh('input','swipe',width//2,int(height*.59),width//2,int(height*.40),520);pause()
    shot('actions')
    find('Pause beginnen')
    find('Feierabend')
    press('Pause beginnen');pause(1.2)
    find('Pause beenden');shot('paused-actions')
    press('Optionen');press('Wochenstunden*',4)
    find('Pro Wochentag einzeln festlegen',6)
    shot('days')
    rotate(1)
    shot('landscape')
    for _ in range(3): swipe(False)
    for attempt in range(10):
        fields=[n for n in tree() if n.get('class').endswith('EditText') and bounds(n)[3]-bounds(n)[1]>15]
        if fields:
            click_node(fields[0]);pause(1.5)
            shot('hours-keyboard')
            return
        sh('input','swipe',width//2,int(height*.62),width//2,int(height*.2),440);pause()
    shot('hours-missing')
    raise RuntimeError('No hours field')
def weekly():
    settings('Wochenstunden*','hours')
    edit('38',clear=True)
    for weekday in ['Samstag','Sonntag']:
        press(weekday,2)
    shot('seven-days')
    find('38:00',2)
    press('Arbeitszeitmodell speichern',5)
    pause(2.5)
    open_app()
    settings('Wochenstunden*','after-reopening')
    find('38:00',2)
    if any(n.get('text')=='37:55' for n in tree()): raise RuntimeError('Minutes lost')
    edit('31',clear=True)
    if any(n.get('text')=='Ab Wochenbeginn übernehmen' for n in tree()):
        press('Ab Wochenbeginn übernehmen')
        shot('changed-date')
        find('31:00',2)
def assignment():
    profile()
    labels=[n.get('text','') for n in tree()]
    if sum('FirmaA' in s for s in labels)!=4 or any('FirmaB' in s for s in labels):
        raise RuntimeError('Unexpected company')
def notes():
    press('Zeitachse')
    press('Notizen & Anhänge',6)
    edit('Testnotiz123')
    rotate(1);rotate(0)
    shot('draft')
    find('Testnotiz123')
    key(4)
    find('Entwurf verwerfen?')
    press('Weiter bearbeiten')
    press('Notiz speichern',4);pause(1.5)
    find('Testnotiz123',5)
    shot('note-list')
def leave():
    settings('Urlaub','initial')
    press('Folgejahr')
    press('Zum PDF-Export',7)
    shot('leave')
    find('Anspruch und Verbrauch je vollem Kalenderjahr*',3)
def stats():
    press('Arbeit beginnen',3);pause(1.4)
    press('Statistik')
    press('Tag')
    shot('initial')
    pause(69)
    shot('after')
    find('00:01')
    press('Jahr')
    press('Zurückblättern')
    press('Bericht erstellen',12)
    shot('export')
    find('01.01.*',4)
    key(4)
    shot('back')
    swipe(False)
    shot('prior-statistics')
def recovery():
    import secrets
    pw=secrets.token_hex(10)
    adjust_reminders()
    expected=[n.get('text') for n in tree() if 'erinnern ab' in n.get('text','')]
    if len(expected)!=2: raise RuntimeError('Missing custom times')
    settings('Sicherung & Wiederherstellung','backup',4)
    secret(pw);secret(pw,1)
    press('Sichern und Kopie speichern',4);pause(4.5)
    save_doc()
    find('Kopie gespeichert und geprüft',2)
    open_app()
    settings('Erinnerungen','reminders-edited')
    swipe()
    for n in [n for n in tree() if n.get('class').endswith('SeekBar')]:
        l,t,r,b=bounds(n)
        tap(l+(r-l)*.46,(t+b)/2)
    shot('reminders-modified')
    settings('Sicherung & Wiederherstellung','backup-2',4)
    secret(pw)
    press('Sicherungsdatei prüfen',4);pause(2)
    picker(lambda s:s.startswith('worklog-') or s.endswith('.wlb'))
    press('Timer bestätigen und wiederherstellen',4);pause(5)
    for _ in range(2): swipe(False)
    find('Wiederhergestellt*',2)
    open_app()
    settings('Erinnerungen','restored')
    swipe()
    shot('reminders-checked')
    for label in expected: find(label,2)
origin=time.monotonic()
w,h=(720,1280) if case=='compact' else (1080,2400)
width,height=w,h
if case=='compact':
    sh('wm','size','720x1280');sh('wm','density',360)
    sh('settings','put','system','font_scale','1.5')
    sh('cmd','uimode','night','yes')
else: sh('wm','density',320)
pause(3)
cases={'compact':[compact], 'upgrade':[upgrade,payout,weekly], 'reports':[notes,leave,csv,open_pdf,assignment], 'running':[stats,recovery]}
for fn in cases[case]: scenario(fn.__name__,fn)
if any(json.loads(row)['action']=='unresolved' for row in log.read_text().splitlines()): sys.exit(1)
