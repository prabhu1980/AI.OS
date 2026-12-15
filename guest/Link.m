// SPDX-License-Identifier: GPL-3.0-or-later
// AIOS Link, native guest app. Only public UIKit/Foundation selectors are used.
#if __has_include(<UIKit/UIKit.h>)
#import <UIKit/UIKit.h>
#else
#include "Types.h"
#endif

static NSString *document(NSString *name) {
    return [[NSHomeDirectory() stringByAppendingPathComponent:@"Documents"] stringByAppendingPathComponent:name];
}

@interface LinkController : UIViewController
@end
@implementation LinkController {
    UITextField *number;
    UITextView *note;
    UILabel *status;
    UIScrollView *scroll;
    UIStackView *stack;
    double viewport;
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
    status = [self label:@"Compose here, then review on Android. Nothing is sent automatically."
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
    [self button:@"Review call" action:@selector(dial)];
    [self button:@"Review text message" action:@selector(sms)];
    [self button:@"Share with Android" action:@selector(share)];
    [self button:@"Copy to Android" action:@selector(copyNote)];
    [self button:@"Open HTTPS link" action:@selector(web)];
    [self label:@"On this device" style:UIFontTextStyleHeadline];
    [self button:@"Android apps" action:@selector(apps)];
    [self button:@"Wi-Fi" action:@selector(wifi)];
    [self button:@"Bluetooth" action:@selector(bluetooth)];
    [self button:@"Audio output" action:@selector(audio)];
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
    NSString *input = [NSString stringWithContentsOfFile:path encoding:4 error:0];
    if (!input.length) { [self show:@"This draft could not be read. Check the guest storage."]; return; }
    note.text = input;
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
    [self show:done ? @"Request ready for review. If Android stays closed, check the bridge and your input."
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
}
- (void)sceneDidDisconnect:(UIScene *)scene { self.window = 0; }
@end
int main(int argc, char **argv) {
    @autoreleasepool { return UIApplicationMain(argc, argv, 0, @"LinkDelegate"); }
}
