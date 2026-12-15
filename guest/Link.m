// SPDX-License-Identifier: GPL-3.0-or-later
// AIOS Link, native guest app using public iOS frameworks.
#if __has_include(<UIKit/UIKit.h>)
#import <UIKit/UIKit.h>
#import <Contacts/Contacts.h>
#import <ContactsUI/ContactsUI.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>
#else
#include "Types.h"
// Darwin arm64 POSIX ABI. Only the Link sandbox's pipes and connection snapshot are opened.
extern int mkfifo(const char *, unsigned short), unlink(const char *), open(const char *, int, ...), close(int);
extern long read(int, void *, unsigned long), write(int, const void *, unsigned long);
enum { O_RDONLY = 0, O_RDWR = 2, O_NONBLOCK = 4, O_NOFOLLOW = 0x100, O_CLOEXEC = 0x1000000 };
#endif
#include "FlagData.h"

static NSString *document(NSString *name) {
    return [[NSHomeDirectory() stringByAppendingPathComponent:@"Documents"] stringByAppendingPathComponent:name];
}

// Browser responses are data, never filesystem paths. Only opaque host-issued IDs may go back.
static BOOL validListing(NSArray *lines, unsigned long count) {
    if (count < 1 || count > 13) return 0;
    for (unsigned long i = 0; i < count; i++) {
        NSString *line = [lines objectAtIndex:i];
        unsigned long offset = i ? 35 : 0;
        if (line.length <= offset || line.length - offset > 512) return 0;
        if (i) {
            unsigned short type = [line characterAtIndex:0];
            if ((type != 'd' && type != 'f') || [line characterAtIndex:1] != '\t'
                     || [line characterAtIndex:34] != '\t') return 0;
            for (unsigned long j = 2; j < 34; j++) {
                unsigned short c = [line characterAtIndex:j];
                if (!(c >= '0' && c <= '9') && !(c >= 'a' && c <= 'f')) return 0;
            }
        }
        for (unsigned long j = offset; j < line.length; j++) {
            unsigned short c = [line characterAtIndex:j];
            if (c < 32 || (c >= 0x7f && c < 0xa0) || (c >= 0x2028 && c <= 0x202e)
                    || (c >= 0x2066 && c <= 0x2069)) return 0;
        }
    }
    return 1;
}

// Android refreshes this small read-only snapshot every 15 s. Show no old network name
// when the app stops updating or when the clocks disagree.
static NSString *connectionSnapshot(void) {
    NSString *path = document(@"AIOS-network.txt");
    NSDictionary *file = [NSFileManager.defaultManager attributesOfItemAtPath:path error:0];
    NSDate *modified = [file fileModificationDate];
    if (!modified || ![[file fileType] isEqualToString:NSFileTypeRegular]) return 0;
    double age = -[modified timeIntervalSinceNow];
    if (age > 45 || age < -5) return @"Connection status expired. Waiting for Android.";
    int fd = open(path.fileSystemRepresentation, O_RDONLY | O_NONBLOCK | O_NOFOLLOW | O_CLOEXEC);
    if (fd < 0) return 0;
    unsigned char bytes[513];
    long n = read(fd, bytes, sizeof bytes);
    close(fd);
    if (n <= 0 || n == sizeof bytes) return 0;
    NSString *value = [[NSString alloc] initWithBytes:bytes length:n encoding:4];
    value = [value stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
    int lines = 1;
    for (unsigned long i = 0; i < value.length; i++) {
        unsigned short c = [value characterAtIndex:i];
        if (c == '\n') {
            if (++lines > 3) return 0;
        } else if (c < 32 || (c >= 0x7f && c < 0xa0) || (c >= 0x2028 && c <= 0x202e)
                   || (c >= 0x2066 && c <= 0x2069)) return 0;
    }
    return value.length ? value : 0;
}

// Keep the existing clipboard envelope: status, eight-byte random token, UTF-8 payload.
// The control file holds only an operation and a random ID. No clipboard text is staged.
static NSString *const liveKey = @"liveClipboard";
static NSString *const incoming = @".aios-clip-in", *const outgoing = @".aios-clip-out";
static NSString *const marker = @".aios-live";
static NSString *const ready = @".aios-ready";
static NSString *const messages = @".aios-message";
static NSString *const listing = @".aios-files";
static NSString *const testURL = @"https://www.apple.com/library/test/success.html";
static NSString *const testHint = @"This iOS test contacts www.apple.com only when tapped.";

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

@interface LinkController : UIViewController <NSURLSessionDataDelegate, CNContactPickerDelegate>
- (void)becomeActive;
- (void)goInactive;
- (void)openShortcut:(NSURL *)url;
@end
@implementation LinkController {
    UITextField *number;
    UITextView *note;
    UILabel *status;
    UILabel *messagePreview;
    UIButton *hideMessage;
    NSLayoutConstraint *hideHeight;
    NSFileHandle *messagePipe;
    NSTimer *messageExpiry;
    NSTimer *messageReset;
    UIScrollView *browser;
    NSTimer *listingTimer;
    NSString *itemIDs[12];
    BOOL fileItems[12], awaitingCopy;
    unsigned int attemptsLeft;
    UILabel *connection;
    UILabel *route;
    NSString *lastSummary;
    UIStackView *header;
    UISegmentedControl *sections;
    UIScrollView *pages[3];
    UIStackView *columns[3];
    double statusUntil;
    double nextPresence;
    NSTimer *connectionTimer;
    UIButton *testButton;
    UILabel *testResult;
    NSURLSession *probe;
    NSTimer *probeDeadline;
    double resultUntil;
    UIScrollView *scroll;
    UIStackView *stack;
    double viewport;
    UIView *focusedField;
    UIButton *liveButton;
    UILabel *liveHint;
    UILabel *credits;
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
    if (style == UIFontTextStyleTitle1 || style == UIFontTextStyleHeadline)
        label.accessibilityTraits |= UIAccessibilityTraitHeader;
    if (style == UIFontTextStyleFootnote) label.textColor = UIColor.secondaryLabelColor;
    [stack addArrangedSubview:label];
    return label;
}
- (void)style:(UIButton *)button title:(NSString *)text symbol:(NSString *)symbol filled:(BOOL)filled {
    UIButtonConfiguration *style = filled ? [UIButtonConfiguration filledButtonConfiguration]
                                         : [UIButtonConfiguration tintedButtonConfiguration];
    style.title = text;
    style.titleLineBreakMode = 0; // Word wrap for large text sizes.
    style.image = [UIImage systemImageNamed:symbol];
    style.imagePadding = 7;
    button.configuration = style;
    button.accessibilityLabel = text;
    button.titleLabel.numberOfLines = 0;
}
- (UIButton *)control:(NSString *)text symbol:(NSString *)symbol action:(SEL)action {
    UIButton *b = [UIButton buttonWithType:1];
    [self style:b title:text symbol:symbol filled:action == @selector(callSIM)];
    [b addTarget:self action:action forControlEvents:64];
    return b;
}
- (void)row:(UIButton *)first and:(UIButton *)second {
    UIStackView *row = [UIStackView new];
    row.axis = 0;
    row.distribution = 1; // Fill equally, allow titles to wrap with Dynamic Type.
    row.spacing = 10;
    [row addArrangedSubview:first];
    [row addArrangedSubview:second];
    [first.heightAnchor constraintGreaterThanOrEqualToConstant:48].active = 1;
    [second.heightAnchor constraintGreaterThanOrEqualToConstant:48].active = 1;
    [stack addArrangedSubview:row];
}
- (void)done { [self.view endEditing:1]; }
- (UIView *)doneBar {
    UIButton *done = [self control:@"Done" symbol:@"checkmark" action:@selector(done)];
    done.frame = (CGRect){{0,0},{self.view.bounds.size.width,48}};
    done.autoresizingMask = 2;
    return done;
}
- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    // Keep both touch targets full width on smaller screens and at large Dynamic Type sizes.
    long axis = stack.bounds.size.width < 330 || [UIFont preferredFontForTextStyle:UIFontTextStyleBody].pointSize > 18;
    NSArray *views = stack.arrangedSubviews;
    for (unsigned long i = 0; i < views.count; ++i) {
        UIStackView *row = [views objectAtIndex:i];
        if ([row isKindOfClass:UIStackView.class] && row.axis != axis) row.axis = axis;
    }
    UIView *field = [number isFirstResponder] ? (UIView *)number : [note isFirstResponder] ? note : 0;
    if (viewport == scroll.bounds.size.height && field == focusedField) return;
    viewport = scroll.bounds.size.height;
    focusedField = field;
    if (field) [scroll scrollRectToVisible:[field convertRect:field.bounds toView:scroll] animated:0];
}
- (UIStackView *)contentFor:(UIScrollView *)container {
    container.translatesAutoresizingMaskIntoConstraints = 0;
    container.keyboardDismissMode = 2;
    [self.view addSubview:container];
    UILayoutGuide *safe = self.view.safeAreaLayoutGuide;
    [container.topAnchor constraintEqualToAnchor:header.bottomAnchor].active = 1;
    [container.leadingAnchor constraintEqualToAnchor:safe.leadingAnchor].active = 1;
    [container.trailingAnchor constraintEqualToAnchor:safe.trailingAnchor].active = 1;
    [container.bottomAnchor constraintEqualToAnchor:self.view.keyboardLayoutGuide.topAnchor].active = 1;
    UIStackView *column = [UIStackView new];
    column.axis = 1;
    column.spacing = 10;
    column.translatesAutoresizingMaskIntoConstraints = 0;
    [container addSubview:column];
    UILayoutGuide *content = container.contentLayoutGuide;
    [column.topAnchor constraintEqualToAnchor:content.topAnchor constant:16].active = 1;
    [column.leadingAnchor constraintEqualToAnchor:content.leadingAnchor constant:20].active = 1;
    [column.trailingAnchor constraintEqualToAnchor:content.trailingAnchor constant:-20].active = 1;
    [column.bottomAnchor constraintEqualToAnchor:content.bottomAnchor constant:-24].active = 1;
    [column.widthAnchor constraintEqualToAnchor:container.frameLayoutGuide.widthAnchor constant:-40].active = 1;
    return column;
}
- (void)viewDidLoad {
    [super viewDidLoad];
    self.view.backgroundColor = UIColor.systemGroupedBackgroundColor;
    header = [UIStackView new];
    header.axis = 1;
    header.spacing = 6;
    header.translatesAutoresizingMaskIntoConstraints = 0;
    [self.view addSubview:header];
    UILayoutGuide *safe = self.view.safeAreaLayoutGuide;
    [header.leadingAnchor constraintEqualToAnchor:safe.leadingAnchor constant:20].active = 1;
    [header.trailingAnchor constraintEqualToAnchor:safe.trailingAnchor constant:-20].active = 1;
    [header.topAnchor constraintEqualToAnchor:safe.topAnchor constant:8].active = 1;
    stack = header;
    [self label:@"AIOS Link" style:UIFontTextStyleTitle1];
    route = [self label:@"Checking connection…" style:UIFontTextStyleFootnote];
    route.numberOfLines = 1;
    [header setCustomSpacing:12 afterView:route];
    sections = [[UISegmentedControl alloc] initWithItems:@[@"Call & text", @"Files", @"Devices"]];
    sections.selectedSegmentIndex = 0;
    [sections addTarget:self action:@selector(selectPage) forControlEvents:4096]; // Value changed.
    [header addArrangedSubview:sections];
    [sections.heightAnchor constraintGreaterThanOrEqualToConstant:38].active = 1;
    status = [self label:@"" style:UIFontTextStyleFootnote];
    status.numberOfLines = 2;
    status.hidden = 1;

    // Each page owns its editor, layout and scroll position for the lifetime of this scene.
    for (unsigned int i = 0; i < 3; ++i) {
        pages[i] = [UIScrollView new];
        columns[i] = [self contentFor:pages[i]];
        pages[i].hidden = i != 0;
    }
    scroll = pages[0];
    stack = columns[0];
    [self buildCalls];
    stack = columns[1];
    [self buildFiles];
    stack = columns[2];
    [self buildDevices];
    stack = columns[0];
}
- (void)selectPage {
    long index = sections.selectedSegmentIndex;
    if (index < 0 || index > 2) return;
    [self done];
    if (browser) [self closeFolder];
    status.hidden = 1;
    for (long i = 0; i < 3; ++i) pages[i].hidden = i != index;
    scroll = pages[index];
    stack = columns[index];
    viewport = 0;
    if (!index) [sections setTitle:@"Call & text" forSegmentAtIndex:0];
}
- (void)buildCalls {
    messagePreview = [self label:@"" style:UIFontTextStyleBody];
    messagePreview.numberOfLines = 5;
    messagePreview.hidden = 1;
    hideMessage = [self control:@"Hide message" symbol:@"eye.slash" action:@selector(clearMessage)];
    [stack addArrangedSubview:hideMessage];
    hideHeight = [hideMessage.heightAnchor constraintGreaterThanOrEqualToConstant:48];
    hideMessage.hidden = 1;
    number = [UITextField new];
    number.borderStyle = 3;
    number.keyboardType = 5;
    number.font = [UIFont preferredFontForTextStyle:UIFontTextStyleTitle1];
    number.adjustsFontForContentSizeCategory = 1;
    number.placeholder = @"Phone number";
    number.accessibilityLabel = @"Phone number";
    number.inputAccessoryView = [self doneBar];
    [self put:number];
    [number.heightAnchor constraintGreaterThanOrEqualToConstant:56].active = 1;
    UIButton *call = [self control:@"Call with SIM" symbol:@"phone.fill" action:@selector(callSIM)];
    call.accessibilityHint = @"Review the number on Android before placing a call.";
    [self put:call];
    [self row:[self control:@"Contacts" symbol:@"person.crop.circle" action:@selector(chooseNumber)]
          and:[self control:@"Open dialer" symbol:@"number" action:@selector(dial)]];
    [self label:@"Message or link" style:UIFontTextStyleHeadline];
    note = [UITextView new];
    note.font = [UIFont preferredFontForTextStyle:UIFontTextStyleBody];
    note.adjustsFontForContentSizeCategory = 1;
    note.inputAccessoryView = [self doneBar];
    note.accessibilityLabel = @"Message or link";
    note.backgroundColor = UIColor.secondarySystemGroupedBackgroundColor;
    [self put:note];
    [note.heightAnchor constraintEqualToConstant:104].active = 1;
    [self row:[self control:@"Messages" symbol:@"message.fill" action:@selector(sms)]
          and:[self control:@"Get draft" symbol:@"tray" action:@selector(inbox)]];
    [self row:[self control:@"Share" symbol:@"square.and.arrow.up" action:@selector(share)]
          and:[self control:@"Copy" symbol:@"doc.on.doc" action:@selector(copyNote)]];
    UIButton *faceTime = [self control:@"Join FaceTime link" symbol:@"video" action:@selector(faceTime)];
    faceTime.accessibilityHint = @"Open an invitation in your Android browser.";
    [self row:faceTime and:[self control:@"Open link" symbol:@"safari" action:@selector(web)]];
    [self label:@"Review calls and texts on Android. Turn on message previews in AIOS Sync." style:UIFontTextStyleFootnote];
}
- (void)buildFiles {
    [self label:@"Android storage" style:UIFontTextStyleHeadline];
    [self put:[self control:@"Browse Android files" symbol:@"folder" action:@selector(rootFolder)]];
    [self put:[self control:@"Choose files on Android" symbol:@"square.and.arrow.down" action:@selector(files)]];
    [self label:@"Choose a folder once in AIOS → Files. Find copies in Files → On My iPhone → AIOS." style:UIFontTextStyleFootnote];
}
- (void)buildDevices {
    [self label:@"Android connections" style:UIFontTextStyleHeadline];
    connection = [self label:@"Checking connection…" style:UIFontTextStyleBody];
    UIButton *wifi = [self control:@"Wi-Fi" symbol:@"wifi" action:@selector(wifi)];
    wifi.accessibilityHint = @"Choose a Wi-Fi network on Android.";
    UIButton *data = [self control:@"Mobile data" symbol:@"antenna.radiowaves.left.and.right" action:@selector(mobile)];
    data.accessibilityHint = @"Open mobile network settings on Android.";
    [self row:wifi and:data];
    UIButton *pair = [self control:@"Bluetooth" symbol:@"headphones" action:@selector(bluetooth)];
    pair.accessibilityHint = @"Pair a Bluetooth accessory on Android.";
    UIButton *output = [self control:@"Audio output" symbol:@"speaker.wave.2" action:@selector(audio)];
    output.accessibilityHint = @"Choose audio output on Android.";
    [self row:pair and:output];
    UIButton *battery = [self control:@"Read accessory battery" symbol:@"battery.75" action:@selector(accessoryBattery)];
    battery.accessibilityHint = @"Choose a paired Bluetooth accessory on Android to check its battery once.";
    testButton = [self control:@"Test iOS internet" symbol:@"globe" action:@selector(testInternet)];
    testButton.accessibilityHint = testHint;
    [self row:battery and:testButton];
    testResult = [self label:testHint style:UIFontTextStyleFootnote];
    [stack setCustomSpacing:18 afterView:testResult];
    liveButton = [self control:@"Enable Live Clipboard" symbol:@"doc.on.clipboard" action:@selector(toggleLive)];
    [self put:liveButton];
    liveHint = [self label:@"" style:UIFontTextStyleFootnote];
    [self put:[self control:@"Android apps" symbol:@"square.grid.2x2" action:@selector(apps)]];
    credits = [self label:@"" style:UIFontTextStyleFootnote];
    [self updateCredits:0];
    [NSNotificationCenter.defaultCenter addObserver:self selector:@selector(updateCredits:)
        name:UIContentSizeCategoryDidChangeNotification object:0];
}
- (void)updateCredits:(NSNotification *)notification {
    UIFont *font = [UIFont preferredFontForTextStyle:UIFontTextStyleFootnote];
    UIImage *flag = [UIImage imageWithData:[NSData dataWithBytes:indiaPNG length:sizeof indiaPNG]];
    if (flag) {
        NSTextAttachment *attachment = [NSTextAttachment new];
        attachment.image = flag;
        double height = font.pointSize;
        attachment.bounds = (CGRect){{0, (font.capHeight - height) * .5}, {height * 1.5, height}};
        NSMutableAttributedString *line = [[NSMutableAttributedString alloc] initWithString:@"Made in India\u00a0"];
        [line appendAttributedString:[NSAttributedString attributedStringWithAttachment:attachment]];
        [line appendAttributedString:[[NSAttributedString alloc] initWithString:@" with\u00a0❤️ by\u00a0Purpledrops"]];
        credits.attributedText = line;
    } else {
        credits.text = @"Made in India with ❤️ by Purpledrops";
    }
    credits.font = font;
    credits.textAlignment = 1;
    credits.accessibilityLabel = @"Made in India with love by Purpledrops";
}
- (void)chooseNumber {
    if (!foreground || self.presentedViewController) return;
    [self done];
    CNContactPickerViewController *picker = [CNContactPickerViewController new];
    picker.delegate = self;
    picker.displayedPropertyKeys = @[CNContactPhoneNumbersKey];
    picker.predicateForSelectionOfContact = [NSPredicate predicateWithValue:0];
    picker.predicateForSelectionOfProperty = [NSPredicate predicateWithFormat:@"key == %@", CNContactPhoneNumbersKey];
    [self presentViewController:picker animated:1 completion:0];
}
- (void)contactPicker:(CNContactPickerViewController *)picker didSelectContactProperty:(CNContactProperty *)property {
    // Only fill the chosen number. Sharing and calling still require separate taps.
    if (![property.key isEqualToString:CNContactPhoneNumbersKey] || ![property.value isKindOfClass:CNPhoneNumber.class]) return;
    NSString *chosen = ((CNPhoneNumber *)property.value).stringValue;
    if (!chosen.length || chosen.length > 64) { [self show:@"Choose another phone number."]; return; }
    // Normalize visual separators without deleting extensions or dial modifiers.
    chosen = [chosen stringByReplacingOccurrencesOfString:@"\u00a0" withString:@" "];
    chosen = [chosen stringByReplacingOccurrencesOfString:@"\u202f" withString:@" "];
    number.text = [chosen stringByReplacingOccurrencesOfString:@"\u2011" withString:@"-"];
    status.hidden = 1;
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
    [self style:liveButton title:enabled ? @"Turn off Live Clipboard" : @"Enable Live Clipboard"
         symbol:enabled ? @"checkmark.circle.fill" : @"doc.on.clipboard" filled:enabled];
    if (!enabled) {
        liveHint.text = @"Enable on both sides to sync plain text. Copies can replace the other clipboard. Avoid copying secrets.";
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
// One foreground HEAD request. Reject every redirect and cancel before any body is delivered.
// The session's main operation queue serializes delegate calls with scene changes and taps.
- (void)clearTest {
    [probeDeadline invalidate];
    probeDeadline = 0;
    [probe invalidateAndCancel];
    probe = 0;
    testButton.enabled = 1;
    testResult.text = testHint;
    resultUntil = 0;
}
- (void)finishTest:(BOOL)success {
    if (!probe) return;
    [self clearTest];
    if (!foreground) return;
    resultUntil = NSDate.timeIntervalSinceReferenceDate + 20;
    testResult.text = success ? @"iOS test passed. Apple replied over HTTPS."
                              : @"iOS could not verify Apple over HTTPS. Check the network and try again.";
    UIAccessibilityPostNotification(UIAccessibilityAnnouncementNotification, testResult.text);
}
- (void)expiredTest:(NSTimer *)timer {
    if (timer == probeDeadline) [self finishTest:0];
}
- (void)testInternet {
    if (!foreground || probe) return;
    [self clearTest];
    testButton.enabled = 0;
    testResult.text = @"Testing iOS access to www.apple.com…";
    NSURLSessionConfiguration *config = NSURLSessionConfiguration.ephemeralSessionConfiguration;
    config.HTTPCookieStorage = 0;
    config.HTTPShouldSetCookies = 0;
    config.URLCredentialStorage = 0;
    config.URLCache = 0;
    config.waitsForConnectivity = 0;
    config.timeoutIntervalForRequest = 6;
    config.timeoutIntervalForResource = 8;
    NSMutableURLRequest *request = [NSMutableURLRequest requestWithURL:[NSURL URLWithString:testURL]
                            cachePolicy:NSURLRequestReloadIgnoringLocalCacheData timeoutInterval:6];
    request.HTTPMethod = @"HEAD";
    [request setValue:@"no-cache, no-store" forHTTPHeaderField:@"Cache-Control"];
    probe = [NSURLSession sessionWithConfiguration:config delegate:self delegateQueue:NSOperationQueue.mainQueue];
    probeDeadline = [NSTimer scheduledTimerWithTimeInterval:9 target:self selector:@selector(expiredTest:)
                                                 userInfo:0 repeats:0];
    [[probe dataTaskWithRequest:request] resume];
}
- (void)URLSession:(NSURLSession *)session task:(NSURLSessionTask *)task
    willPerformHTTPRedirection:(NSHTTPURLResponse *)response newRequest:(NSURLRequest *)next
    completionHandler:(void (^)(NSURLRequest *))complete {
    complete(0);
    if (probe == session) [self finishTest:0];
}
- (void)URLSession:(NSURLSession *)session didReceiveChallenge:(NSURLAuthenticationChallenge *)challenge
    completionHandler:(void (^)(NSURLSessionAuthChallengeDisposition, NSURLCredential *))complete {
    BOOL trust = session == probe && foreground && [challenge.protectionSpace.authenticationMethod
                                                  isEqualToString:NSURLAuthenticationMethodServerTrust];
    // Preserve system TLS and certificate checks. Never supply credentials.
    complete(trust ? NSURLSessionAuthChallengePerformDefaultHandling
                   : NSURLSessionAuthChallengeCancelAuthenticationChallenge, 0);
}
- (void)URLSession:(NSURLSession *)session task:(NSURLSessionTask *)task
    didReceiveChallenge:(NSURLAuthenticationChallenge *)challenge
    completionHandler:(void (^)(NSURLSessionAuthChallengeDisposition, NSURLCredential *))complete {
    [self URLSession:session didReceiveChallenge:challenge completionHandler:complete];
}
- (void)URLSession:(NSURLSession *)session dataTask:(NSURLSessionDataTask *)task
    didReceiveResponse:(NSURLResponse *)response completionHandler:(void (^)(NSURLSessionResponseDisposition))complete {
    BOOL valid = [response isKindOfClass:NSHTTPURLResponse.class]
        && [response.URL.absoluteString isEqualToString:testURL]
        && ((NSHTTPURLResponse *)response).statusCode == 200
        && response.expectedContentLength <= 1024;
    complete(NSURLSessionResponseCancel);
    if (session == probe) [self finishTest:valid];
}
- (void)URLSession:(NSURLSession *)session task:(NSURLSessionTask *)task didCompleteWithError:(NSError *)error {
    if (session == probe) [self finishTest:0]; // No accepted response headers.
}
- (void)clearMessage {
    [messageExpiry invalidate];
    messageExpiry = 0;
    [messageReset invalidate];
    messageReset = 0;
    messagePreview.text = @"";
    messagePreview.hidden = 1;
    hideHeight.active = 0;
    hideMessage.hidden = 1;
    [sections setTitle:@"Call & text" forSegmentAtIndex:0];
}
- (void)expireMessage:(NSTimer *)timer {
    if (timer == messageExpiry) [self clearMessage];
}
- (void)readMessage {
    if (!foreground || !messagePipe) return;
    // Each atomic write is sender + LF + body + NUL. One read may contain several
    // writes. Bound work per tick and retain only the most recent complete frame.
    unsigned char batch[4096], frame[1024];
    unsigned long count = 0;
    BOOL complete = 0;
    for (int pass = 0; pass < 16; pass++) {
        long n = read(messagePipe.fileDescriptor, batch, sizeof batch);
        if (n < 1) break;
        for (long i = 0; i < n; ++i) {
            if (complete) { count = 0; complete = 0; }
            if (!batch[i]) complete = 1;
            else if (count < sizeof frame) frame[count++] = batch[i];
        }
    }
    if (!complete || count >= sizeof frame) return;
    if (!count) { [self clearMessage]; return; } // A lone NUL clears the current preview.
    NSString *text = [[NSString alloc] initWithBytes:frame length:count encoding:4];
    BOOL separator = 0;
    for (unsigned long i = 0; i < text.length; i++) {
        unsigned short c = [text characterAtIndex:i];
        if (c == '\n') {
            if (separator || i == 0 || i + 1 == text.length) return;
            separator = 1;
        } else if (c < 32 || (c >= 0x7f && c < 0xa0) || (c >= 0x2028 && c <= 0x202e)
                   || (c >= 0x2066 && c <= 0x2069)) return;
    }
    if (!separator) return;
    [self clearMessage];
    messagePreview.text = [@"Message · " stringByAppendingString:text];
    if (sections.selectedSegmentIndex != 0)
        [sections setTitle:@"Call & text •" forSegmentAtIndex:0];
    messagePreview.hidden = 0;
    hideMessage.hidden = 0;
    hideHeight.active = 1;
    messageExpiry = [NSTimer scheduledTimerWithTimeInterval:30 target:self selector:@selector(expireMessage:)
                                                  userInfo:0 repeats:0];
    [NSRunLoop.mainRunLoop addTimer:messageExpiry forMode:NSRunLoopCommonModes];
    // Read host resets promptly during scrolling only while a preview is visible.
    messageReset = [NSTimer scheduledTimerWithTimeInterval:0.25 target:self selector:@selector(checkMessageReset:)
                                                  userInfo:0 repeats:1];
    [NSRunLoop.mainRunLoop addTimer:messageReset forMode:NSRunLoopCommonModes];
}
- (void)checkMessageReset:(NSTimer *)timer {
    if (timer == messageReset) [self readMessage];
}
- (void)refreshConnection:(NSTimer *)timer {
    if (!foreground) return;
    double now = NSDate.timeIntervalSinceReferenceDate;
    if (!timer || now >= nextPresence || now < nextPresence - 18) {
        [@"dev.aios.link/4" writeToFile:document(ready) atomically:1 encoding:4 error:0];
        nextPresence = now + 18;
    }
    [self readMessage];
    if (!status.hidden && NSDate.timeIntervalSinceReferenceDate >= statusUntil) status.hidden = 1;
    if (resultUntil && NSDate.timeIntervalSinceReferenceDate >= resultUntil) [self clearTest];
    NSString *summary = connectionSnapshot() ?: @"Android connection status unavailable.";
    if (![lastSummary isEqualToString:summary]) {
        lastSummary = summary;
        route.text = [[summary componentsSeparatedByString:@"\n"] objectAtIndex:0];
        connection.hidden = route.text.length == summary.length;
        connection.text = connection.hidden ? @"" : [summary substringFromIndex:route.text.length + 1];
    }
}
- (void)becomeActive {
    if (foreground) return;
    foreground = 1;
    unlink(document(ready).fileSystemRepresentation);
    int fd = createPipe(messages);
    if (fd >= 0) messagePipe = [[NSFileHandle alloc] initWithFileDescriptor:fd closeOnDealloc:1];
    [self refreshConnection:0];
    if (!connectionTimer) {
        connectionTimer = [NSTimer scheduledTimerWithTimeInterval:3 target:self
                     selector:@selector(refreshConnection:) userInfo:0 repeats:1];
        connectionTimer.tolerance = 0.5;
    }
    [self startLive:0];
}
- (void)goInactive {
    if (!foreground) return;
    foreground = 0;
    unlink(document(ready).fileSystemRepresentation);
    [self closeFolder];
    [self clearMessage];
    [messagePipe closeFile];
    messagePipe = 0;
    unlink(document(messages).fileSystemRepresentation);
    [self clearTest];
    [connectionTimer invalidate];
    connectionTimer = 0;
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
    status.hidden = 0;
    statusUntil = NSDate.timeIntervalSinceReferenceDate + 9;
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
- (BOOL)saveRequest:(NSString *)action target:(NSString *)target body:(NSString *)body {
    NSDictionary *request = @{@"id":NSUUID.UUID.UUIDString, @"action":action,
                              @"target":target ?: @"", @"body":body ?: @""};
    NSData *data = [NSJSONSerialization dataWithJSONObject:request options:0 error:0];
    if (!data || data.length > 16384) { [self show:@"Shorten the message and try again."]; return 0; }
    if ([data writeToFile:document(@"AIOS-request.json") atomically:1]) return 1;
    [self show:@"Could not save this request. Check storage."];
    return 0;
}
- (void)request:(NSString *)action target:(NSString *)target body:(NSString *)body {
    if ([self saveRequest:action target:target body:body])
        [self show:@"Request ready. Choose how to continue in Android."];
}
- (void)files { [self request:@"files" target:@"" body:@""]; }
- (void)closeFolder {
    [listingTimer invalidate];
    listingTimer = 0;
    unlink(document(listing).fileSystemRepresentation);
    for (unsigned long i = 0; i < 12; i++) itemIDs[i] = 0;
    [browser removeFromSuperview];
    browser = 0;
    scroll.hidden = 0;
}
- (UIStackView *)folderPage:(NSString *)title {
    [self closeFolder];
    scroll.hidden = 1;
    browser = [UIScrollView new];
    UIStackView *column = [self contentFor:browser];
    UIButton *back = [self control:@"Back to Link" symbol:@"chevron.backward" action:@selector(closeFolder)];
    [column addArrangedSubview:back];
    [back.heightAnchor constraintGreaterThanOrEqualToConstant:48].active = 1;
    UILabel *folderTitle = [UILabel new];
    folderTitle.numberOfLines = 0;
    folderTitle.font = [UIFont preferredFontForTextStyle:UIFontTextStyleHeadline];
    folderTitle.adjustsFontForContentSizeCategory = 1;
    folderTitle.accessibilityTraits |= UIAccessibilityTraitHeader;
    folderTitle.text = title;
    [column addArrangedSubview:folderTitle];
    return column;
}
- (void)loadFolder:(NSString *)token copyFile:(BOOL)copy {
    if (!foreground || listingTimer) return;
    [self.view endEditing:1];
    awaitingCopy = copy;
    [self folderPage:copy ? @"Confirm on Android, then wait for the copy to finish."
                          : @"Reading the paired folder…"];
    if (![self saveRequest:@"browse" target:token body:@""]) { [self closeFolder]; return; }
    // File requests include a separate Android consent prompt and may take longer than a directory read.
    attemptsLeft = copy ? 90 : 40;
    listingTimer = [NSTimer scheduledTimerWithTimeInterval:copy ? 1 : 0.25 target:self selector:@selector(receiveListing:)
                                                 userInfo:0 repeats:1];
}
- (void)rootFolder { [self loadFolder:@"" copyFile:0]; }
- (void)selectItem:(UIButton *)button {
    long i = button.tag - 1;
    if (browser && [button isDescendantOfView:browser] && i >= 0 && i < 12 && itemIDs[i])
        [self loadFolder:itemIDs[i] copyFile:fileItems[i]];
}
- (void)receiveListing:(NSTimer *)timer {
    if (timer != listingTimer || !foreground) return;
    NSString *path = document(listing);
    NSDictionary *file = [NSFileManager.defaultManager attributesOfItemAtPath:path error:0];
    if (!file) {
        if (--attemptsLeft == 0)
            [self folderPage:awaitingCopy ? @"Copy not confirmed. Check Files → On My iPhone → AIOS."
                                          : @"No reply. Check the folder pairing in AIOS and retry."];
        return;
    }
    int fd = [[file fileType] isEqualToString:NSFileTypeRegular]
        ? open(path.fileSystemRepresentation, O_RDONLY | O_NONBLOCK | O_NOFOLLOW | O_CLOEXEC) : -1;
    unsigned char bytes[8193];
    long n = fd < 0 ? -1 : read(fd, bytes, sizeof bytes);
    if (fd >= 0) close(fd);
    unlink(path.fileSystemRepresentation); // Keep the displayed page in memory only.
    NSString *data = n > 0 && (unsigned long)n < sizeof bytes
        ? [[NSString alloc] initWithBytes:bytes length:n encoding:4] : 0;
    NSArray *lines = [data componentsSeparatedByString:@"\n"];
    unsigned long count = lines.count;
    if (count && [[lines objectAtIndex:count - 1] isEqualToString:@""]) count--;
    if (!validListing(lines, count)) { [self folderPage:@"Could not read this folder. Try again."]; return; }
    UIStackView *column = [self folderPage:[lines objectAtIndex:0]];
    for (unsigned long i = 1; i < count; i++) {
        NSString *line = [lines objectAtIndex:i];
        BOOL folder = [line characterAtIndex:0] == 'd';
        itemIDs[i - 1] = [[line substringFromIndex:2] substringToIndex:32];
        fileItems[i - 1] = !folder;
        UIButton *entry = [self control:[line substringFromIndex:35] symbol:folder ? @"folder" : @"doc"
                                  action:@selector(selectItem:)];
        entry.tag = i;
        entry.accessibilityHint = folder ? @"Browse folder" : @"Copy to the AIOS folder in Files";
        [column addArrangedSubview:entry];
        [entry.heightAnchor constraintGreaterThanOrEqualToConstant:48].active = 1;
    }
}
- (BOOL)hasNumber {
    NSString *s = [number.text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
    unsigned long start = s.length && [s characterAtIndex:0] == '+' ? 1 : 0;
    int digits = 0, group = -1, split = -1;
    BOOL closed = 0, valid = s.length > start && s.length - start <= 32;
    for (unsigned long i = start; valid && i < s.length; i++) {
        unsigned short c = [s characterAtIndex:i];
        if (c >= '0' && c <= '9') {
            if (start && !digits && c == '0') valid = 0;
            digits++;
        } else if (i + 1 == s.length || (i == start && c != '(')) valid = 0;
        else if (c == '(' && !closed && group < 0) group = digits;
        else if (c == ')' && group >= 0 && digits > group) { group = -1; closed = 1; }
        else if (c == '-') valid = [s characterAtIndex:i - 1] != '-';
        else if (c == ' ') { if (digits >= 7 && split < 0) split = digits; }
        else valid = 0;
    }
    if (valid && group < 0 && digits >= 7 && digits <= 15 && (split < 0 || digits - split < 7)) {
        number.text = s;
        return 1;
    }
    [self show:@"Check the number. Use 7 to 15 digits and include + for international calls."];
    return 0;
}
- (BOOL)hasNote {
    if ([note.text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet].length) return 1;
    [self show:@"Type or paste some text first."]; return 0;
}
- (void)dial { if ([self hasNumber]) [self request:@"dial" target:number.text body:@""]; }
- (void)callSIM { if ([self hasNumber]) [self request:@"call" target:number.text body:@""]; }
- (void)sms { if ([self hasNumber]) [self request:@"sms" target:number.text body:note.text]; }
- (void)share { if ([self hasNote]) [self request:@"share" target:@"" body:note.text]; }
- (void)copyNote { if ([self hasNote]) [self request:@"clipboard" target:@"" body:note.text]; }
- (void)faceTime {
    NSString *text = [note.text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
    // Match Android's v1 invitation format exactly. '+' is literal in the fragment.
    NSString *base = @"https://facetime.apple.com/join#";
    NSString *alternate = @"https://facetime.apple.com/join/#";
    NSString *fragment = 0;
    if (text.length <= 128) {
        if ([text.lowercaseString hasPrefix:base]) fragment = [text substringFromIndex:base.length];
        else if ([text.lowercaseString hasPrefix:alternate]) fragment = [text substringFromIndex:alternate.length];
    }
    BOOL valid = fragment.length == 6 + 22 + 3 + 43 && [fragment hasPrefix:@"v=1&p="]
        && [[fragment substringFromIndex:28] hasPrefix:@"&k="];
    for (unsigned long i = 6; valid && i < fragment.length; i++) {
        if (i >= 28 && i < 31) continue;
        unsigned short c = [fragment characterAtIndex:i];
        valid = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
            || c == '+' || c == '/' || c == '_' || c == '-';
    }
    if (valid) [self request:@"web" target:[base stringByAppendingString:fragment] body:@""];
    else [self show:@"Paste the complete FaceTime invitation into the message field."];
}
- (void)web {
    NSString *text = [note.text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
    NSURLComponents *parts = [NSURLComponents componentsWithString:text];
    if ([parts.host.lowercaseString isEqualToString:@"facetime.apple.com"]) { [self faceTime]; return; }
    if ([text hasPrefix:@"https://"] && [parts.host containsString:@"."] && !parts.user &&
        !parts.password && !parts.port && ![text containsString:@" "] && text.length <= 4096)
        [self request:@"web" target:text body:@""];
    else [self show:@"Paste an HTTPS link into the message field."];
}
- (void)apps { [self request:@"apps" target:@"" body:@""]; }
- (void)wifi { [self request:@"wifi" target:@"" body:@""]; }
- (void)mobile { [self request:@"mobile" target:@"" body:@""]; }
- (void)bluetooth { [self request:@"bluetooth" target:@"" body:@""]; }
- (void)accessoryBattery { [self request:@"battery" target:@"" body:@""]; }
- (void)audio { [self request:@"audio" target:@"" body:@""]; }
- (void)openShortcut:(NSURL *)url {
    // The four connection shortcuts only open Android controls. Never pass a device,
    // network name or switch state from an external URL.
    NSString *shortcut = url.absoluteString;
    if ([shortcut isEqualToString:@"aioslink://wifi"]) { [self wifi]; return; }
    if ([shortcut isEqualToString:@"aioslink://mobile"]) { [self mobile]; return; }
    if ([shortcut isEqualToString:@"aioslink://bluetooth"]) { [self bluetooth]; return; }
    if ([shortcut isEqualToString:@"aioslink://audio"]) { [self audio]; return; }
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
