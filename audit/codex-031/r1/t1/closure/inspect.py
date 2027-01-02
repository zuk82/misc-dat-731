"""Read the two merged manifests from an unmodified local Android build of C."""
import xml.etree.ElementTree as ET
import hashlib
from pathlib import Path

android='{http://schemas.android.com/apk/res/android}'
def get(node,key):
    return node.get(android+key)
for variant in ('debug','release'):
    path,=Path('app/build/intermediates/merged_manifests',variant).glob('*/AndroidManifest.xml')
    root=ET.parse(path).getroot()
    assert root.get('package')=='com.example.asu.qxpdjj'
    provider,=[x for x in root.iter('provider') if get(x,'name')=='com.example.asu.ChatControlProvider']
    assert get(provider,'exported')=='false' and get(provider,'authorities')==root.get('package')+'.chat.control'
    other=[(get(x,'name'),get(x,'process'),get(x,'exported')) for x in root.iter() if get(x,'process')]
    assert other==([('com.example.asu.LeaseFixture',':lease_fixture','false')] if variant=='debug' else [])
    assert b'ControlPeer31' not in path.read_bytes()
    print(variant,hashlib.sha256(path.read_bytes()).hexdigest(),get(provider,'name'),'exported=false',other)
