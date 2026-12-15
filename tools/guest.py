"""Build the phone-side ARM64 Mach-O. No Apple files, SDK or firmware are packaged."""
import plistlib
import shutil
import subprocess


def build_guest(bin_dir, work):
    bin_dir, work = bin_dir.resolve(), work.resolve()
    app = work / 'assets/link/Payload/AIOSLink.app'
    app.mkdir(parents=True, exist_ok=True)
    obj = work / 'Link.o'
    subprocess.run([bin_dir/'clang', '-target', 'arm64-apple-ios27.0', '-fobjc-arc', '-fblocks',
                    '-Os', '-Werror', '-c', 'guest/Link.m', '-o', obj], check=True)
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
            ['_OBJC_CLASS_$_NS'+n for n in ('Array CharacterSet Date Dictionary FileHandle FileManager Predicate '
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
        CFBundleVersion='3', CFBundleShortVersionString='0.3', CFBundleSupportedPlatforms=['iPhoneOS'],
        CFBundleURLTypes=[dict(CFBundleURLName=bundle_id, CFBundleURLSchemes=['aioslink'])],
        CFBundleIconFiles=['Icon.png'], UIDeviceFamily=[1], MinimumOSVersion='27.0',
        UIApplicationSceneManifest=dict(UIApplicationSupportsMultipleScenes=False,
            UISceneConfigurations=dict(UIWindowSceneSessionRoleApplication=[scene])),
        LSRequiresIPhoneOS=True, UILaunchScreen={}, UISupportedInterfaceOrientations=['UIInterfaceOrientationPortrait'])
    (app/'Info.plist').write_bytes(plistlib.dumps(info))
    print('Built AIOS Link for iOS arm64')
