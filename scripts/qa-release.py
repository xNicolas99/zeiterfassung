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
    key(4)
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
def run_clock():
    shot('home')
    view('Arbeitsbeginn nachtragen','retro',5)
    press('Beginn speichern')
    pause(1.4)
    shot('running')
    press('Statistik')
    shot('stats-initial')
    pause(68)
    shot('stats-still-open')
    view('Tag','stats-refreshed')
    press('Heute')
    shot('clock-now')
    view('Pause beginnen','pause',4)
    view('Pause beenden','resumed',4)
    view('Feierabend','ended',4)
    view('Zeitachse','timeline')
    swipe()
    shot('timeline-lower')
def calendar():
    view('Kalender','calendar')
    view('Woche','calendar-week')
    view('Jahr','calendar-year')
    view('Tag','calendar-day')
    press('Zurückblättern')
    shot('previous-day')
    view('Zeit nachtragen','manual-previous',5)
    press('Zeit speichern',6); pause(1)
    shot('after-add')
    view('Zeitachse','timeline-after-add')
def timeline():
    press('Zeitachse')
    view('Zeit nachtragen','manual',5)
    view('Arbeitsabschnitt','manual-menu')
    press('Arbeitsunterbrechung')
    shot('interruption')
def vacation():
    settings('Urlaub','vacation')
    press('Folgejahr')
    shot('vacation-next')
    view('Zum PDF-Export','vacation-export',7)
def note():
    press('Zeitachse')
    press('Notizen & Anhänge',6)
    edit('Testnotiz123')
    shot('note-before-rotate')
    rotate(1)
    shot('note-landscape')
    rotate(0)
    shot('note-after-rotate')
    edit('Beispiel456')
    press('Notiz speichern',3);pause(1.5)
    swipe()
    shot('note-list')
    view('Stornieren','note-cancel',3)
    press('Abbrechen')
def task():
    settings('Tätigkeiten & Projekte','tasks')
    view('Tätigkeit erfassen','new-task')
    edit('Projekt123')
    shot('task-draft')
    press('Timer jetzt starten',4)
    pause(1.4)
    shot('task-running')
    press('Heute')
    shot('clock-with-task')
    press('Optionen');press('Tätigkeiten & Projekte',3)
    shot('tasks-reopen')
def model():
    settings('Wochenstunden*','hours')
    edit('37,5',clear=True)
    shot('weekly')
    press('Arbeitszeitmodell speichern',5)
    pause(2.8)
    shot('saved')
    press('Optionen')
    shot('hours-after-save')
    press('Wochenstunden*',2)
    edit('31',clear=True)
    shot('before-change-date')
    view('Ab Wochenbeginn übernehmen','after-change-date')
def location():
    settings('Arbeitsorte & Import','locations')
    view('Arbeitsort hinzufügen','place')
    edit('Testort')
    view('Aktuellen Standort verwenden','gps-no-permission',4)
    swipe()
    shot('coordinates')
def setup():
    settings('Einrichtung & HyperOS','setup',6)
    view('Einrichtung abschließen','completed',5)
    press('Heute')
    for _ in range(3): swipe()
    shot('quick-access')
def options():
    view('Optionen','settings')
    view('Integrität prüfen','integrity',4)
    pause(1);swipe()
    shot('settings-lower')
    view('Diagnoseprotokoll','diagnosis',5)
    controls=[n for n in tree() if n.get('checkable')=='true']
    if controls:
        click_node(controls[0])
        shot('diagnosis-on')
        view('Standort einmal testen','location-test',5)
def show_export():
    view('Export','formats')
    view('CSV*','csv')
    view('Jahr','year')
    view('CSV speichern','file-picker',4)
    key(4)
    shot('file-cancelled')
def compact():
    shot('home')
    swipe()
    shot('home-lower')
    view('Arbeit beginnen','compact-start',4)
    view('Arbeitsbeginn ändern','compact-correct',5)
    key(4)
    view('Kalender','calendar')
    view('Woche','week')
    view('Statistik','stats')
    view('Wochenstunden ändern','weekdays',6)
    swipe()
    shot('hours-lower')
def landscape():
    rotate(1)
    shot('landscape-home')
    view('Kalender','landscape-calendar')
    view('Statistik','landscape-stats')
    view('Optionen','landscape-settings')
    view('Wochenstunden*','landscape-model',2)
    swipe()
    shot('landscape-fields')
    fields=[n for n in tree() if n.get('class').endswith('.EditText')]
    if fields:
        click_node(fields[0]);shot('landscape-keyboard')
def report():
    press('Statistik')
    press('Jahr')
    press('Zurückblättern')
    shot('annual')
    view('Bericht erstellen','annual-export',10)
    key(4)
    shot('annual-return')
def backup():
    settings('Sicherung & Wiederherstellung','backup')
    for i in range(3):
        swipe()
        shot('backup-'+str(i))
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
    shot('payout-after')
    press('Buchen',4)
    pause(1.7)
    shot('payout-booked')
    swipe()
    shot('payout-bottom')
def seven():
    settings('Wochenstunden*','model')
    edit('38',clear=True)
    for i in [5,6]:
        boxes=[n for n in tree() if n.get('class').endswith('CheckBox')]
        click_node(boxes[i])
    shot('all-days')
    press('Arbeitszeitmodell speichern',4);pause(2)
    open_app()
    settings('Wochenstunden*','model-again')
    swipe()
    shot('model-preview')
    swipe()
    shot('model-preview-bottom')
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
def transfer():
    global pkg
    import secrets
    pw=secrets.token_hex(10)
    base=pkg
    pkg=base+'.debug'
    try:
        sh('am','start','-W','-n',pkg+'/'+base+'.MainActivity');pause(3)
        press('Arbeit beginnen',3)
        pause(1.3)
        shot('rc-start')
        try: adjust_reminders()
        except Exception: pass
        settings('Sicherung & Wiederherstellung','rc-backup',5)
        secret(pw);secret(pw,1)
        press('Sichern und Kopie speichern',4);pause(4)
        shot('picker',False)
        save_doc()
        shot('saved-copy')
    finally:
        pkg=base
    open_app()
    settings('Sicherung & Wiederherstellung','stable-empty',5)
    secret(pw)
    press('Sicherungsdatei prüfen',4);pause(2)
    shot('read-picker',False)
    picker(lambda s:s.startswith('worklog-') or s.endswith('.wlb'))
    shot('preview')
    press('Wiederherstellung bestätigen',4);pause(4)
    shot('restored')
    open_app();shot('running')
    settings('Erinnerungen','reminders-stable',5)
    swipe()
    shot('reminders-new')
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
def scaled():
    press('Kalender');shot('calendar')
    tap(.89*width,.27*height)
    shot('calendar-far-right')
    press('Statistik');shot('statistics')
    press('Heute')
    press('Arbeit beginnen',4);pause(1.2)
    shot('working')
    press('Arbeitsbeginn ändern',4)
    shot('correct')
    sh('input','swipe',width//2,int(height*.62),width//2,int(height*.31),420);pause()
    shot('correct-scrolled')
def keyboard():
    rotate(1)
    press('Optionen');press('Wochenstunden*',4)
    for _ in range(6):
        fields=[n for n in tree() if n.get('class').endswith('EditText') and bounds(n)[3]-bounds(n)[1]>18]
        if fields:
            shot('horizontal-field')
            click_node(fields[0]);pause(1)
            shot('horizontal-keyboard')
            return
        sh('input','swipe',width//2,int(height*.58),width//2,int(height*.31),410);pause()
    shot('horizontal-stopped')
def zoom():
    sh('wm','size','720x1280');sh('wm','density',360)
    sh('settings','put','system','font_scale','1.5');pause(2)
    open_app()
    press('Kalender');shot('calendar-zoom')
    labels=[n for n in tree() if bounds(n)[0]>580 and bounds(n)[1]>250 and bounds(n)[1]<300 and n.get('clickable')=='true']
    if labels:
        click_node(labels[0])
        shot('calendar-zoom-after-tap')
    press('Woche');shot('week-zoom')
    press('Heute')
    press('Arbeitsbeginn nachtragen',4)
    shot('begin-zoom')
    sh('input','swipe',360,772,360,337,420);pause()
    shot('begin-zoom-scrolled')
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
def test_update():
    settings('Updates','update')
    press('Auf Updates prüfen')
    pause(9)
    shot('update-result')
def test_switches():
    settings('Arbeitszeithinweise','warnings')
    swipe()
    shot('lower-warnings')
def denied():
    settings('Arbeitsorte & Import','places')
    press('Arbeitsort hinzufügen')
    edit('Beispiel')
    press('Aktuellen Standort verwenden',4)
    pause(1)
    shot('permission-dialog',False)
    key(4)
    shot('dismissed')
    swipe()
    shot('dismissed-fields')
def external_copy(recreate):
    import secrets
    pw=secrets.token_hex(10)
    if recreate:
        sh('settings','put','global','always_finish_activities',1)
        pause()
    settings('Sicherung & Wiederherstellung','backup-begin',4)
    secret(pw);secret(pw,1)
    press('Sichern und Kopie speichern',4);pause(4.5)
    shot('picker',False)
    save_doc()
    pause(2)
    shot('saved-copy')
    event('files',recreate=recreate,files=sh('ls','-l','/sdcard/Download/'))
    sh('settings','put','global','always_finish_activities',0)
def tablet():
    sh('wm','size','1600x2560');sh('wm','density',320)
    pause(2)
    open_app()
    shot('tablet-home')
    press('Arbeit beginnen')
    pause(1)
    shot('tablet-running')
    view('Kalender','tablet-calendar')
    view('Statistik','tablet-statistics')
    press('Jahr')
    rotate(1)
    shot('tablet-annual')
    press('Optionen')
    shot('tablet-options')
    settings('Wochenstunden*','tablet-model')
    edit('37,5',clear=True)
    shot('tablet-wide-edited')
    rotate(0)
    shot('tablet-narrow')
def version_details():
    settings('Erinnerungen','reminders')
    swipe()
    shot('reminders-bottom')
origin=time.monotonic()
w,h=(720,1280) if case=='compact' else (1080,2400)
width,height=w,h
if case in ('balance','details','transfer','profile','lifecycle'):
    sh('wm','density',320)
    pause(1.7)
if case=='compact':
    sh('wm','size','720x1280');sh('wm','density',360)
    sh('settings','put','system','font_scale','1.5')
    sh('cmd','uimode','night','yes')
    pause(2)
event('configuration',case=case,size=sh('wm','size'),density=sh('wm','density'),font=sh('settings','get','system','font_scale'))
runs={'profile':[profile,test_update,test_switches,version_details,denied],
      'lifecycle':[lambda:external_copy(False),lambda:external_copy(True),backup], 'tablet':[tablet],
      'balance':[payout,seven,model], 'transfer':[transfer], 'details':[csv,open_pdf,vacation,report],
      'zoom':[scaled,zoom,keyboard],
      'clock':[run_clock,calendar,timeline,report],
      'compact':[compact,landscape,lambda:settings('Wochenstunden*','small-hours'),lambda:settings('Urlaub','small-vacation'),lambda:view('Export','small-export')],
      'forms':[note,task,model,vacation,show_export],
      'navigation':[options,setup,location,backup]}
for i,fn in enumerate(runs[case]): scenario(case+str(i),fn)
if case=='navigation':
    for dest,name in [('Zeitkonto & Überträge','account'),('Unternehmen & Arbeitsart','profile'),('Erinnerungen','reminders'),('Arbeitszeithinweise','limits'),('Updates','updates')]:
        scenario(name,lambda:settings(dest,name,5))
event('exit',screens=seq)
