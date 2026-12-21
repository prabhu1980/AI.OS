"""Build the phone-side ARM64 Mach-O. No Apple files, SDK or firmware are packaged."""
import hashlib
from pathlib import Path
import plistlib
import shutil
import subprocess


def build_guest(bin_dir, work):
    bin_dir, work = bin_dir.resolve(), work.resolve()
    app = work / 'assets/link/Payload/AIOSLink.app'
    app.mkdir(parents=True, exist_ok=True)
    obj = work / 'Link.o'
    # Embed the same 3:2 flag as the docs. The IPA still contains exactly three members.
    flag = (Path(__file__).resolve().parents[1] / 'docs/india.png').read_bytes()
    if hashlib.sha256(flag).hexdigest() != '298b7345cdee5878a03ac3709c4c65b2e2dd241c146c5d225c66aa5d31dd30b7':
        raise ValueError('Unexpected Indian flag artwork')
    (work / 'FlagData.h').write_text(
        'static const unsigned char indiaPNG[] = {' + ','.join(map(str, flag)) + '};\n', encoding='ascii')
    subprocess.run([bin_dir/'clang', '-target', 'arm64-apple-ios27.0', '-fobjc-arc', '-fblocks',
                    '-I', work, '-Os', '-Werror', '-c', 'guest/Link.m', '-o', obj], check=True)
    # Link-time symbol declarations for public OS frameworks. No stubs ship.
    libs = {
        '/usr/lib/libSystem.B.dylib': ['dyld_stub_binder', '___stack_chk_guard', '___stack_chk_fail',
            '_open', '_read', '_write', '_close', '_unlink', '_mkfifo'],
        '/usr/lib/libobjc.A.dylib': ['__objc_empty_cache', '_OBJC_CLASS_$_NSObject',
            '_OBJC_METACLASS_$_NSObject'] + ['_objc_'+s for s in (
            'alloc autoreleasePoolPop autoreleasePoolPush autoreleaseReturnValue msgSend msgSendSuper2 '
            'release retain retainAutoreleasedReturnValue unsafeClaimAutoreleasedReturnValue storeStrong').split()],
        '/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation': ['___CFConstantStringClassReference'],
        '/System/Library/Frameworks/Foundation.framework/Foundation': ['_NSHomeDirectory',
            '_NSFileHandleDataAvailableNotification', '_NSFileTypeRegular', '_NSURLAuthenticationMethodServerTrust',
            '_NSRunLoopCommonModes'] +
            ['_OBJC_CLASS_$_NS'+n for n in ('Array AttributedString MutableAttributedString Data '
                'CharacterSet Date Dictionary FileHandle FileManager Predicate '
                'JSONSerialization NotificationCenter String Timer URLComponents UUID UserDefaults '
                'HTTPURLResponse MutableURLRequest OperationQueue RunLoop URL URLSession URLSessionConfiguration').split()],
        '/System/Library/Frameworks/Contacts.framework/Contacts': [
            '_CNContactPhoneNumbersKey', '_OBJC_CLASS_$_CNPhoneNumber'],
        '/System/Library/Frameworks/ContactsUI.framework/ContactsUI': [
            '_OBJC_CLASS_$_CNContactPickerViewController'],
        '/System/Library/Frameworks/UIKit.framework/UIKit': [
            '_UIApplicationMain', '_UIAccessibilityPostNotification', '_UIAccessibilityAnnouncementNotification',
            '_UIPasteboardChangedNotification', '_OBJC_CLASS_$_UIPasteboard',
            '_UIFontTextStyleBody', '_UIFontTextStyleHeadline', '_UIFontTextStyleTitle1',
            '_UIFontTextStyleFootnote', '_UIAccessibilityTraitHeader',
            '_UIContentSizeCategoryDidChangeNotification', '_OBJC_CLASS_$_NSTextAttachment',
            '_OBJC_METACLASS_$_UIResponder', '_OBJC_METACLASS_$_UIViewController'] +
            ['_OBJC_CLASS_$_UI'+n for n in ('Button ButtonConfiguration Color Font Image Label Responder '
                'ScrollView SegmentedControl StackView TextField TextView ViewController Window').split()]
    }
    stubs = []
    for i, (path, names) in enumerate(libs.items()):
        stub = work / f'lib{i}.tbd'
        stub.write_text('--- !tapi-tbd-v3\narchs: [ arm64 ]\nplatform: ios\ninstall-name: '+path+
                        '\nexports:\n  - archs: [ arm64 ]\n    symbols: [ '+', '.join(names)+' ]\n...\n', newline='\n')
        stubs.append(stub)
    # ld64.lld uses the output filename as the ad-hoc CodeDirectory identifier. Pass
    # the bare bundle ID, never a host filesystem path, then set the executable name.
    bundle_id = 'dev.aios.link'
    subprocess.run([bin_dir/'ld.lld', '-flavor','darwin', '-arch','arm64',
        '-platform_version','ios','27.0','27.0', '-adhoc_codesign', '-o',bundle_id,obj,*stubs],
        cwd=app, check=True)
    (app/bundle_id).replace(app/'AIOSLink')
    shutil.copy('res/drawable-nodpi/aios.png', app/'Icon.png')
    scene = dict(UISceneConfigurationName='Default', UISceneDelegateClassName='LinkScene')
    info = dict(CFBundleIdentifier=bundle_id, CFBundleExecutable='AIOSLink',
        CFBundleName='AIOS Link', CFBundleDisplayName='AIOS Link', CFBundlePackageType='APPL',
        CFBundleVersion='4', CFBundleShortVersionString='0.4', CFBundleSupportedPlatforms=['iPhoneOS'],
        CFBundleURLTypes=[dict(CFBundleURLName=bundle_id, CFBundleURLSchemes=['aioslink'])],
        CFBundleIconFiles=['Icon.png'], UIDeviceFamily=[1], MinimumOSVersion='27.0',
        UIApplicationSceneManifest=dict(UIApplicationSupportsMultipleScenes=False,
            UISceneConfigurations=dict(UIWindowSceneSessionRoleApplication=[scene])),
        LSRequiresIPhoneOS=True, UILaunchScreen={}, UISupportedInterfaceOrientations=['UIInterfaceOrientationPortrait'])
    (app/'Info.plist').write_bytes(plistlib.dumps(info))
    print('Built AIOS Link for iOS arm64')


def build_location(bin_dir, work):
    """ARM64 guest daemon. fwprep starts it when usr/libexec/idroid-location exists."""
    bin_dir, work = Path(bin_dir).resolve(), Path(work).resolve()
    obj = work / 'Location.o'
    out = work / 'idroid-location'
    subprocess.run([bin_dir/'clang', '-target', 'arm64-apple-ios27.0', '-fobjc-arc',
                    '-Os', '-Werror', '-c', 'guest/Location.m', '-o', obj], check=True)
    libs = {
        '/usr/lib/libSystem.B.dylib': ['dyld_stub_binder', '___stack_chk_guard', '___stack_chk_fail',
            '_dlopen', '_sysctlbyname', '_sleep', '_access', '_open', '_close', '_strerror', '___error', '_memset'],
        '/usr/lib/libobjc.A.dylib': ['__objc_empty_cache', '_OBJC_CLASS_$_NSObject', '_objc_alloc',
            '_objc_autoreleasePoolPop', '_objc_autoreleasePoolPush', '_objc_msgSend', '_objc_release',
            '_objc_retain', '_objc_retainAutoreleasedReturnValue', '_objc_storeStrong',
            '_objc_unsafeClaimAutoreleasedReturnValue'],
        '/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation': ['___CFConstantStringClassReference'],
        '/System/Library/Frameworks/Foundation.framework/Foundation': [
            '_NSClassFromString', '_NSLog', '_OBJC_CLASS_$_NSDate', '_OBJC_CLASS_$_NSString'],
        '/System/Library/Frameworks/CoreLocation.framework/CoreLocation': [
            '_OBJC_CLASS_$_CLLocation', '_OBJC_CLASS_$_CLLocationManager'],
    }
    stubs = []
    for i, (path, names) in enumerate(libs.items()):
        stub = work / f'location{i}.tbd'
        stub.write_text('--- !tapi-tbd-v3\narchs: [ arm64 ]\nplatform: ios\ninstall-name: '+path+
                        '\nexports:\n  - archs: [ arm64 ]\n    symbols: [ '+', '.join(names)+' ]\n...\n', newline='\n')
        stubs.append(stub)
    subprocess.run([bin_dir/'ld.lld', '-flavor', 'darwin', '-arch', 'arm64',
                    '-platform_version', 'ios', '27.0', '27.0', '-adhoc_codesign', '-o', out.name, obj, *stubs],
                   cwd=work, check=True)
    print('Built idroid-location for iOS arm64')
    return out
