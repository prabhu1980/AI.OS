// SPDX-License-Identifier: GPL-3.0-or-later
// Minimal ABI declarations for building the ARM64 guest without an SDK.
typedef _Bool BOOL;
typedef unsigned long U;
typedef struct CGPoint { double x,y; } CGPoint;
typedef struct CGSize { double width,height; } CGSize;
typedef struct CGRect { CGPoint origin; CGSize size; } CGRect;
typedef struct UIEdgeInsets { double top,left,bottom,right; } UIEdgeInsets;
__attribute__((objc_root_class)) @interface NSObject
+ (instancetype)new;
+ (instancetype)alloc;
+ (Class)class;
- (BOOL)isKindOfClass:(Class)kind;
@end
@class NSArray;
@interface NSString : NSObject
@property(readonly) U length;
@property(readonly) const char *fileSystemRepresentation;
@property(readonly) NSString *lowercaseString;
- (instancetype)initWithBytes:(const void*)bytes length:(U)length encoding:(U)encoding;
- (id)dataUsingEncoding:(U)encoding;
- (BOOL)writeToFile:(NSString*)path atomically:(BOOL)atomic encoding:(U)encoding error:(id*)error;
- (NSString*)stringByAppendingString:(NSString*)text;
- (NSString*)stringByReplacingOccurrencesOfString:(NSString*)from withString:(NSString*)to;
- (NSString*)substringFromIndex:(U)index;
- (NSString*)substringToIndex:(U)index;
- (NSArray*)componentsSeparatedByString:(NSString*)separator;
- (BOOL)isEqualToString:(NSString*)text;
- (unsigned short)characterAtIndex:(U)index;
- (NSString*)stringByTrimmingCharactersInSet:(id)set;
- (BOOL)containsString:(NSString*)string;
- (NSString*)stringByAppendingPathComponent:(NSString*)part;
+ (instancetype)stringWithContentsOfFile:(NSString*)file encoding:(U)encoding error:(id*)error;
- (BOOL)hasPrefix:(NSString*)prefix;
@end
@interface NSArray : NSObject
+ (instancetype)arrayWithObjects:(const id[])items count:(U)count;
@property(readonly) U count;
- (id)objectAtIndex:(U)index;
@end
@interface NSSet<ObjectType> : NSObject
@property(readonly) U count;
@property(readonly) ObjectType anyObject;
@end
@interface NSURL : NSObject
+ (instancetype)URLWithString:(NSString *)string;
@property(readonly) NSString *absoluteString;
@end
@class NSError, NSURLCredential;
typedef long NSURLSessionResponseDisposition;
typedef long NSURLSessionAuthChallengeDisposition;
enum { NSURLRequestReloadIgnoringLocalCacheData = 1, NSURLSessionResponseCancel = 0,
       NSURLSessionAuthChallengePerformDefaultHandling = 1, NSURLSessionAuthChallengeCancelAuthenticationChallenge = 2 };
extern NSString *const NSURLAuthenticationMethodServerTrust;
@interface NSURLProtectionSpace : NSObject
@property(readonly) NSString *authenticationMethod;
@end
@interface NSURLAuthenticationChallenge : NSObject
@property(readonly) NSURLProtectionSpace *protectionSpace;
@end
@interface NSURLRequest : NSObject
@end
@interface NSMutableURLRequest : NSURLRequest
+ (instancetype)requestWithURL:(NSURL *)url cachePolicy:(U)policy timeoutInterval:(double)seconds;
@property(copy) NSString *HTTPMethod;
- (void)setValue:(NSString *)value forHTTPHeaderField:(NSString *)field;
@end
@interface NSURLResponse : NSObject
@property(readonly) NSURL *URL;
@property(readonly) long long expectedContentLength;
@end
@interface NSHTTPURLResponse : NSURLResponse
@property(readonly) long statusCode;
@end
@interface NSOperationQueue : NSObject
+ (instancetype)mainQueue;
@end
@interface NSURLSessionConfiguration : NSObject
+ (instancetype)ephemeralSessionConfiguration;
@property BOOL HTTPShouldSetCookies, waitsForConnectivity;
@property(strong) id HTTPCookieStorage, URLCache, URLCredentialStorage;
@property double timeoutIntervalForRequest, timeoutIntervalForResource;
@end
@interface NSURLSessionTask : NSObject
- (void)resume;
@end
@interface NSURLSessionDataTask : NSURLSessionTask
@end
@protocol NSURLSessionDataDelegate @end
@interface NSURLSession : NSObject
+ (instancetype)sessionWithConfiguration:(NSURLSessionConfiguration *)config delegate:(id)delegate
                          delegateQueue:(NSOperationQueue *)queue;
- (NSURLSessionDataTask *)dataTaskWithRequest:(NSURLRequest *)request;
- (void)invalidateAndCancel;
@end
@interface NSURLQueryItem : NSObject
@property(readonly) NSString *name, *value;
@end
@interface NSCharacterSet : NSObject
+ (instancetype)whitespaceAndNewlineCharacterSet;
@end
@interface NSURLComponents : NSObject
+ (instancetype)componentsWithString:(NSString *)string;
@property(readonly) NSString *host, *user, *password;
@property(readonly) NSString *scheme, *path, *fragment;
@property(readonly) NSArray *queryItems;
@property(readonly) id port;
@end
extern NSString *NSHomeDirectory(void);
@class NSDictionary, NSDate;
extern NSString *const NSFileTypeRegular;
@interface NSFileManager : NSObject
+ (instancetype)defaultManager;
- (NSDictionary*)attributesOfItemAtPath:(NSString*)path error:(id*)error;
- (BOOL)moveItemAtPath:(NSString *)source toPath:(NSString *)target error:(id*)error;
- (BOOL)fileExistsAtPath:(NSString*)path;
- (BOOL)removeItemAtPath:(NSString*)path error:(id*)error;
@end
@interface NSDictionary : NSObject
+ (instancetype)dictionaryWithObjects:(const id[])objects forKeys:(const id[])keys count:(U)count;
- (NSString*)fileType;
- (NSDate*)fileModificationDate;
@end
@interface NSUUID : NSObject
+ (instancetype)UUID;
@property(readonly) NSString *UUIDString;
@end
@interface NSData : NSObject
+ (instancetype)dataWithBytes:(const void *)bytes length:(U)length;
@property(readonly) U length;
- (void)getBytes:(void*)buffer length:(U)length;
- (BOOL)writeToFile:(NSString*)file atomically:(BOOL)atomic;
@end
@interface NSUserDefaults : NSObject
+ (instancetype)standardUserDefaults;
- (BOOL)boolForKey:(NSString*)key;
- (void)setBool:(BOOL)value forKey:(NSString*)key;
@end
@interface NSDate : NSObject
+ (double)timeIntervalSinceReferenceDate;
- (double)timeIntervalSinceNow;
@end
@interface NSTimer : NSObject
+ (instancetype)scheduledTimerWithTimeInterval:(double)interval target:(id)target selector:(SEL)selector
                                     userInfo:(id)info repeats:(BOOL)repeats;
@property double tolerance;
- (void)invalidate;
@end
extern NSString *const NSRunLoopCommonModes;
@interface NSRunLoop : NSObject
+ (instancetype)mainRunLoop;
- (void)addTimer:(NSTimer*)timer forMode:(NSString*)mode;
@end
@interface NSNotification : NSObject
@property(readonly) id object;
@end
@interface NSNotificationCenter : NSObject
+ (instancetype)defaultCenter;
- (void)addObserver:(id)observer selector:(SEL)selector name:(NSString*)name object:(id)sender;
- (void)removeObserver:(id)observer name:(NSString*)name object:(id)sender;
@end
extern NSString *const NSFileHandleDataAvailableNotification;
@interface NSFileHandle : NSObject
- (instancetype)initWithFileDescriptor:(int)descriptor closeOnDealloc:(BOOL)close;
- (void)waitForDataInBackgroundAndNotify;
- (void)closeFile;
@property(readonly) int fileDescriptor;
@end
extern NSString *const UIPasteboardChangedNotification;
@interface UIPasteboard : NSObject
+ (instancetype)generalPasteboard;
@property(readonly) long changeCount;
@property(readonly) BOOL hasStrings;
@property(copy) NSString *string;
@end
@interface NSJSONSerialization : NSObject
+ (NSData*)dataWithJSONObject:(id)obj options:(U)options error:(id*)error;
@end
extern NSString *const UIFontTextStyleBody, *const UIFontTextStyleHeadline, *const UIFontTextStyleTitle1, *const UIFontTextStyleFootnote;
extern const unsigned long long UIAccessibilityTraitHeader;
extern const unsigned int UIAccessibilityAnnouncementNotification;
extern void UIAccessibilityPostNotification(unsigned int notification, id argument);
@interface UIFont : NSObject
+ (instancetype)preferredFontForTextStyle:(NSString*)style;
@property(readonly) double pointSize;
@property(readonly) double capHeight;
@end
@interface UIColor : NSObject
+ (instancetype)systemGroupedBackgroundColor;
+ (instancetype)secondarySystemGroupedBackgroundColor;
+ (instancetype)secondaryLabelColor;
@end
@interface NSLayoutConstraint : NSObject
@property BOOL active;
@end
@interface NSLayoutAnchor : NSObject
- (NSLayoutConstraint*)constraintEqualToAnchor:(NSLayoutAnchor*)anchor;
- (NSLayoutConstraint*)constraintEqualToAnchor:(NSLayoutAnchor*)anchor constant:(double)offset;
- (NSLayoutConstraint*)constraintEqualToConstant:(double)size;
- (NSLayoutConstraint*)constraintGreaterThanOrEqualToConstant:(double)size;
@end
@interface UILayoutGuide : NSObject
@property(readonly) NSLayoutAnchor *topAnchor, *bottomAnchor, *leadingAnchor, *trailingAnchor, *widthAnchor;
@end
@interface UIResponder : NSObject
@property(readonly,getter=isFirstResponder) BOOL firstResponder;
@end
@interface UIView : UIResponder
- (instancetype)initWithFrame:(CGRect)frame;
@property CGRect frame;
@property(readonly) CGRect bounds;
@property U autoresizingMask;
@property long tag;
@property(strong) UIColor *backgroundColor;
@property(copy) NSString *accessibilityLabel;
@property(copy) NSString *accessibilityHint;
@property unsigned long long accessibilityTraits;
@property(getter=isHidden) BOOL hidden;
@property(readonly) NSLayoutAnchor *topAnchor, *bottomAnchor, *leadingAnchor, *trailingAnchor, *widthAnchor, *heightAnchor;
@property(readonly) UILayoutGuide *keyboardLayoutGuide, *safeAreaLayoutGuide;
@property BOOL translatesAutoresizingMaskIntoConstraints;
- (CGRect)convertRect:(CGRect)rect toView:(UIView*)view;
- (void)addSubview:(UIView*)v;
- (BOOL)isDescendantOfView:(UIView*)ancestor;
- (void)removeFromSuperview;
- (BOOL)endEditing:(BOOL)force;
@end
@interface UIStackView : UIView
@property long axis, distribution;
@property double spacing;
@property(readonly) NSArray *arrangedSubviews;
- (void)addArrangedSubview:(UIView*)view;
- (void)setCustomSpacing:(double)space afterView:(UIView*)view;
@end
@interface UIScrollView : UIView
@property CGSize contentSize;
@property U keyboardDismissMode;
@property(readonly) UIEdgeInsets adjustedContentInset;
@property(readonly) UILayoutGuide *contentLayoutGuide, *frameLayoutGuide;
- (void)scrollRectToVisible:(CGRect)rect animated:(BOOL)animated;
- (void)setContentOffset:(CGPoint)offset animated:(BOOL)animated;
@end
extern NSString *const UIContentSizeCategoryDidChangeNotification;
@class UIImage;
@interface NSTextAttachment : NSObject
@property(strong) UIImage *image;
@property CGRect bounds;
@end
@interface NSAttributedString : NSObject
- (instancetype)initWithString:(NSString *)string;
+ (instancetype)attributedStringWithAttachment:(NSTextAttachment *)attachment;
@end
@interface NSMutableAttributedString : NSAttributedString
- (void)appendAttributedString:(NSAttributedString *)text;
@end
@interface UILabel : UIView
@property(copy) NSString *text;
@property(copy) NSAttributedString *attributedText;
@property(strong) UIFont *font;
@property(strong) UIColor *textColor;
@property long textAlignment;
@property long numberOfLines;
@property BOOL adjustsFontForContentSizeCategory;
@end
@interface UITextView : UIScrollView
@property(copy) NSString *text;
@property(strong) UIFont *font;
@property(strong) UIView *inputAccessoryView;
@property BOOL adjustsFontForContentSizeCategory;
@end
@interface UITextField : UIView
@property(copy) NSString *text, *placeholder;
@property U borderStyle, keyboardType;
@property(strong) UIFont *font;
@property(strong) UIView *inputAccessoryView;
@property BOOL adjustsFontForContentSizeCategory;
@end
@interface UIImage : NSObject
+ (instancetype)systemImageNamed:(NSString*)name;
+ (instancetype)imageWithData:(NSData *)data;
@end
@interface UIButtonConfiguration : NSObject
+ (instancetype)tintedButtonConfiguration;
+ (instancetype)filledButtonConfiguration;
@property(copy) NSString *title;
@property(strong) UIImage *image;
@property double imagePadding;
@property long titleLineBreakMode;
@end
@interface UIButton : UIView
@property(readonly) UILabel *titleLabel;
@property(copy) UIButtonConfiguration *configuration;
@property(getter=isEnabled) BOOL enabled;
+ (instancetype)buttonWithType:(U)type;
- (void)setTitle:(NSString*)title forState:(U)state;
- (void)addTarget:(id)target action:(SEL)action forControlEvents:(U)events;
@end
@interface UISegmentedControl : UIView
- (instancetype)initWithItems:(NSArray*)items;
@property long selectedSegmentIndex;
- (void)setTitle:(NSString*)title forSegmentAtIndex:(U)index;
- (void)addTarget:(id)target action:(SEL)action forControlEvents:(U)events;
@end
@interface UIViewController : NSObject
- (void)viewDidLoad;
- (void)viewDidLayoutSubviews;
@property(readonly) UIView *view;
@property(readonly) UIViewController *presentedViewController;
- (void)presentViewController:(UIViewController*)controller animated:(BOOL)animated completion:(void (^)(void))completion;
@end
@interface NSPredicate : NSObject
+ (instancetype)predicateWithValue:(BOOL)value;
+ (instancetype)predicateWithFormat:(NSString*)format, ...;
@end
extern NSString *const CNContactPhoneNumbersKey;
@protocol CNContactPickerDelegate @end
@interface CNContactPickerViewController : UIViewController
@property(weak) id<CNContactPickerDelegate> delegate;
@property(copy) NSArray *displayedPropertyKeys;
@property(copy) NSPredicate *predicateForSelectionOfContact, *predicateForSelectionOfProperty;
@end
@interface CNContactProperty : NSObject
@property(readonly) NSString *key;
@property(readonly) id value;
@end
@interface CNPhoneNumber : NSObject
@property(readonly) NSString *stringValue;
@end
@class UIWindowScene, UIScene, UISceneSession, UISceneConnectionOptions;
@interface UIOpenURLContext : NSObject
@property(readonly) NSURL *URL;
@end
@interface UISceneConnectionOptions : NSObject
@property(readonly) NSSet<UIOpenURLContext *> *URLContexts;
@end
@interface UIWindow : UIView
- (instancetype)initWithWindowScene:(UIWindowScene*)scene;
@property(strong) UIViewController *rootViewController;
- (void)makeKeyAndVisible;
@end
@protocol UIApplicationDelegate @end
@protocol UIWindowSceneDelegate @end
@class UIApplication;
extern int UIApplicationMain(int,char**,NSString*,NSString*);
