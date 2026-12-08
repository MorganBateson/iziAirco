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
