"""Synthetic package migration check on the disposable Android 15 emulator."""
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
def upgrade():
    press('Arbeit beginnen',3)
    pause(1.5)
    find('In Arbeit')
    shot('before-upgrade')
    if 'Success' not in adb('install','-r',sys.argv[3]): raise RuntimeError('Upgrade failed')
    pause(1.5)
    open_app()
    shot('after-upgrade')
    find('In Arbeit')
    settings('Updates','new-version',6)
    find('Installiert · 1.0.2 (6)')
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
origin=time.monotonic()
w,h=(720,1280) if case=='compact' else (1080,2400)
width,height=w,h
if case=='compact':
    sh('wm','size','720x1280');sh('wm','density',360)
    sh('settings','put','system','font_scale','1.5')
    sh('cmd','uimode','night','yes')
else: sh('wm','density',320)
pause(3)
scenario('upgrade',upgrade)
if any(json.loads(row)['action']=='unresolved' for row in log.read_text().splitlines()): sys.exit(1)
