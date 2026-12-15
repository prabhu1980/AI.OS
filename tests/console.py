"""Black-box Android smoke test. Targets only the named disposable AIOS AVD.
The phone journey stops at review. No call is made and no message is sent.
"""
import os
import re
import shlex
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

app = 'dev.aios.mobile'
serial = sys.argv[1]
adb = [str(Path(os.environ['ANDROID_HOME'])/'platform-tools/adb'),'-s',serial]
out = Path('build/screens')
out.mkdir(exist_ok=True, parents=True)

def run(*args):
    return subprocess.check_output(adb+list(args), timeout=35)

def shell(command):
    return run('shell',command).decode('utf8').strip()

def snapshot(name):
    time.sleep(.45)
    if app not in shell("dumpsys window | grep mCurrentFocus"):
        raise RuntimeError(f'Unexpected activity at {name}')
    (out / (name+'.png')).write_bytes(run('exec-out','screencap','-p'))
    print(name,flush=True)

def start(args='-a android.intent.action.MAIN'):
    shell('am start -W -n '+app+'/.ConsoleActivity '+args)
    time.sleep(.6)

def nodes():
    for _ in range(3):
        xml = shell('uiautomator dump /data/local/tmp/aios-screen.xml >/dev/null && cat /data/local/tmp/aios-screen.xml')
        if '<hierarchy' in xml:
            return [n.attrib for n in ET.fromstring(xml).iter('node') if n.get('package')==app]
        time.sleep(.5)
    raise RuntimeError('Could not read app window')

def expect_system(package):
    for _ in range(24):
        focus=shell("dumpsys window | grep mCurrentFocus")
        if package in focus:
            print('System app opened',package,flush=True)
            return
        time.sleep(.4)
    raise AssertionError(focus)

def find(label, tap=False):
    for attempt in range(5):
        items = nodes()
        for node in sorted(items,key=lambda n:n['text'].lower()!=label.lower()):
            if label.lower() not in (node['text']+' '+node['content-desc']).lower(): continue
            x,y,r,b = map(int,re.findall(r'\d+',node['bounds']))
            if b-y < 20 or y>=h-120: continue
            if tap: shell(f'input tap {(x+r)//2} {(y+b)//2}')
            return node
        if not tap or attempt==4: break
        shell(f'input swipe {w//2} {bottom-90} {w//2} {bottom//3} 450')
    raise AssertionError((label,[n['text'] for n in items if n['text']][:18]))

def button(text):
    find(text,True)

def reset():
    shell('am force-stop '+app)
    start()

def back():
    shell('input keyevent BACK')
    time.sleep(.4)

if __name__=='__main__':
    if not serial.startswith('emulator-') or run('emu','avd','name').splitlines()[0]!=b'AIOS_API36':
        raise RuntimeError('Use only AIOS_API36, a disposable AVD')
    mode=sys.argv[2] if len(sys.argv)>2 else 'all'
    w,h=map(int,re.findall(r'(\d+)x(\d+)',shell('wm size'))[-1])
    density=int(re.findall(r'(\d+)',shell('wm density'))[-1])
    bottom=h-int(82*density/160)
    if mode in ('all','home'):
        reset()
        time.sleep(1.8)
        snapshot('home')
        button('AIOS Link')
        button('Live Clipboard')
        snapshot('sync')
        reset()
        button('AIOS Link')
        assert find('Live Clipboard')['checked']=='true'
        button('Live Clipboard')
        back()
        button('Check requirements')
        find('Use the ARM64 build')
        back()
    if mode in ('all','setup'):
        reset()
        button('Start here')
        snapshot('setup')
        button('Setup guide')
        find('Home Screen')
        back()
        panel = nodes()
        assert not any(n['class'] == 'android.widget.EditText' or n['text'] in
                       ('Sign in', 'Create', 'Open iCloud.com', 'Apple Account on the web') for n in panel)
        assert any('free on this phone' in n['text'] for n in panel)
        button('Set up iOS')
        find('Use the ARM64 build')
        back()
        expect_system(app)
        print('Setup checks storage and opens device requirements without browser sign-in',flush=True)
    if mode in ('all','facetime'):
        reset()
        sample='https://facetime.apple.com/join#v=1&p='+'A'*22+'&k='+'A'*43
        start('-a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '+shlex.quote(sample))
        find('Invitation ready')
        snapshot('facetime')
        button('Clear invitation')
        find('Paste invitation')
        assert not any('Join in Chrome' in n['text'] for n in nodes())
    if mode in ('all','connections'):
        for label in ('Wi-Fi','Mobile data','Bluetooth'):
            reset()
            button('Network & devices')
            button(label)
            time.sleep(.7)
            info=shell('dumpsys window | grep mCurrentFocus')
            assert 'settings' in info.lower() or 'systemui' in info.lower(), info
            print('Android settings opened',label,flush=True)
            back()
        reset()
        button('Device')
        button('Audio output')
        find('Follow Android')
        snapshot('audio')
        back()
        button('Accessory battery')
        time.sleep(1.2)
        print('Battery permission flow',shell('dumpsys window | grep mCurrentFocus'), flush=True)
        back()
    if mode in ('all','phone'):
        reset()
        start('-a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '+
              shlex.quote('Text +12025550142 Running late'))
        snapshot('actions')
        button('Draft message')
        find('12025550142')
        find('Running late')
        snapshot('phone')
        button('Open dialer')
        expect_system('com.google.android.dialer')
        # Re-enter AIOS without interacting with any Android dial/send controls.
        start('-a dev.aios.mobile.OPEN --ei page 2')
        find('Running late')
        button('Messages')
        expect_system('com.google.android.apps.messaging')
    if mode in ('all','device'):
        reset()
        button('Device')
        snapshot('device')
        button('Camera & sensors')
        snapshot('hardware')
        button('Test motion sensors')
        time.sleep(4.3)
        snapshot('motion')
        back()
        button('Developer options')
        find('Performance checks')
        snapshot('developer')
        back()
        button('Profile  ·')
        button('Responsive')
        find('Profile  ·  Responsive')
        snapshot('profile')
        button('Profile  ·')
        button('Adaptive')
    if mode in ('all','apps'):
        reset()
        button('Apps')
        find('Edit pins')
        snapshot('apps')
        button('Edit pins')
        choice=next(item['content-desc'] for item in nodes() if item['content-desc'].startswith('Pin '))
        button(choice)
        find('1/8')
        button('Unpin '+choice[4:])
        find('0/8')
        back()
        button('Files')
        snapshot('files')
    print('PASS',mode)
