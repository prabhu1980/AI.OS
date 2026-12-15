# SPDX-License-Identifier: GPL-3.0-or-later
"""Connect the AIOS quick menu to the upstream iPhone's consumer HID channel."""


def apply(app):
    java = app / 'src/dev/aios/mobile'
    main, link = (java / name for name in ('MainActivity.java', 'PanelLink.java'))
    activity = main.read_text(encoding='utf-8')
    panel = link.read_text(encoding='utf-8')

    def replace(text, old, new):
        if text.count(old) != 1:
            raise ValueError('Unexpected AIOS side button hook ' + old)
        return text.replace(old, new)

    activity = replace(activity, 'private GuestQuickActions quickActions;', '''private GuestQuickActions quickActions;
    private final SideButton sideButton = new SideButton(this);

    void holdSideButton(Runnable dismiss) { sideButton.request(link, dismiss); }

    boolean sideButtonReady() {
        return resumed && !isFinishing() && !isDestroyed() && !isInPictureInPictureMode()
                && Device.current(this) == Device.PHONE && panel != null && panel.showsIos()
                && !volUpHeld && !volDownHeld && !iosVolUp && !iosVolDown && !chord;
    }''')
    # Unwind the power press before a volume event can become a second button.
    for marker in ('private void volumeKey(boolean up, boolean down) {',
                   'protected void onPause() {', 'protected void onStop() {',
                   'protected void onDestroy() {'):
        activity = replace(activity, marker, marker + '\n        sideButton.cancel();')
    for marker, action in (
            ('super.onWindowFocusChanged(hasFocus);', 'sideButton.focus(hasFocus);'),
            ('super.onPictureInPictureModeChanged(small, config);', 'if (small) sideButton.cancel();')):
        activity = replace(activity, marker, marker + '\n        ' + action)

    # A PanelLink can reconnect without being replaced. Bind the pair to one socket.
    marker = '    void key(int usage, boolean down) {'
    panel = replace(panel, marker, '''    synchronized SideButtonState.Key sideButtonKey() {
        final Socket target = socket;
        if (target == null || !running) return null;
        return down -> {
            synchronized (PanelLink.this) {
                if (!running || socket != target) return false;
                key(USAGE_POWER, down);
                return true;
            }
        };
    }

''' + marker)
    main.write_text(activity, encoding='utf-8', newline='\n')
    link.write_text(panel, encoding='utf-8', newline='\n')
