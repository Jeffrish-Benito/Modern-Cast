"""Turns the placeholder android:maxSdkVersion on the service into android:foregroundServiceType.
The old build tools don't know that name, so the compiled manifest is edited and the APK rewritten."""
import os, struct, sys, zipfile
path = sys.argv[1]
old, new = struct.pack('<I', 0x01010271), struct.pack('<I', 0x01010599)
with zipfile.ZipFile(path) as src, zipfile.ZipFile(path + '.tmp', 'w') as dst:
    for item in src.infolist():
        data = src.read(item.filename)
        if item.filename == 'AndroidManifest.xml':
            assert data.count(old) == 1, 'placeholder not found'
            data = data.replace(old, new)
        item.extra = b''
        dst.writestr(item, data, compress_type=item.compress_type)
os.replace(path + '.tmp', path)
