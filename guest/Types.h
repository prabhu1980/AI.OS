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
@end
@interface NSString : NSObject
@property(readonly) U length;
@property(readonly) const char *fileSystemRepresentation;
@property(readonly) NSString *lowercaseString;
- (instancetype)initWithBytes:(const void*)bytes length:(U)length encoding:(U)encoding;
- (id)dataUsingEncoding:(U)encoding;
- (BOOL)writeToFile:(NSString*)path atomically:(BOOL)atomic encoding:(U)encoding error:(id*)error;
- (NSString*)stringByAppendingString:(NSString*)text;
- (BOOL)isEqualToString:(NSString*)text;
- (unsigned short)characterAtIndex:(U)index;
- (NSString*)stringByTrimmingCharactersInSet:(id)set;
- (BOOL)containsString:(NSString*)string;
- (NSString*)stringByAppendingPathComponent:(NSString*)part;
+ (instancetype)stringWithContentsOfFile:(NSString*)file encoding:(U)encoding error:(id*)error;
- (BOOL)hasPrefix:(NSString*)prefix;
@end
@interface NSArray : NSObject
@property(readonly) U count;
- (id)objectAtIndex:(U)index;
@end
@interface NSSet<ObjectType> : NSObject
@property(readonly) U count;
@property(readonly) ObjectType anyObject;
@end
@interface NSURL : NSObject
@property(readonly) NSString *absoluteString;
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
@interface NSFileManager : NSObject
+ (instancetype)defaultManager;
- (BOOL)moveItemAtPath:(NSString *)source toPath:(NSString *)target error:(id*)error;
- (BOOL)fileExistsAtPath:(NSString*)path;
- (BOOL)removeItemAtPath:(NSString*)path error:(id*)error;
@end
@interface NSDictionary : NSObject
+ (instancetype)dictionaryWithObjects:(const id[])objects forKeys:(const id[])keys count:(U)count;
@end
@interface NSUUID : NSObject
+ (instancetype)UUID;
@property(readonly) NSString *UUIDString;
@end
@interface NSData : NSObject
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
extern NSString *const UIFontTextStyleBody, *const UIFontTextStyleHeadline, *const UIFontTextStyleTitle1;
extern const unsigned int UIAccessibilityAnnouncementNotification;
extern void UIAccessibilityPostNotification(unsigned int notification, id argument);
@interface UIFont : NSObject
+ (instancetype)preferredFontForTextStyle:(NSString*)style;
@end
@interface UIColor : NSObject
+ (instancetype)systemGroupedBackgroundColor;
+ (instancetype)secondarySystemGroupedBackgroundColor;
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
@property(strong) UIColor *backgroundColor;
@property(copy) NSString *accessibilityLabel;
@property(readonly) NSLayoutAnchor *topAnchor, *bottomAnchor, *leadingAnchor, *trailingAnchor, *widthAnchor, *heightAnchor;
@property(readonly) UILayoutGuide *keyboardLayoutGuide, *safeAreaLayoutGuide;
@property BOOL translatesAutoresizingMaskIntoConstraints;
- (CGRect)convertRect:(CGRect)rect toView:(UIView*)view;
- (void)addSubview:(UIView*)v;
- (BOOL)endEditing:(BOOL)force;
@end
@interface UIStackView : UIView
@property long axis;
@property double spacing;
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
@interface UILabel : UIView
@property(copy) NSString *text;
@property(strong) UIFont *font;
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
@interface UIButton : UIView
@property(readonly) UILabel *titleLabel;
+ (instancetype)buttonWithType:(U)type;
- (void)setTitle:(NSString*)title forState:(U)state;
- (void)addTarget:(id)target action:(SEL)action forControlEvents:(U)events;
@end
@interface UIViewController : NSObject
- (void)viewDidLoad;
- (void)viewDidLayoutSubviews;
@property(readonly) UIView *view;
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
