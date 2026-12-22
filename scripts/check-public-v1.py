"""Public RC1 and stable UI smoke test, on a fresh Android 15 emulator only."""
import re
import subprocess as sp
import sys
import time
from pathlib import Path
from xml.etree import ElementTree as ET

output = Path(sys.argv[1])
app = 'io.github.xnicolas99.zeiterfassung'
def adb(*args, binary=False):
    data = sp.check_output(['adb', '-s', 'emulator-5580', *map(str,args)], timeout=25)
    return data if binary else data.decode().strip()

def screen(label):
    output.joinpath(label + '.png').write_bytes(adb('exec-out','screencap','-p',binary=True))

def hierarchy():
    adb('shell','uiautomator','dump','/sdcard/window.xml')
    xml = adb('exec-out','cat','/sdcard/window.xml')
    return list(ET.fromstring(xml).iter('node'))

def labels(nodes):
    return [n.get('text') for n in nodes if n.get('text')]

def touch(caption, scroll=False):
    for attempt in range(6):
        nodes = hierarchy()
        for node in nodes:
            if caption in (node.get('text'),node.get('content-desc')):
                x1,y1,x2,y2 = map(int,re.findall(r'\d+',node.get('bounds')))
                if x2>x1 and y2>y1:
                    adb('shell','input','tap',(x1+x2)//2,(y1+y2)//2)
                    time.sleep(1)
                    return
        if scroll:
            adb('shell','input','swipe',520,1770,520,560,450)
        time.sleep(1)
    raise RuntimeError('Missing '+caption+' in '+repr(labels(nodes))[:500])

def verify(package, caption, status, filename):
    adb('shell','am','start','-W','-n',package+'/'+app+'.MainActivity')
    time.sleep(3)
    screen(filename+'-home')
    touch('Optionen')
    touch('Updates',True)
    texts = labels(hierarchy())
    if not any(caption in t for t in texts):
        raise RuntimeError('Unexpected installed version: '+repr(texts)[:400])
    for attempt in range(1,4):
        touch('Auf Updates prüfen',True)
        for check in range(12):
            texts=labels(hierarchy())
            if any(status in t for t in texts):
                print(caption, '->',status, 'on attempt', attempt, flush=True)
                screen(filename+'-result')
                return
            if 'Auf Updates prüfen' in texts and any('Verbindung oder Dateizugriff fehlgeschlagen' in t for t in texts):
                print('::warning::Transient connection error on attempt',attempt, 'for', caption)
                screen(filename+'-network-'+str(attempt))
                time.sleep(8)
                break
            time.sleep(2)
        else:
            break
    raise RuntimeError('No expected status: '+repr(texts)[:600])

try:
    verify(app+'.debug','1.0.0-rc.1 (2)','Verfügbar · 1.0.0','rc1')
    verify(app,'1.0.0 (4)','Keine neuere Version verfügbar.','stable')
except Exception:
    screen('failure')
    raise
