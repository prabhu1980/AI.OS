"""Default-route and physical Wi-Fi updates for the pinned Android runtime."""


def network_overlay(change, java):
    # Keep the kernel ABI. Android owns the route, including mobile data and VPN.
    change('NetworkLink', '    private Network active;', '''    private Network active;
    private static final android.os.Handler retry =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private static int retries;
    private static File desired;''')
    src = (java/'NetworkLink.java').read_text(encoding='utf-8')
    sub = src[src.index('        ConnectivityManager cm ='):src.index('    @Override public void onLinkPropertiesChanged')]
    change('NetworkLink', sub, '''        Context app = context.getApplicationContext();
        ConnectivityManager cm = app.getSystemService(ConnectivityManager.class);
        desired = home;
        if (current != null && current.file.getParentFile().equals(home)) return;
        if (current != null && cm != null) {
            try { cm.unregisterNetworkCallback(current); } catch (RuntimeException ignored) {}
        }
        NetworkLink next = new NetworkLink(home);
        current = next;
        try {
            if (cm == null) throw new IllegalStateException();
            next.active = cm.getActiveNetwork();
            next.write(next.active == null ? null : cm.getLinkProperties(next.active));
            cm.registerDefaultNetworkCallback(next);
            retries = 0;
        } catch (RuntimeException e) {
            current = null;
            next.write(null);
            if (++retries <= 3) retry.postDelayed(() -> {
                synchronized (NetworkLink.class) {
                    if (current == null && home.equals(desired)) start(app, home);
                }
            }, 1500L * retries);
        }
    }

    @Override public void onAvailable(Network network) {
        synchronized (NetworkLink.class) {
            if (current != this || network.equals(active)) return;
            active = network;
            // Drop the previous route and plaintext resolver immediately.
            // API 26+ follows with the new network's LinkProperties.
            write(null);
        }
    }

''')
    change('NetworkLink','''            if (current != this) return;
            active = network;
            write(properties);''','''            if (current != this || !network.equals(active)) return;
            if (privateDnsActive(properties)) writeDns(null);
            write(properties);''')
    change('NetworkLink','''            writeDns(null);
            Log.w''','''            writeDns(null);
            WifiLink.refresh();
            Log.w''')
    # Do not re-query network state inside callbacks. Drop responses from prior
    # subscriptions. A local-only Wi-Fi association can coexist with cellular.
    change('WifiLink','createNetworkCallback(cm);','createNetworkCallback(gen);')
    change('WifiLink','createNetworkCallback(ConnectivityManager cm)', 'createNetworkCallback(int gen)')
    for call in ('onWifiAvailable','onWifiCapabilitiesChanged','onWifiLinkPropertiesChanged'):
        change('WifiLink',call+'(cm, network',call+'(gen, network',2)
    change('WifiLink','onWifiLost(network);','onWifiLost(gen, network);',2)
    src = (java/'WifiLink.java').read_text(encoding='utf-8')
    sub = src[src.index('    private void onWifiAvailable('):src.index('    private NetEntry selectActiveWifiLocked')]
    change('WifiLink',sub,'''    private void onWifiAvailable(int gen, Network network) {
        synchronized (lock) {
            if (started && gen == sessionGen) wifiNetworks.putIfAbsent(network, new NetEntry());
        }
    }

    private void onWifiCapabilitiesChanged(int gen, Network network, NetworkCapabilities caps) {
        synchronized (lock) {
            if (!started || gen != sessionGen) return;
            NetEntry entry = wifiNetworks.get(network);
            if (entry == null) return;
            entry.caps = caps;
        }
        publish();
    }

    private void onWifiLinkPropertiesChanged(int gen, Network network, LinkProperties props) {
        synchronized (lock) {
            if (!started || gen != sessionGen) return;
            NetEntry entry = wifiNetworks.get(network);
            if (entry == null) return;
            entry.props = props;
        }
        publish();
    }

    private void onWifiLost(int gen, Network network) {
        synchronized (lock) {
            if (!started || gen != sessionGen || wifiNetworks.remove(network) == null) return;
        }
        publish();
    }

''')
    change('WifiLink','wifiNetworks.put(cur, e);','wifiNetworks.putIfAbsent(cur, e);')
    change('WifiLink','private void publish() {','private synchronized void publish() {')
    # RADIO identity is redacted by design. No location or Wi-Fi scan permission.
    change('WifiLink','ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO','0')
