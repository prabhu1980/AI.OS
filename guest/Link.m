// SPDX-License-Identifier: GPL-3.0-or-later
// AIOS Link, native guest app. Only public UIKit/Foundation selectors are used.
#if __has_include(<UIKit/UIKit.h>)
#import <UIKit/UIKit.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>
#else
#include "Types.h"
// Darwin arm64 POSIX ABI. Only the Link sandbox's own named pipes are opened.
extern int mkfifo(const char *, unsigned short), unlink(const char *), open(const char *, int, ...), close(int);
extern long read(int, void *, unsigned long), write(int, const void *, unsigned long);
enum { O_RDWR = 2, O_NONBLOCK = 4, O_NOFOLLOW = 0x100, O_CLOEXEC = 0x1000000 };
#endif

static NSString *document(NSString *name) {
    return [[NSHomeDirectory() stringByAppendingPathComponent:@"Documents"] stringByAppendingPathComponent:name];
}

// Keep the existing clipboard envelope: status, eight-byte random token, UTF-8 payload.
// The control file holds only an operation and a random ID. No clipboard text is staged.
static NSString *const liveKey = @"liveClipboard";
static NSString *const incoming = @".aios-clip-in", *const outgoing = @".aios-clip-out";
static NSString *const marker = @".aios-live";

static int createPipe(NSString *name) {
    NSString *path = document(name);
    unlink(path.fileSystemRepresentation);
    if (mkfifo(path.fileSystemRepresentation, 0600) != 0) return -1;
    return open(path.fileSystemRepresentation, O_RDWR | O_NONBLOCK | O_CLOEXEC | O_NOFOLLOW);
}

// UIPasteboard has no universal password flag. Skip common private values before
// the pipe as well as applying the host's stricter filters before publishing.
static BOOL shareable(NSString *text) {
    if (!text.length || text.length > 4087) return 0;
    NSString *s = text.lowercaseString;
    if ([s containsString:@"password"] || [s containsString:@"passcode"] ||
        [s containsString:@"verification code"] || [s containsString:@"token="] ||
        [s containsString:@"bearer "] || [s containsString:@"otp"] ||
        [s containsString:@"secret"] || [s containsString:@"private key"]) return 0;
    int digits = 0;
    for (unsigned long i = 0; i < text.length; ++i) {
        unsigned short c = [text characterAtIndex:i];
        if (c >= '0' && c <= '9') {
            if (++digits >= 4) return 0;
        } else digits = 0;
    }
    return 1;
}

@interface LinkController : UIViewController
- (void)becomeActive;
- (void)goInactive;
- (void)openShortcut:(NSURL *)url;
@end
@implementation LinkController {
    UITextField *number;
    UITextView *note;
    UILabel *status;
    UIScrollView *scroll;
    UIStackView *stack;
    double viewport;
    UIButton *liveButton;
    UILabel *liveHint;
    NSFileHandle *input;
    long observed;
    double lastActive;
    BOOL foreground, receiving;
}
- (void)put:(UIView *)view {
    view.translatesAutoresizingMaskIntoConstraints = 0;
    [stack addArrangedSubview:view];
    [view.heightAnchor constraintGreaterThanOrEqualToConstant:48].active = 1;
}
- (UILabel *)label:(NSString *)text style:(NSString *)style {
    UILabel *label = [UILabel new];
    label.text = text;
    label.font = [UIFont preferredFontForTextStyle:style];
    label.adjustsFontForContentSizeCategory = 1;
    label.numberOfLines = 0;
    [stack addArrangedSubview:label];
    return label;
}
- (UIButton *)control:(NSString *)text action:(SEL)action {
    UIButton *b = [UIButton buttonWithType:1];
    [b setTitle:text forState:0];
    [b addTarget:self action:action forControlEvents:64];
    b.titleLabel.font = [UIFont preferredFontForTextStyle:UIFontTextStyleBody];
    b.titleLabel.adjustsFontForContentSizeCategory = 1;
    b.titleLabel.numberOfLines = 0;
    b.backgroundColor = UIColor.secondarySystemGroupedBackgroundColor;
    return b;
}
- (void)button:(NSString *)text action:(SEL)action {
    [self put:[self control:text action:action]];
}
- (void)done { [self.view endEditing:1]; }
- (UIView *)doneBar {
    UIButton *done = [self control:@"Done" action:@selector(done)];
    done.frame = (CGRect){{0,0},{self.view.bounds.size.width,48}};
    done.autoresizingMask = 2;
    return done;
}
- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    if (viewport == scroll.bounds.size.height) return;
    viewport = scroll.bounds.size.height;
    UIView *field = [number isFirstResponder] ? (UIView *)number : [note isFirstResponder] ? note : 0;
    if (field) [scroll scrollRectToVisible:[field convertRect:field.bounds toView:scroll] animated:0];
}
- (void)viewDidLoad {
    [super viewDidLoad];
    self.view.backgroundColor = UIColor.systemGroupedBackgroundColor;
    scroll = [UIScrollView new];
    scroll.translatesAutoresizingMaskIntoConstraints = 0;
    scroll.keyboardDismissMode = 2;
    [self.view addSubview:scroll];
    UILayoutGuide *safe = self.view.safeAreaLayoutGuide;
    [scroll.topAnchor constraintEqualToAnchor:safe.topAnchor].active = 1;
    [scroll.leadingAnchor constraintEqualToAnchor:safe.leadingAnchor].active = 1;
    [scroll.trailingAnchor constraintEqualToAnchor:safe.trailingAnchor].active = 1;
    [scroll.bottomAnchor constraintEqualToAnchor:self.view.keyboardLayoutGuide.topAnchor].active = 1;
    stack = [UIStackView new];
    stack.axis = 1;
    stack.spacing = 10;
    stack.translatesAutoresizingMaskIntoConstraints = 0;
    [scroll addSubview:stack];
    UILayoutGuide *content = scroll.contentLayoutGuide;
    [stack.topAnchor constraintEqualToAnchor:content.topAnchor constant:16].active = 1;
    [stack.leadingAnchor constraintEqualToAnchor:content.leadingAnchor constant:20].active = 1;
    [stack.trailingAnchor constraintEqualToAnchor:content.trailingAnchor constant:-20].active = 1;
    [stack.bottomAnchor constraintEqualToAnchor:content.bottomAnchor constant:-24].active = 1;
    [stack.widthAnchor constraintEqualToAnchor:scroll.frameLayoutGuide.widthAnchor constant:-40].active = 1;
    [self label:@"AIOS Link" style:UIFontTextStyleTitle1];
    status = [self label:@"Compose here, then review calls and messages on Android."
                   style:UIFontTextStyleBody];
    [stack setCustomSpacing:22 afterView:status];
    [self label:@"Phone number" style:UIFontTextStyleHeadline];
    number = [UITextField new];
    number.borderStyle = 3;
    number.keyboardType = 5;
    number.font = [UIFont preferredFontForTextStyle:UIFontTextStyleBody];
    number.adjustsFontForContentSizeCategory = 1;
    number.placeholder = @"Include the country code";
    number.accessibilityLabel = @"Phone number";
    number.inputAccessoryView = [self doneBar];
    [self put:number];
    [self label:@"Message, link or note" style:UIFontTextStyleHeadline];
    note = [UITextView new];
    note.font = [UIFont preferredFontForTextStyle:UIFontTextStyleBody];
    note.adjustsFontForContentSizeCategory = 1;
    note.inputAccessoryView = [self doneBar];
    note.accessibilityLabel = @"Message, link or note";
    note.backgroundColor = UIColor.secondarySystemGroupedBackgroundColor;
    [self put:note];
    [note.heightAnchor constraintEqualToConstant:128].active = 1;
    [self button:@"Read Android inbox" action:@selector(inbox)];
    [self button:@"Open dialer" action:@selector(dial)];
    [self button:@"Open Messages" action:@selector(sms)];
    [self button:@"Share with Android" action:@selector(share)];
    [self button:@"Copy to Android" action:@selector(copyNote)];
    [self button:@"Open HTTPS link" action:@selector(web)];
    [self label:@"Live Clipboard" style:UIFontTextStyleHeadline];
    liveHint = [self label:@"Enable on both sides. Return to Link after copying. Recent plain text may replace the other clipboard. Avoid copying secrets."
                     style:UIFontTextStyleBody];
    liveButton = [self control:@"Enable Live Clipboard" action:@selector(toggleLive)];
    [self put:liveButton];
    [self label:@"On this device" style:UIFontTextStyleHeadline];
    [self button:@"Android apps" action:@selector(apps)];
    [self button:@"Wi-Fi" action:@selector(wifi)];
    [self button:@"Bluetooth" action:@selector(bluetooth)];
    [self button:@"Audio output" action:@selector(audio)];
}
- (void)signal:(NSString *)action {
    NSString *value = [action stringByAppendingString:NSUUID.UUID.UUIDString];
    if (![value writeToFile:document(marker) atomically:1 encoding:4 error:0])
        liveHint.text = @"Link unavailable. Check guest storage.";
}
- (void)toggleLive {
    NSUserDefaults *prefs = NSUserDefaults.standardUserDefaults;
    BOOL enable = ![prefs boolForKey:liveKey];
    [prefs setBool:enable forKey:liveKey];
    [self stopLive];
    lastActive = 0;
    [self startLive:enable];
}
- (void)stopLive {
    NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
    [center removeObserver:self name:UIPasteboardChangedNotification object:0];
    [center removeObserver:self name:NSFileHandleDataAvailableNotification object:input];
    unlink(document(marker).fileSystemRepresentation);
    [input closeFile];
    input = 0;
    unlink(document(incoming).fileSystemRepresentation);
    unlink(document(outgoing).fileSystemRepresentation);
}
- (void)startLive:(BOOL)first {
    BOOL enabled = [NSUserDefaults.standardUserDefaults boolForKey:liveKey];
    [liveButton setTitle:enabled ? @"Turn off Live Clipboard" : @"Enable Live Clipboard" forState:0];
    if (!enabled) {
        liveHint.text = @"Enable on both sides to sync recent plain text. Copying can replace the other clipboard. Avoid copying secrets.";
        return;
    }
    if (!foreground || input) return;
    int fd = createPipe(incoming);
    int reply = createPipe(outgoing);
    if (reply >= 0) close(reply);
    if (fd < 0 || reply < 0) {
        if (fd >= 0) close(fd);
        liveHint.text = @"Could not connect. Turn Live Clipboard off and back on.";
        return;
    }
    input = [[NSFileHandle alloc] initWithFileDescriptor:fd closeOnDealloc:1];
    NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
    [center addObserver:self selector:@selector(receive:) name:NSFileHandleDataAvailableNotification object:input];
    [center addObserver:self selector:@selector(copied:) name:UIPasteboardChangedNotification object:0];
    [input waitForDataInBackgroundAndNotify];
    UIPasteboard *board = UIPasteboard.generalPasteboard;
    double gap = NSDate.timeIntervalSinceReferenceDate - lastActive;
    BOOL recent = lastActive > 0 && gap >= 0 && gap < 60 && observed != board.changeCount;
    observed = board.changeCount;
    liveHint.text = @"On while Link is open. Return here within one minute of copying. iOS may ask for paste permission.";
    [self signal:first ? @"I" : recent && board.hasStrings ? @"R" : @"S"];
}
- (void)becomeActive {
    foreground = 1;
    [self startLive:0];
}
- (void)goInactive {
    if (!foreground) return;
    foreground = 0;
    lastActive = NSDate.timeIntervalSinceReferenceDate;
    [self stopLive];
}
- (void)copied:(NSNotification *)event {
    UIPasteboard *board = UIPasteboard.generalPasteboard;
    if (!foreground || !input || receiving || observed == board.changeCount) return;
    observed = board.changeCount;
    [self signal:board.hasStrings ? @"R" : @"S"];
}
- (void)receive:(NSNotification *)event {
    if (!input || !foreground || event.object != input) return;
    unsigned char packet[4096];
    long length = read(input.fileDescriptor, packet, sizeof packet);
    if (length >= 9) {
        int fd = open(document(outgoing).fileSystemRepresentation, O_RDWR | O_NONBLOCK | O_NOFOLLOW | O_CLOEXEC);
        if (fd >= 0) {
            unsigned char command = packet[0];
            unsigned long result = 9;
            packet[0] = 0;
            UIPasteboard *board = UIPasteboard.generalPasteboard;
            if (command == 'W' && length > 9 && observed == board.changeCount) {
                NSString *text = [[NSString alloc] initWithBytes:packet + 9 length:length - 9 encoding:4];
                if (text.length) {
                    receiving = 1;
                    board.string = text;
                    observed = board.changeCount;
                    receiving = 0;
                    packet[0] = 1;
                    liveHint.text = @"Text received from Android.";
                }
            } else if (command == 'R' && length == 9 && observed == board.changeCount && board.hasStrings) {
                // The operating system owns the paste prompt. Never retry a refusal.
                NSString *value = board.string;
                NSData *text = shareable(value) ? [value dataUsingEncoding:4] : 0;
                if (text.length > 4087) packet[0] = 2;
                else if (foreground && text.length && observed == board.changeCount) {
                    [text getBytes:packet + 9 length:text.length];
                    result += text.length;
                    packet[0] = 1;
                }
            }
            write(fd, packet, result);
            close(fd);
        }
    }
    if (foreground && input && event.object == input) [input waitForDataInBackgroundAndNotify];
}
- (void)show:(NSString *)message {
    [self.view endEditing:1];
    status.text = message;
    [scroll setContentOffset:(CGPoint){0,-scroll.adjustedContentInset.top} animated:0];
    UIAccessibilityPostNotification(UIAccessibilityAnnouncementNotification, message);
}
- (void)inbox {
    if (note.text.length) { [self show:@"Clear the message field before loading your inbox."]; return; }
    // A new Android draft might arrive while reading. Consume only the claimed file.
    NSString *path = document(@".aios-reading.txt");
    NSFileManager *files = NSFileManager.defaultManager;
    if (![files fileExistsAtPath:path] &&
        ![files moveItemAtPath:document(@"AIOS-inbox.txt") toPath:path error:0]) {
        [self show:@"No new text. Use Send to Link in AIOS."]; return;
    }
    NSString *draft = [NSString stringWithContentsOfFile:path encoding:4 error:0];
    if (!draft.length) { [self show:@"This draft could not be read. Check the guest storage."]; return; }
    note.text = draft;
    if (![files removeItemAtPath:path error:0]) {
        [self show:@"Text loaded. The guest still has a copy."]; return;
    }
    [self show:@"Text loaded. Edit it here or select it to copy."];
}
- (void)request:(NSString *)action target:(NSString *)target body:(NSString *)body {
    NSDictionary *request = @{@"id":NSUUID.UUID.UUIDString, @"action":action,
                              @"target":target ?: @"", @"body":body ?: @""};
    NSData *data = [NSJSONSerialization dataWithJSONObject:request options:0 error:0];
    if (!data || data.length > 16384) { [self show:@"Shorten the message and try again."]; return; }
    BOOL done = [data writeToFile:document(@"AIOS-request.json") atomically:1];
    [self show:done ? @"Opening in Android. If nothing opens, check the number or text."
                    : @"Could not save this request. Check storage."];
}
- (BOOL)hasNumber {
    NSString *s = [number.text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
    int digits = 0;
    for (unsigned long i = 0; i < s.length && s.length <= 32; i++) {
        unsigned short c = [s characterAtIndex:i];
        if (c >= '0' && c <= '9') digits++;
        else if ((i != 0 || c != '+') && c != ' ' && c != '-' && c != '(' && c != ')') {
            [self show:@"Use digits, spaces, brackets or hyphens. Add + only at the start."]; return 0;
        }
    }
    if (digits >= 7 && digits <= 15) { number.text = s; return 1; }
    [self show:@"Enter a full phone number with 7 to 15 digits."]; return 0;
}
- (BOOL)hasNote {
    if ([note.text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet].length) return 1;
    [self show:@"Type or paste some text first."]; return 0;
}
- (void)dial { if ([self hasNumber]) [self request:@"dial" target:number.text body:@""]; }
- (void)sms { if ([self hasNumber]) [self request:@"sms" target:number.text body:note.text]; }
- (void)share { if ([self hasNote]) [self request:@"share" target:@"" body:note.text]; }
- (void)copyNote { if ([self hasNote]) [self request:@"clipboard" target:@"" body:note.text]; }
- (void)web {
    NSString *text = [note.text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
    NSURLComponents *parts = [NSURLComponents componentsWithString:text];
    if ([text hasPrefix:@"https://"] && [parts.host containsString:@"."] && !parts.user &&
        !parts.password && !parts.port && ![text containsString:@" "] && text.length <= 4096)
        [self request:@"web" target:text body:@""];
    else [self show:@"Paste an HTTPS link into the message field."];
}
- (void)apps { [self request:@"apps" target:@"" body:@""]; }
- (void)wifi { [self request:@"wifi" target:@"" body:@""]; }
- (void)bluetooth { [self request:@"bluetooth" target:@"" body:@""]; }
- (void)audio { [self request:@"audio" target:@"" body:@""]; }
- (void)openShortcut:(NSURL *)url {
    // A Shortcut can prepare a call or text. Android owns the final confirmation.
    NSURLComponents *parts = [NSURLComponents componentsWithString:url.absoluteString];
    BOOL sms = [parts.host isEqualToString:@"sms"];
    if (![parts.scheme isEqualToString:@"aioslink"] || (!sms && ![parts.host isEqualToString:@"call"])
        || parts.user || parts.password || parts.port || parts.path.length || parts.fragment
        || parts.queryItems.count > 2 || url.absoluteString.length > 16384) return;
    NSString *target = 0, *body = 0;
    for (unsigned long i = 0; i < parts.queryItems.count; i++) {
        NSURLQueryItem *item = [parts.queryItems objectAtIndex:i];
        if ([item.name isEqualToString:@"number"] && !target && item.value.length) target = item.value;
        else if (sms && [item.name isEqualToString:@"body"] && !body && item.value) body = item.value;
        else return;
    }
    if (target.length < 7 || target.length > 32) {
        [self show:@"Add a complete phone number to your shortcut."]; return;
    }
    [self request:sms ? @"sms" : @"dial" target:target body:body];
}
@end

@interface LinkDelegate : UIResponder <UIApplicationDelegate>
@end
@implementation LinkDelegate
@end

@interface LinkScene : UIResponder <UIWindowSceneDelegate>
@property(nonatomic,strong) UIWindow *window;
@end
@implementation LinkScene
- (void)scene:(UIScene *)scene willConnectToSession:(UISceneSession *)session
      options:(UISceneConnectionOptions *)options {
    self.window = [[UIWindow alloc] initWithWindowScene:(UIWindowScene *)scene];
    self.window.rootViewController = [LinkController new];
    [self.window makeKeyAndVisible];
    [self scene:scene openURLContexts:options.URLContexts];
}
- (void)scene:(UIScene *)scene openURLContexts:(NSSet<UIOpenURLContext *> *)contexts {
    if (contexts.count == 1) [(LinkController *)self.window.rootViewController openShortcut:contexts.anyObject.URL];
}
- (void)sceneDidBecomeActive:(UIScene *)scene {
    [(LinkController *)self.window.rootViewController becomeActive];
}
- (void)sceneWillResignActive:(UIScene *)scene {
    [(LinkController *)self.window.rootViewController goInactive];
}
- (void)sceneDidDisconnect:(UIScene *)scene {
    [(LinkController *)self.window.rootViewController goInactive];
    self.window = 0;
}
@end
int main(int argc, char **argv) {
    @autoreleasepool { return UIApplicationMain(argc, argv, 0, @"LinkDelegate"); }
}
