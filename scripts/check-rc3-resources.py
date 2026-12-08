from pathlib import Path
import struct, wave, re, xml.etree.ElementTree as ET
ns='{http://schemas.android.com/apk/res/android}'
manifest=ET.parse('AndroidManifest.xml').getroot()
assert manifest.get('package')=='nl.mijnairco'
assert {x.get(ns+'name') for x in manifest.findall('uses-permission')}=={
'android.permission.INTERNET','android.permission.ACCESS_NETWORK_STATE',
'android.permission.ACCESS_WIFI_STATE','android.permission.CHANGE_WIFI_MULTICAST_STATE',
'android.permission.REQUEST_INSTALL_PACKAGES'}
assert manifest.find('application').get(ns+'icon')=='@mipmap/iziairco_launcher'
assert manifest.find('application').get(ns+'roundIcon')=='@mipmap/iziairco_launcher'
color=ET.parse('res/values/launcher_colors.xml').getroot().find('color').text
assert re.fullmatch(r'#FF[0-9A-Fa-f]{6}',color)
icon=ET.parse('res/mipmap-anydpi-v26/iziairco_launcher.xml').getroot()
assert icon.find('background').get(ns+'drawable')=='@color/iziairco_launcher_background'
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
