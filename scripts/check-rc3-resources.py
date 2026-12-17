from pathlib import Path
import struct, wave, re, xml.etree.ElementTree as ET
ns='{http://schemas.android.com/apk/res/android}'
manifest=ET.parse('AndroidManifest.xml').getroot()
assert manifest.get('package')=='nl.mijnairco'
assert {x.get(ns+'name') for x in manifest.findall('uses-permission')}=={
'android.permission.INTERNET','android.permission.ACCESS_NETWORK_STATE',
'android.permission.ACCESS_WIFI_STATE','android.permission.CHANGE_WIFI_MULTICAST_STATE'}
assert manifest.find('application').get(ns+'icon')=='@mipmap/iziairco_launcher'
assert manifest.find('application').get(ns+'roundIcon')=='@mipmap/iziairco_launcher'
color=ET.parse('res/values/launcher_colors.xml').getroot().find('color').text
assert re.fullmatch(r'#FF[0-9A-Fa-f]{6}',color)
icon=ET.parse('res/mipmap-anydpi-v26/iziairco_launcher.xml').getroot()
assert icon.find('background').get(ns+'drawable')=='@drawable/iziairco_adaptive_blue'
assert icon.find('foreground').get(ns+'drawable')=='@drawable/iziairco_adaptive_mark'
for name in ['iziairco_adaptive_blue','iziairco_adaptive_mark']:
    vector=ET.parse('res/drawable/'+name+'.xml').getroot()
    assert vector.get(ns+'viewportWidth')=='108' and vector.get(ns+'viewportHeight')=='108'
    if name.endswith('_blue'):
        assert vector.find('path').get(ns+'pathData')=='M0,0 H108 V108 H0 Z'
        gradient=vector.find('path/{http://schemas.android.com/aapt}attr/gradient')
        assert all(gradient.get(ns+k).startswith('#FF') for k in ['startColor','centerColor','endColor'])
for p in Path('res').glob('mipmap-*/*.png'):
    if 'launcher' not in p.name: continue
    data=p.read_bytes()
    assert data[:8]==b'\x89PNG\r\n\x1a\n'
    w,h,depth,kind=struct.unpack('>IIBB',data[16:26])
    assert w==h and depth==8 and kind==6, p
for name in ['slide','lid','restore']:
    with wave.open(str(Path('res/raw')/('interaction_'+name+'.wav'))) as f:
        assert (f.getnchannels(),f.getsampwidth(),f.getframerate())==(1,2,22050)
        assert 0<f.getnframes()<22050
for p in Path('src').rglob('*.java'):
    assert not re.search(r'hotnews\.md|info\.md|IZ-067',p.read_text()),p
print('RC3 resource checks passed: permissions, launcher, local WAV, no remote news references')

# IZ-077: retired updater must not be compiled or reachable from production resources.
for name in ('AppUpdates','UpdateSource','UpdateSchedule','UpdateIntegrity'):
    assert not list(Path('src').rglob(name+'.java')), name
for p in Path('src').rglob('*.java'):
    assert not re.search(r'\b(?:AppUpdates|UpdateSource|UpdateSchedule|UpdateIntegrity|appUpdates|finishInstall|canRequestPackageInstalls|ACTION_INSTALL_PACKAGE|ACTION_MANAGE_UNKNOWN_APP_SOURCES)\b|releases/latest|application/vnd\.android\.package-archive|"update\.check"',p.read_text()), p
import json
for p in Path('assets/languages').glob('*.json'):
    assert not any(k.startswith('update.') for k in json.loads(p.read_text())['strings']), p
assert 'REQUEST_INSTALL_PACKAGES' not in Path('AndroidManifest.xml').read_text()
print('IZ-077 source absence checks passed')

# IZ-022/023: both unverified placeholders are retired, genuine features remain.
main=Path('src/nl/iziairco/MainActivity.java').read_text()
assert 'HIGH POWER' not in main and '"high_power"' not in main
assert 'ECONOMY' not in main and '"economy"' not in main
assert 'panels.put("entrust",features.get(0));' in main
assert 'panels.put("silent",features.get(1));' in main
assert 'controls,()->showOutdoorQuiet(unit)' in main
assert 'controls,()->showEntrust(unit)' in main
features=main.split('private List<LinearLayout> compactAirflow(',1)[1].split('private LinearLayout featureCard(',1)[0]
assert features.count('features.add(featureCard(')==2
print('IZ-022/023 UI absence PASS: HIGH POWER and ECONOMY removed; SILENT and 3D Auto preserved')
