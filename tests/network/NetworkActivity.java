// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.telephony.TelephonyManager;
import android.widget.TextView;

import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import javax.net.ssl.HttpsURLConnection;

/** A real Android callback subscription. Only the guest end of the Wi-Fi socket is simulated. */
public final class NetworkActivity extends Activity {
    private ConnectivityManager connectivity;
    private WifiManager wifi;
    private TelephonyManager cellular;
    private TextView status;
    private Path home;
    private LocalSocket bound;
    private LocalServerSocket server;
    private volatile byte[] wifiHeader;
    private volatile boolean stopped;
    private long routesAt = -1, dnsAt = -1;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        status = new TextView(this);
        status.setPadding(28, 100, 28, 28);
        status.setTextSize(18);
        setContentView(status);
        home = getFilesDir().toPath();
        connectivity = getSystemService(ConnectivityManager.class);
        wifi = getApplicationContext().getSystemService(WifiManager.class);
        cellular = getSystemService(TelephonyManager.class);
        new Thread(this::exercise, "network-test").start();
    }

    private void exercise() {
        try {
            bound = new LocalSocket();
            bound.bind(new LocalSocketAddress(WifiLink.socketPath(this).getAbsolutePath(),
                    LocalSocketAddress.Namespace.FILESYSTEM));
            server = new LocalServerSocket(bound.getFileDescriptor());
            new Thread(this::readWifi, "guest-socket").start();
            WifiLink.start(this);
            NetworkLink.start(this, getFilesDir());
            report("READY " + wifi.isWifiEnabled() + " " + cellular.isDataEnabled());
            stage("wifi", NetworkCapabilities.TRANSPORT_WIFI);
            stage("cell", NetworkCapabilities.TRANSPORT_CELLULAR);
            stage("wifi-return", NetworkCapabilities.TRANSPORT_WIFI);
            stage("offline", -1);
            stage("recovered", NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Exception error) {
            report("FAIL setup-" + error.getClass().getSimpleName());
        }
    }

    private void readWifi() {
        try (LocalSocket client = server.accept();
             DataInputStream stream = new DataInputStream(client.getInputStream())) {
            if (client.getPeerCredentials().getUid() != android.os.Process.myUid()) {
                report("FAIL socket-uid");
                return;
            }
            byte[] frame = new byte[88];
            while (!stopped) {
                stream.readFully(frame);
                // Do not retain SSID, BSSID, or security attributes.
                wifiHeader = Arrays.copyOf(frame, 36);
            }
        } catch (IOException closed) {
            if (!stopped) report("FAIL socket-closed");
        }
    }

    private synchronized void report(String line) {
        try {
            Files.write(home.resolve("report"), (line + "\n").getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) { /* Runner times out on an unavailable report. */ }
        runOnUiThread(() -> status.setText(line));
    }

    private void stage(String name, int transport) {
        long until = SystemClock.elapsedRealtime() + 42_000;
        String pending = "transport";
        int stable = 0;
        boolean wireless = transport == NetworkCapabilities.TRANSPORT_WIFI;
        boolean offline = transport < 0;
        while (!stopped && SystemClock.elapsedRealtime() < until) {
            SystemClock.sleep(350);
            Network network = connectivity.getActiveNetwork();
            NetworkCapabilities caps = network == null ? null : connectivity.getNetworkCapabilities(network);
            LinkProperties props = network == null ? null : connectivity.getLinkProperties(network);
            if (offline ? network != null : caps == null || props == null || !caps.hasTransport(transport)) {
                pending = "transport";
                stable = 0;
                continue;
            }
            try {
                Path routeFile = home.resolve("network-v4"), dnsFile = home.resolve("network-dns");
                byte[] routes = Files.readAllBytes(routeFile);
                byte[] dns = Files.readAllBytes(dnsFile);
                long routeStamp = Files.getLastModifiedTime(routeFile).toMillis();
                long dnsStamp = Files.getLastModifiedTime(dnsFile).toMillis();
                boolean encrypted = props != null && (props.isPrivateDnsActive()
                        || props.getPrivateDnsServerName() != null);
                StringBuilder expected = new StringBuilder();
                if (props != null && !encrypted)
                    for (InetAddress address : props.getDnsServers()) expected.append(address.getHostAddress()).append('\n');
                if (routeStamp == routesAt || !routesMatch(props, routes)) pending = "route-update";
                else if (dnsStamp == dnsAt || !Arrays.equals(dns, expected.toString().getBytes(StandardCharsets.UTF_8)))
                    pending = "dns-update";
                else if (!offline && !encrypted && dns.length == 0) pending = "dns-servers";
                else if (!wifiMatches(wireless, routes)) pending = "wifi-frame";
                else {
                    if (++stable < 3) continue;
                    String probe = offline ? "offline-cleared" : probe(network);
                    if (!java.util.Objects.equals(network, connectivity.getActiveNetwork())) {
                        stable = 0;
                        continue;
                    }
                    routesAt = routeStamp;
                    dnsAt = dnsStamp;
                    report("PASS " + name + " IPv4=" + (routes.length / 16)
                            + " DNS=" + (offline ? "cleared" : encrypted ? "private-fallback-off" : "matched")
                            + " WiFi-frame=" + (wireless ? "associated" : "disconnected") + " " + probe);
                    return;
                }
            } catch (IOException inFlight) {
                pending = "files";
            }
            stable = 0;
        }
        report("FAIL " + name + " " + pending);
        stopped = true;
    }

    private static boolean routesMatch(LinkProperties props, byte[] routes) {
        if (props == null) return routes.length == 0;
        if (routes.length == 0 || routes.length % 16 != 0) return false;
        ByteBuffer records = ByteBuffer.wrap(routes);
        byte[] gateway = new byte[4];
        int hasDefault = 0;
        for (RouteInfo route : props.getRoutes()) {
            if (route.isDefaultRoute() && route.getDestination().getAddress() instanceof Inet4Address) {
                hasDefault = 1;
                if (route.getGateway() instanceof Inet4Address) gateway = route.getGateway().getAddress();
                break;
            }
        }
        for (LinkAddress address : props.getLinkAddresses()) {
            if (!(address.getAddress() instanceof Inet4Address)) continue;
            if (records.remaining() < 16) return false;
            byte[] ip = new byte[4], hop = new byte[4];
            int mask = records.get(ip).getInt();
            int flag = records.get(hop).getInt();
            int prefix = address.getPrefixLength();
            if (!Arrays.equals(ip, address.getAddress().getAddress()) || !Arrays.equals(gateway, hop)
                    || mask != (int) (0xffffffffL << (32 - prefix)) || flag != hasDefault) return false;
        }
        return !records.hasRemaining() && hasDefault == 1;
    }

    private boolean wifiMatches(boolean associated, byte[] routes) {
        byte[] packet = wifiHeader;
        if (packet == null) return false;
        ByteBuffer frame = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        if (frame.getInt() != 0x46574449) return false;
        int powered = frame.getInt();
        if (frame.getInt() != (associated ? 1 : 0) || powered != (associated ? 1 : 0)) return false;
        return Arrays.equals(Arrays.copyOfRange(packet, 24, 36),
                associated ? Arrays.copyOf(routes, 12) : new byte[12]);
    }

    private static String probe(Network network) {
        String step = "dns";
        HttpsURLConnection connection = null;
        try {
            if (network.getAllByName("example.com").length == 0) return "HTTPS=no-address";
            step = "https";
            connection = (HttpsURLConnection) network.openConnection(new URL("https://example.com/"));
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(6000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", "AIOS-network-fixture");
            connection.setRequestMethod("GET");
            int code = connection.getResponseCode();
            if (code == 200 && connection.getInputStream().read() == -1) return "HTTPS=empty";
            return "HTTPS=" + code;
        } catch (IOException | RuntimeException unavailable) {
            return "HTTPS=" + step + "-" + unavailable.getClass().getSimpleName();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    @Override protected void onDestroy() {
        stopped = true;
        WifiLink.stop();
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        super.onDestroy();
    }
}

// WifiLink uses only the kernel's application home. Nothing from the runtime APK is installed.
final class Kernel {
    static File home(Context context) { return context.getFilesDir(); }
}
