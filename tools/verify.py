"""Check the packaged Android engine and the embedded iOS Link payload."""
import hashlib
import io
import plistlib
import struct
import sys
import zipfile
from pathlib import Path


def require(condition, details):
    if not condition:
        raise ValueError(details)


def check_clipboard_labels(data, name):
    # AAPT can use either string pool format. DEX and the guest can also
    # contain literal dialog text. Leave attribution in separate notices.
    content = data.lower()
    for encoding in ('utf-8', 'utf-16le', 'utf-16be'):
        require('idroid assistant'.encode(encoding) not in content,
                'Legacy clipboard assistant label in ' + name)


def verify_link(blob):
    require(struct.unpack_from('<II', blob) == (0xfeedfacf, 0x100000c), 'Missing ARM64 Mach-O')
    commands = struct.unpack_from('<I', blob, 16)[0]
    pos = 32
    entry = signature = ios = False
    for _ in range(commands):
        command, size = struct.unpack_from('<II', blob, pos)
        require(size >= 8 and pos + size <= len(blob), 'Invalid Mach-O load command')
        if command == 0x80000028:
            entry = True
        if command == 0x32:
            platform, minimum = struct.unpack_from('<II', blob, pos + 8)
            ios = platform == 2 and minimum == 27 << 16
        if command == 0x1d:
            offset, length = struct.unpack_from('<II', blob, pos + 8)
            superblob = blob[offset:offset+length]
            require(superblob.startswith(bytes.fromhex('fade0cc0')), 'Missing signature')
            slot, start = struct.unpack_from('>II', superblob, 12)
            directory = superblob[start:]
            require(slot == 0 and directory.startswith(bytes.fromhex('fade0c02')), 'Missing CodeDirectory')
            hashes, identity, _, pages, limit = struct.unpack_from('>IIIII',directory,16)
            require(directory[identity:].split(b'\0')[0] == b'dev.aios.link','Guest identifier mismatch')
            block = 1 << directory[39]
            require(limit == offset and pages == (limit+block-1)//block and
                    directory[36:38] == b'\x20\x02', 'Invalid page table')
            for index in range(pages):
                chunk = blob[index*block:min(limit,(index+1)*block)]
                stored = directory[hashes+index*32:hashes+(index+1)*32]
                require(stored == hashlib.sha256(chunk).digest(), 'Damaged Link executable')
            signature = True
        pos += size
    require(entry and signature and ios, 'Missing entry point, signature or iOS platform')


def verify(path, preview=False):
    folder = 'Payload/AIOSLink.app/'
    with zipfile.ZipFile(path) as apk:
        names = apk.namelist()
        require(len(names)==len(set(names)) and not apk.testzip(), 'Invalid ZIP')
        require(not any(n.endswith(('.ipsw','.keystore','.jks','.pem','.p12','.dmg')) for n in names),
                'Unexpected firmware or key file')
        for name in names:
            if name == 'resources.arsc' or name.endswith('.dex'):
                check_clipboard_labels(apk.read(name), name)
        with zipfile.ZipFile(io.BytesIO(apk.read('assets/AIOS-Link.ipa'))) as ipa:
            require(sorted(ipa.namelist()) == sorted(folder+n for n in ['AIOSLink','Info.plist','Icon.png'])
                    and not ipa.testzip(), 'Invalid Link IPA contents')
            info = plistlib.loads(ipa.read(folder+'Info.plist'))
            require(ipa.read(folder+'Icon.png').startswith(b'\x89PNG\r\n\x1a\n'), 'Missing Link artwork')
            executable = ipa.read(folder+'AIOSLink')
            check_clipboard_labels(executable, 'AIOSLink')
            verify_link(executable)
        require(info.get('CFBundleName') == info.get('CFBundleDisplayName') == 'AIOS Link',
                'Unexpected Link name in system paste prompts')
        require(info['CFBundleIdentifier']=='dev.aios.link' and info['CFBundleExecutable']=='AIOSLink',
                'Link bundle mismatch')
        require(not any(n.startswith('assets/share/') for n in names), 'Unexpected second assistant')
        require(info['CFBundleVersion']=='4' and info['CFBundleShortVersionString']=='0.4'
                and info['CFBundleURLTypes'][0]['CFBundleURLSchemes']==['aioslink'],
                'Link update or Shortcuts registration missing')
        for name in ('LICENSE','NOTICES.txt','AIOS-CREDITS.md','daemons/idroid-installd','daemons/idroid-dns',
                     'daemons/idroid-location','camera/ISP.mediacapture','audio/iDroidAudio.driver/iDroidAudio',
                     'gpu/reims-graphics.bundle/reims-graphics'):
            require(apk.getinfo('assets/'+name).file_size>0, 'Missing '+name)
        if not preview:
            root = 'lib/arm64-v8a/'
            for name in ('ikernel','idroidpanel','idroidrelay','gpuhost','fwprep','reims_vgpu'):
                elf = apk.read(root+'lib'+name+'.so')
                require(elf[:5]==b'\x7fELF\x02' and elf[18:20]==b'\xb7\x00', 'Invalid ARM64 ELF '+name)
                if name == 'ikernel':
                    require(all(s in elf for s in (b'/dev/qmux1',b'/dev/qmux2',b'aios-qmux',
                            b'AppleBasebandPCIControl', b'AppleBasebandPCIInterface',
                            b'AppleIPAppender', b'ABPInterfaceProtocol', b'ABPInterfaceUnit',
                            b'bootstage')),
                            'Missing AIOS modem transport')
                if name == 'fwprep':
                    if __package__:
                        from .services import STAMP
                    else:
                        from services import STAMP
                    require(STAMP.encode('ascii') in elf, 'Missing AIOS service migration')
                    require(b'AIOS jobs account=' in elf, 'Missing service cache check')
                    require(b'AIOS,virtual-baseband' in elf, 'Missing virtual baseband marker')
                if name == 'idroidpanel':
                    require(elf.count(b'Java_dev_aios_mobile_DisplayLink_')>=8, 'Missing display JNI')
            require(b'Ldev/aios/mobile/ConsoleActivity;' in apk.read('classes.dex'), 'Missing console')
    print('APK contents and iOS Link page hashes passed')


if __name__ == '__main__':
    verify(Path(sys.argv[1]))
