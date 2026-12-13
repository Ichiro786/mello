package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;
import com.liskovsoft.smartyoutubetv2.common.utils.CastSource;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.os.Build;

import com.liskovsoft.mediaserviceinterfaces.RemoteControlService;
import com.liskovsoft.sharedutils.mylogger.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.util.List;
import java.util.ArrayList;
import java.net.SocketTimeoutException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Minimal DIAL server (http://www.dial-multiscreen.org) that makes the app show up in the cast dialog of
 * YouTube senders on the same network, the way smart TVs do.
 *
 * <p>The sender finds us with an SSDP M-SEARCH for {@link #DIAL_ST}, reads the device description
 * (which carries the {@code Application-URL} header) and the state of the "YouTube" app, and launches it with
 * {@code POST /apps/YouTube} and a body of {@code pairingCode=...&theme=cl&dialLaunch=watch|browse}.
 * We register that pairing code for our lounge screen, after which the sender controls us through the lounge
 * session the app already listens to for "Link with TV code".
 */
public class DialServer {
    private static final String TAG = DialServer.class.getSimpleName();
    private static final String SSDP_ADDRESS = "239.255.255.250";
    private static final int SSDP_PORT = 1900;
    private static final String DIAL_ST = "urn:dial-multiscreen-org:service:dial:1";
    private static final String APP_NAME = "YouTube";
    private static final int HTTP_PORT = 8090;
    private static final int MAX_BODY_SIZE = 16 * 1024;
    private static final long RESTART_DELAY_MS = 5_000;
    private static final int SSDP_REJOIN_MS = 3 * 60_000;
    private static final long NOTIFY_INTERVAL_MS = 2 * 60_000;
    private static DialServer sInstance;

    private final Context mContext;
    private final String mUdn;
    private final String mFriendlyName;
    private final RemoteControlService mRemoteControlService;
    private final Runnable mOnLaunch;
    private WifiManager.MulticastLock mMulticastLock;
    private MulticastSocket mSsdpSocket;
    private ServerSocket mHttpSocket;
    private volatile boolean mRunning;
    private volatile boolean mAppRunning;
    private long mLastNotifyMs;

    public interface Factory {
        DialServer create();
    }

    public DialServer(Context context, String udn, String friendlyName, RemoteControlService remoteControlService, Runnable onLaunch) {
        mContext = context.getApplicationContext();
        mUdn = udn;
        mFriendlyName = friendlyName;
        mRemoteControlService = remoteControlService;
        mOnLaunch = onLaunch;
    }

    public static synchronized void startStop(boolean enable, Factory factory) {
        if (enable && sInstance == null) {
            sInstance = factory.create();
            sInstance.start();
        } else if (!enable && sInstance != null) {
            sInstance.stop();
            sInstance = null;
        }
    }

    private void start() {
        mRunning = true;

        WifiManager wifiManager = (WifiManager) mContext.getSystemService(Context.WIFI_SERVICE);
        if (wifiManager != null) {
            mMulticastLock = wifiManager.createMulticastLock(TAG);
            mMulticastLock.setReferenceCounted(false);
            mMulticastLock.acquire();
        }

        Thread httpThread = new Thread(this::runHttp, "DialHttp");
        httpThread.setDaemon(true);
        httpThread.start();

        Thread ssdpThread = new Thread(this::runSsdp, "DialSsdp");
        ssdpThread.setDaemon(true);
        ssdpThread.start();
    }

    private void stop() {
        mRunning = false;
        closeQuietly(mSsdpSocket);
        if (mHttpSocket != null) {
            try {
                mHttpSocket.close();
            } catch (IOException ignored) {
            }
        }
        if (mMulticastLock != null && mMulticastLock.isHeld()) {
            mMulticastLock.release();
        }
    }

    // SSDP

    /**
     * TUBIO: the socket is reopened after any error and every few minutes, so discovery survives a network that wasn't
     * up at boot, Wi-Fi reconnects and DHCP changes (before, the thread ended and the TV vanished from the cast menu).
     */
    private void runSsdp() {
        while (mRunning) {
            if (!runSsdpOnce()) {
                sleepWhileRunning(RESTART_DELAY_MS); // only after an error; a planned reopen is immediate
            }
        }
    }

    private void runHttp() {
        while (mRunning) {
            runHttpOnce();
            sleepWhileRunning(RESTART_DELAY_MS);
        }
    }

    private void sleepWhileRunning(long delayMs) {
        if (!mRunning) {
            return;
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            mRunning = false;
        }
    }

    /**
     * @return false after an error
     */
    private boolean runSsdpOnce() {
        boolean ok = true;
        try {
            mSsdpSocket = new MulticastSocket(null);
            mSsdpSocket.setReuseAddress(true);
            mSsdpSocket.bind(new InetSocketAddress(SSDP_PORT));
            joinSsdpGroup(mSsdpSocket);
            mSsdpSocket.setSoTimeout((int) NOTIFY_INTERVAL_MS);
            Log.d(TAG, "SSDP listening");
            long openedMs = System.currentTimeMillis();
            sendNotify(); // announce ourselves right away (senders that cache SSDP see us without searching)

            byte[] buffer = new byte[2048];
            while (mRunning) {
                if (System.currentTimeMillis() - openedMs > SSDP_REJOIN_MS) {
                    break; // reopen: picks up a changed network
                }
                if (System.currentTimeMillis() - mLastNotifyMs > NOTIFY_INTERVAL_MS) {
                    sendNotify();
                }
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                try {
                    mSsdpSocket.receive(packet);
                } catch (SocketTimeoutException e) {
                    continue; // quiet network: send the next NOTIFY
                }
                String request = new String(packet.getData(), 0, packet.getLength(), "UTF-8");
                if (!request.startsWith("M-SEARCH")) {
                    continue;
                }
                String st = getHeader(request, "ST");
                if (!DIAL_ST.equals(st) && !"ssdp:all".equals(st)) {
                    continue;
                }
                answerSearch(packet.getAddress(), packet.getPort());
            }
        } catch (IOException e) {
            ok = false;
            if (mRunning) {
                Log.e(TAG, "SSDP error: %s", e.getMessage());
            }
        } finally {
            closeQuietly(mSsdpSocket);
        }
        return ok;
    }

    /**
     * Join on every local Wi-Fi/Ethernet interface: the default interface may be the wrong one on boxes with both.
     */
    private static void joinSsdpGroup(MulticastSocket socket) throws IOException {
        InetSocketAddress group = new InetSocketAddress(InetAddress.getByName(SSDP_ADDRESS), SSDP_PORT);
        boolean joined = false;

        for (NetworkInterface networkInterface : getLanInterfaces()) {
            try {
                socket.joinGroup(group, networkInterface);
                joined = true;
            } catch (IOException e) {
                Log.e(TAG, "Can't join SSDP group on %s: %s", networkInterface.getName(), e.getMessage());
            }
        }

        if (!joined) {
            socket.joinGroup(group.getAddress());
        }
    }

    private void answerSearch(InetAddress address, int port) throws UnsupportedEncodingException {
        String ip = getLocalIp(address);
        if (ip == null) {
            return;
        }
        String response = "HTTP/1.1 200 OK\r\n" +
                "CACHE-CONTROL: max-age=1800\r\n" +
                "EXT:\r\n" +
                "LOCATION: http://" + ip + ":" + HTTP_PORT + "/dd.xml\r\n" +
                "SERVER: Linux/" + Build.VERSION.RELEASE + " UPnP/1.0 SmartTube/1.0\r\n" +
                "ST: " + DIAL_ST + "\r\n" +
                "USN: uuid:" + mUdn + "::" + DIAL_ST + "\r\n" +
                "BOOTID.UPNP.ORG: 1\r\n" +
                "\r\n";
        byte[] data = response.getBytes("UTF-8");
        sendOnLan(data, address, port);
    }

    /**
     * TUBIO: ssdp:alive announcement, so the box is already known when the sender opens its cast menu.
     */
    private void sendNotify() {
        mLastNotifyMs = System.currentTimeMillis();
        String ip = getLocalIp(null);
        if (ip == null) {
            return;
        }
        String notify = "NOTIFY * HTTP/1.1\r\n" +
                "HOST: " + SSDP_ADDRESS + ":" + SSDP_PORT + "\r\n" +
                "CACHE-CONTROL: max-age=1800\r\n" +
                "LOCATION: http://" + ip + ":" + HTTP_PORT + "/dd.xml\r\n" +
                "NT: " + DIAL_ST + "\r\n" +
                "NTS: ssdp:alive\r\n" +
                "SERVER: Linux/" + Build.VERSION.RELEASE + " UPnP/1.0 SmartTube/1.0\r\n" +
                "USN: uuid:" + mUdn + "::" + DIAL_ST + "\r\n" +
                "BOOTID.UPNP.ORG: 1\r\n" +
                "\r\n";
        try {
            byte[] data = notify.getBytes("UTF-8");
            sendOnLan(data, InetAddress.getByName(SSDP_ADDRESS), SSDP_PORT);
        } catch (IOException e) {
            Log.d(TAG, "SSDP notify failed: %s", e.getMessage());
        }
    }

    /**
     * TUBIO: a VPN on the box (very common on TV boxes) captures every new socket, LAN traffic included, so the SSDP reply
     * went into the tunnel and the phone never saw the TV. Replies are sent on the Wi-Fi/Ethernet network explicitly.
     */
    private void sendOnLan(byte[] data, InetAddress address, int port) {
        try (DatagramSocket socket = new DatagramSocket()) {
            bindToLanNetwork(socket);
            socket.send(new DatagramPacket(data, data.length, address, port));
        } catch (IOException e) {
            Log.e(TAG, "SSDP send failed: %s", e.getMessage());
        }
    }

    private void bindToLanNetwork(DatagramSocket socket) {
        if (Build.VERSION.SDK_INT < 22) {
            return; // Network.bindSocket(DatagramSocket) is API 22+
        }
        Network network = findLanNetwork();
        if (network == null) {
            return;
        }
        try {
            network.bindSocket(socket);
        } catch (IOException | RuntimeException e) {
            Log.d(TAG, "Can't bind to the LAN network: %s", e.getMessage());
        }
    }

    /**
     * TUBIO: a full-tunnel VPN on the box (no "allow LAN" / app not excluded) makes Android 12+ drop every LAN packet sent
     * to the app, so phones can't find the TV in their cast menu. Settings show a hint when this is true.
     */
    public static boolean isVpnActive(Context context) {
        ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) {
            return false;
        }
        try {
            for (Network network : manager.getAllNetworks()) {
                NetworkCapabilities caps = manager.getNetworkCapabilities(network);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    return true;
                }
            }
        } catch (RuntimeException e) {
            Log.d(TAG, "Can't list networks: %s", e.getMessage());
        }
        return false;
    }

    private Network findLanNetwork() {
        ConnectivityManager manager = (ConnectivityManager) mContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) {
            return null;
        }
        try {
            Network fallback = null;
            for (Network network : manager.getAllNetworks()) {
                NetworkCapabilities caps = manager.getNetworkCapabilities(network);
                if (caps == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    continue;
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                    return network;
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    fallback = network;
                }
            }
            return fallback;
        } catch (RuntimeException e) {
            Log.d(TAG, "Can't list networks: %s", e.getMessage());
            return null;
        }
    }

    // HTTP

    private void runHttpOnce() {
        try {
            mHttpSocket = new ServerSocket();
            mHttpSocket.setReuseAddress(true);
            mHttpSocket.bind(new InetSocketAddress(HTTP_PORT));
            Log.d(TAG, "HTTP listening on %s", HTTP_PORT);
            while (mRunning) {
                Socket client = mHttpSocket.accept();
                Thread thread = new Thread(() -> handle(client), "DialClient");
                thread.setDaemon(true);
                thread.start();
            }
        } catch (IOException e) {
            if (mRunning) {
                Log.e(TAG, "HTTP error: %s", e.getMessage());
            }
        } finally {
            if (mHttpSocket != null) {
                try {
                    mHttpSocket.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void handle(Socket client) {
        try (Socket socket = client) {
            socket.setSoTimeout(10_000);
            InputStream in = socket.getInputStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String requestLine = reader.readLine();
            if (requestLine == null) {
                return;
            }
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) {
                return;
            }
            String method = parts[0];
            String path = parts[1];
            int contentLength = 0;
            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase("Content-Length")) {
                    try {
                        contentLength = Integer.parseInt(line.substring(colon + 1).trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            String body = "";
            if (contentLength > 0 && contentLength <= MAX_BODY_SIZE) {
                char[] chars = new char[contentLength];
                int read = 0;
                while (read < contentLength) {
                    int count = reader.read(chars, read, contentLength - read);
                    if (count < 0) {
                        break;
                    }
                    read += count;
                }
                body = new String(chars, 0, read);
            }

            OutputStream out = socket.getOutputStream();
            InetAddress local = socket.getLocalAddress();
            String ip = local instanceof Inet4Address && !local.isAnyLocalAddress() ? local.getHostAddress() : getLocalIp(socket.getInetAddress());
            String base = "http://" + ip + ":" + HTTP_PORT;
            String appPath = "/apps/" + APP_NAME;

            if ("GET".equals(method) && path.startsWith("/dd.xml")) {
                respond(out, "200 OK", "text/xml; charset=utf-8", deviceDescription(),
                        Collections.singletonMap("Application-URL", base + "/apps/"));
            } else if ("GET".equals(method) && stripSlash(path).equals(appPath)) {
                respond(out, "200 OK", "text/xml; charset=utf-8", appStatus(), null);
            } else if ("POST".equals(method) && stripSlash(path).equals(appPath)) {
                java.util.Map<String, String> form = parseForm(body);
                String pairingCode = form.get("pairingCode");
                // TUBIO: the YouTube Music app launches with theme=m, YouTube with theme=cl. Remember who is casting.
                if (pairingCode != null) {
                    CastSource.tagFromDialTheme(mContext, form.get("theme"));
                }
                mAppRunning = true;
                respond(out, "201 Created", null, null, Collections.singletonMap("Location", base + appPath + "/run"));
                onLaunch(pairingCode);
            } else if ("DELETE".equals(method) && path.startsWith(appPath)) {
                mAppRunning = false;
                respond(out, "200 OK", null, null, null);
            } else {
                respond(out, "404 Not Found", null, null, null);
            }
        } catch (IOException e) {
            Log.d(TAG, "HTTP client error: %s", e.getMessage());
        }
    }

    private void onLaunch(String pairingCode) {
        Log.d(TAG, "Launch requested, pairing code present: %s", pairingCode != null);
        if (pairingCode == null) {
            return;
        }
        Thread thread = new Thread(() -> {
            if (mRemoteControlService.registerPairingCode(pairingCode) && mOnLaunch != null) {
                mOnLaunch.run();
            }
        }, "DialPairing");
        thread.setDaemon(true);
        thread.start();
    }

    private String deviceDescription() {
        return "<?xml version=\"1.0\"?>\n" +
                "<root xmlns=\"urn:schemas-upnp-org:device-1-0\">\n" +
                "  <specVersion><major>1</major><minor>0</minor></specVersion>\n" +
                "  <device>\n" +
                "    <deviceType>urn:dial-multiscreen-org:device:dial:1</deviceType>\n" +
                "    <friendlyName>" + escapeXml(mFriendlyName) + "</friendlyName>\n" +
                "    <manufacturer>SmartTube</manufacturer>\n" +
                "    <modelName>" + escapeXml(Build.MODEL) + "</modelName>\n" +
                "    <UDN>uuid:" + mUdn + "</UDN>\n" +
                "  </device>\n" +
                "</root>";
    }

    private String appStatus() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<service xmlns=\"urn:dial-multiscreen-org:schemas:dial\" dialVer=\"1.7\">\n" +
                "  <name>" + APP_NAME + "</name>\n" +
                "  <options allowStop=\"false\"/>\n" +
                "  <state>" + (mAppRunning ? "running" : "stopped") + "</state>\n" +
                "</service>";
    }

    private static void respond(OutputStream out, String status, String contentType, String body, Map<String, String> headers) throws IOException {
        byte[] data = body != null ? body.getBytes("UTF-8") : new byte[0];
        StringBuilder head = new StringBuilder("HTTP/1.1 ").append(status).append("\r\n");
        if (headers != null) {
            for (Map.Entry<String, String> header : headers.entrySet()) {
                head.append(header.getKey()).append(": ").append(header.getValue()).append("\r\n");
            }
        }
        if (contentType != null) {
            head.append("Content-Type: ").append(contentType).append("\r\n");
        }
        head.append("Content-Length: ").append(data.length).append("\r\n");
        head.append("Connection: close\r\n\r\n");
        out.write(head.toString().getBytes("UTF-8"));
        out.write(data);
        out.flush();
    }

    // Helpers

    private static String getHeader(String message, String name) {
        for (String line : message.split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase(name)) {
                return line.substring(colon + 1).trim();
            }
        }
        return null;
    }

    private static Map<String, String> parseForm(String body) {
        Map<String, String> result = new HashMap<>();
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            try {
                result.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"), URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            } catch (Exception ignored) {
            }
        }
        return result;
    }

    private static String stripSlash(String path) {
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    private static String escapeXml(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /**
     * The local IPv4 address on the requester's subnet (boxes may have Wi-Fi and Ethernet up at once), else the first one.
     */
    private static String getLocalIp(InetAddress requester) {
        String first = null;
        for (NetworkInterface networkInterface : getLanInterfaces()) {
            for (InterfaceAddress interfaceAddress : networkInterface.getInterfaceAddresses()) {
                InetAddress address = interfaceAddress.getAddress();
                if (!(address instanceof Inet4Address) || address.isLoopbackAddress()) {
                    continue;
                }
                if (first == null) {
                    first = address.getHostAddress();
                }
                if (requester instanceof Inet4Address && sameSubnet(address, requester, interfaceAddress.getNetworkPrefixLength())) {
                    return address.getHostAddress();
                }
            }
        }
        return first;
    }

    private static boolean sameSubnet(InetAddress a, InetAddress b, int prefixLength) {
        byte[] x = a.getAddress();
        byte[] y = b.getAddress();
        if (x.length != y.length || prefixLength <= 0 || prefixLength > 32) {
            return false;
        }
        for (int bit = 0; bit < prefixLength; bit++) {
            int mask = 0x80 >> (bit % 8);
            if ((x[bit / 8] & mask) != (y[bit / 8] & mask)) {
                return false;
            }
        }
        return true;
    }

    private static List<NetworkInterface> getLanInterfaces() {
        List<NetworkInterface> result = new ArrayList<>();
        try {
            for (NetworkInterface networkInterface : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!networkInterface.isUp() || networkInterface.isLoopback() || networkInterface.isVirtual()
                        || networkInterface.isPointToPoint() || !networkInterface.supportsMulticast()) {
                    continue;
                }
                // TUBIO: any LAN interface (Wi-Fi chips use wlan/ra/mlan/wifi..., Ethernet eth/en...), never VPN/mobile/virtual ones
                String name = networkInterface.getName().toLowerCase(Locale.ROOT);
                if (name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("rmnet") || name.startsWith("dummy")
                        || name.startsWith("p2p") || name.startsWith("ipsec") || name.startsWith("clat") || name.startsWith("v4-")
                        || name.startsWith("docker") || name.startsWith("veth") || name.startsWith("ap")) {
                    continue;
                }
                if (!hasIpv4(networkInterface)) {
                    continue;
                }
                result.add(networkInterface);
            }
        } catch (SocketException e) {
            Log.e(TAG, "Can't list network interfaces: %s", e.getMessage());
        }
        return result;
    }

    private static boolean hasIpv4(NetworkInterface networkInterface) {
        for (InetAddress address : Collections.list(networkInterface.getInetAddresses())) {
            if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                return true;
            }
        }
        return false;
    }

    private static void closeQuietly(DatagramSocket socket) {
        if (socket != null && !socket.isClosed()) {
            socket.close();
        }
    }
}
