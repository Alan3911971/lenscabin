package com.lenscabin.storeapp;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothSocket;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 蓝牙打印桥 v2（2026-11-11，v1.0.8）
 *
 * <p><b>双协议</b>（参照竞品设置页「服务 18F0」的实况定案）：
 * <ul>
 *   <li><b>BLE GATT</b>：单模 LE 打印机（服务 18F0/18F1，兼容 FF00/FF01，
 *       都没有就扫描任意可写特征）。BLE 写流按 MTU 分块、块间留间隙。</li>
 *   <li><b>经典 SPP</b>（00001101）：带串口服务的台式打印机走这个。</li>
 *   <li>设备类型自动判定：LE-only 直接 BLE；DUAL 先 SPP 失败回落 BLE；
 *       CLASSIC 直接 SPP。</li>
 * </ul>
 *
 * <p><b>位图模式</b>（对齐参照物的「位图方式打印，中文不乱码」）：
 * 网页把小票渲染成 PNG（58mm=384px / 80mm=576px 宽）传 base64 进来，
 * 原生转 1-bit 单色光栅走 {@code GS v 0} 输出——不依赖打印机内置字库，
 * 中文/复杂排版永远不会乱。文本模式（GBK + 内置字库）仍保留，字号更锐利。
 *
 * <p><b>网页侧 API</b>（结果走 {@code window.__onPrintEvent(type, payloadJson)}）：
 * <ul>
 *   <li>{@code listDevices()} → "devices"</li>
 *   <li>{@code connect(address)} → "connect"，payload.ok / error / mode(ble|spp)</li>
 *   <li>{@code print(json)}：{"paper":58,"lines":[...]} 文本模式，
 *       或 {"paper":58,"bitmap":"<base64 PNG>"} 位图模式 → "print"</li>
 *   <li>{@code disconnect()} / {@code paper()} / {@code setPaper(w)}</li>
 * </ul>
 *
 * <p><b>权限</b>：只连已配对设备不扫描，仅 BLUETOOTH_CONNECT（Android 12+ 运行时）。
 */
public class PrintBridge {

    private static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    /** 热敏打印机 BLE 通行服务/特征（18F0/18F1 为 Xprinter 等通用口径） */
    private static final UUID BLE_SERVICE_18F0 = UUID.fromString("000018f0-0000-1000-8000-00805f9b34fb");
    private static final UUID BLE_CHAR_18F1 = UUID.fromString("000018f1-0000-1000-8000-00805f9b34fb");
    private static final UUID BLE_SERVICE_FF00 = UUID.fromString("0000ff00-0000-1000-8000-00805f9b34fb");
    private static final UUID BLE_CHAR_FF01 = UUID.fromString("0000ff01-0000-1000-8000-00805f9b34fb");
    private static final String PERM_CONNECT = "android.permission.BLUETOOTH_CONNECT";
    static final int PERM_REQUEST_CODE = 2001;

    private final Activity act;
    private final WebView web;

    private volatile int paper = 58;
    private volatile BluetoothSocket socket;          // SPP
    private volatile BluetoothGatt gatt;              // BLE
    private volatile BluetoothGattCharacteristic bleChar;
    private volatile int bleMtu = 20;                 // 默认最小值，MTU 协商成功后上调
    private volatile boolean bleMode = false;
    private volatile String connectedAddr = "";
    private final Object ioLock = new Object();

    public PrintBridge(Activity a, WebView w) { act = a; web = w; }

    /* ==================== JS API ==================== */

    @JavascriptInterface
    public void listDevices() { runBg(this::doListDevices); }

    @JavascriptInterface
    public void connect(String address) { runBg(() -> doConnect(address == null ? "" : address.trim())); }

    @JavascriptInterface
    public void disconnect() { runBg(this::doDisconnect); }

    /** {"paper":58,"lines":[...]} 或 {"paper":58,"bitmap":"<base64>"} */
    @JavascriptInterface
    public void print(String json) { runBg(() -> doPrint(json)); }

    @JavascriptInterface
    public int paper() { return paper; }

    @JavascriptInterface
    public void setPaper(int w) { paper = (w == 80) ? 80 : 58; }

    /* ==================== 权限（MainActivity 转发） ==================== */

    boolean ensureConnectPermission() {
        if (Build.VERSION.SDK_INT < 31) return true;
        if (act.checkSelfPermission(PERM_CONNECT) == PackageManager.PERMISSION_GRANTED) return true;
        act.requestPermissions(new String[]{PERM_CONNECT}, PERM_REQUEST_CODE);
        return false;
    }

    void onPermissionResult(int requestCode, String[] perms, int[] results) {
        if (requestCode != PERM_REQUEST_CODE) return;
        boolean ok = false;
        for (int i = 0; i < perms.length; i++) {
            if (PERM_CONNECT.equals(perms[i])) ok = results[i] == PackageManager.PERMISSION_GRANTED;
        }
        if (ok) runBg(this::doListDevices);
        else emit("devices", "{\"error\":\"denied\"}");
    }

    /* ==================== 设备列表 ==================== */

    @SuppressLint("MissingPermission")
    private void doListDevices() {
        if (!ensureConnectPermission()) return;
        try {
            BluetoothAdapter ad = adapter();
            if (ad == null || !ad.isEnabled()) {
                emit("devices", "{\"error\":\"off\"}");
                return;
            }
            Set<BluetoothDevice> bonded = ad.getBondedDevices();
            List<String> arr = new ArrayList<>();
            for (BluetoothDevice d : bonded) {
                String name = d.getName() == null ? "未命名设备" : d.getName();
                String typeCn = "";                                     // 调试用：设备类型
                int type = d.getType();
                if (type == BluetoothDevice.DEVICE_TYPE_LE) typeCn = "BLE";
                else if (type == BluetoothDevice.DEVICE_TYPE_CLASSIC) typeCn = "经典";
                else if (type == BluetoothDevice.DEVICE_TYPE_DUAL) typeCn = "双模";
                arr.add("{\"name\":" + JSONObject.quote(name)
                        + ",\"address\":" + JSONObject.quote(d.getAddress())
                        + ",\"type\":" + JSONObject.quote(typeCn) + "}");
            }
            emit("devices", "{\"devices\":[" + String.join(",", arr) + "]}");
        } catch (Exception e) {
            emit("devices", "{\"error\":" + JSONObject.quote(safeMsg(e)) + "}");
        }
    }

    /* ==================== 连接（自动双协议） ==================== */

    @SuppressLint("MissingPermission")
    private void doConnect(String address) {
        if (!ensureConnectPermission()) return;
        closeAll();
        try {
            BluetoothAdapter ad = adapter();
            if (ad == null || !ad.isEnabled()) {
                emit("connect", "{\"ok\":false,\"error\":\"off\"}");
                return;
            }
            BluetoothDevice dev = ad.getRemoteDevice(address);
            int type;
            try { type = dev.getType(); } catch (SecurityException e) {
                emit("connect", "{\"ok\":false,\"error\":\"denied\"}"); return;
            }
            connectedAddr = address;
            if (type == BluetoothDevice.DEVICE_TYPE_LE) {
                startBle(dev);                                          // 单模 BLE：直接 GATT
            } else if (type == BluetoothDevice.DEVICE_TYPE_DUAL) {
                // 双模：SPP 优先（更稳更快），失败回落 BLE
                if (startSpp(dev)) emitSppOk(address);
            } else {
                if (!startSpp(dev)) return;                             // 经典设备；失败已回错误
            }
        } catch (SecurityException e) {
            emit("connect", "{\"ok\":false,\"error\":\"denied\"}");
        } catch (IllegalArgumentException e) {
            emit("connect", "{\"ok\":false,\"error\":\"bad_address\"}");
        } catch (Exception e) {
            closeAll();
            emit("connect", "{\"ok\":false,\"address\":" + JSONObject.quote(address)
                    + ",\"error\":" + JSONObject.quote(safeMsg(e)) + "}");
        }
    }

    /** 经典 SPP（阻塞）。成功返回 true；失败回错误后返回 false。 */
    @SuppressLint("MissingPermission")
    private boolean startSpp(BluetoothDevice dev) {
        try {
            BluetoothSocket s = dev.createRfcommSocketToServiceRecord(SPP_UUID);
            s.connect();
            socket = s;
            bleMode = false;
            return true;
        } catch (Exception e) {
            // 双模设备 SPP 不通时回落 BLE；纯经典设备则报错
            if (dev.getType() == BluetoothDevice.DEVICE_TYPE_DUAL) {
                startBle(dev);
            } else {
                emit("connect", "{\"ok\":false,\"error\":" + JSONObject.quote(safeMsg(e)) + "}");
            }
            return false;
        }
    }

    private void emitSppOk(String address) {
        emit("connect", "{\"ok\":true,\"mode\":\"spp\",\"address\":" + JSONObject.quote(address) + "}");
    }

    /** BLE GATT（异步，结果从回调里 emit） */
    @SuppressLint("MissingPermission")
    private void startBle(BluetoothDevice dev) {
        bleMode = true;
        bleChar = null;
        bleMtu = 20;
        gatt = dev.connectGatt(act, false, gattCb, BluetoothDevice.TRANSPORT_LE);
    }

    private final BluetoothGattCallback gattCb = new BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                g.discoverServices();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                closeGatt();
                // 非正常断开（status!=0 = 协议层错误，打印机断电/走远）才提示，主动断开不吵
                if (status != 0 && wasConnected()) {
                    emit("connect", "{\"ok\":false,\"closed\":true,\"error\":\"gatt_disconnected\"}");
                }
            }
        }

        @SuppressLint("MissingPermission")
        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                emit("connect", "{\"ok\":false,\"error\":" + JSONObject.quote("gatt_services_" + status) + "}");
                closeGatt();
                return;
            }
            BluetoothGattCharacteristic c = pickWriteChar(g);
            if (c == null) {
                emit("connect", "{\"ok\":false,\"error\":\"no_write_char\"}");
                closeGatt();
                return;
            }
            bleChar = c;
            boolean req = false;
            try { req = g.requestMtu(240); } catch (Exception ignored) { }
            if (!req) emitBleOk();                                      // MTU 协商失败也先用 20 字节块打
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            bleMtu = Math.max(20, Math.min(mtu, 240));
            emitBleOk();
        }
    };

    /** 找可写特征：先认 18F1/FF01，认不出就扫任意带写属性的特征（杂牌打印机兼容） */
    @SuppressLint("MissingPermission")
    private BluetoothGattCharacteristic pickWriteChar(BluetoothGatt g) {
        List<BluetoothGattService> svcs = g.getServices();
        BluetoothGattCharacteristic anyWrite = null;
        for (BluetoothGattService s : svcs) {
            UUID su = s.getUuid();
            boolean known = su.equals(BLE_SERVICE_18F0) || su.equals(BLE_SERVICE_FF00);
            for (BluetoothGattCharacteristic c : s.getCharacteristics()) {
                int p = c.getProperties();
                boolean writable = (p & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                        || (p & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0;
                if (!writable) continue;
                if (c.getUuid().equals(BLE_CHAR_18F1) || c.getUuid().equals(BLE_CHAR_FF01)) return c;
                if (known && anyWrite == null) anyWrite = c;
                if (anyWrite == null) anyWrite = c;
            }
        }
        return anyWrite;
    }

    private void emitBleOk() {
        emit("connect", "{\"ok\":true,\"mode\":\"ble\",\"address\":"
                + JSONObject.quote(connectedAddr) + "}");
    }

    /* ==================== 打印 ==================== */

    private void doPrint(String json) {
        if (!ensureConnectPermission()) return;
        synchronized (ioLock) {
            try {
                JSONObject doc = new JSONObject(json == null || json.trim().isEmpty() ? "{}" : json);
                if (doc.has("paper")) {
                    int w = doc.optInt("paper", paper);
                    paper = (w == 80) ? 80 : 58;
                }
                boolean live = (bleMode && bleChar != null && gatt != null)
                        || (!bleMode && socket != null && socket.isConnected());
                if (!live) {
                    // 自动重连上次地址，店员不用先点连接
                    if (connectedAddr.isEmpty()) {
                        emit("print", "{\"ok\":false,\"error\":\"no_connection\"}");
                        return;
                    }
                    doConnect(connectedAddr);
                    if (bleMode) {
                        // BLE 是异步的：挂起等回调，最多 8 秒
                        waitBleReady(8000);
                        if (!(bleChar != null && gatt != null)) return;   // 超时/失败，connect 回调已报错
                    } else if (socket == null || !socket.isConnected()) {
                        return;                                           // SPP 重连失败，doConnect 已报错
                    }
                }
                byte[] data;
                String bitmap = doc.optString("bitmap", null);
                if (bitmap != null && !bitmap.trim().isEmpty()) {
                    data = raster(bitmap);                                // 位图模式：GS v 0
                } else {
                    data = render(doc);                                   // 文本模式：GBK ESC/POS
                }
                if (bleMode) bleWrite(data);
                else {
                    OutputStream os = socket.getOutputStream();
                    os.write(data);
                    os.flush();
                }
                emit("print", "{\"ok\":true}");
            } catch (Exception e) {
                closeAll();                                               // 写失败即视为断链
                emit("print", "{\"ok\":false,\"error\":" + JSONObject.quote(safeMsg(e)) + "}");
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void waitBleReady(long ms) {
        long deadline = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < deadline) {
            if (bleChar != null && gatt != null) return;
            try { Thread.sleep(100); } catch (InterruptedException e) { return; }
        }
    }

    /** BLE 分块写：块长 MTU-3，块间 20ms，杂牌机固件消化不过来会丢字节 */
    @SuppressLint("MissingPermission")
    private void bleWrite(byte[] data) throws Exception {
        BluetoothGattCharacteristic c = bleChar;
        int chunk = Math.max(20, bleMtu - 3);
        for (int off = 0; off < data.length; off += chunk) {
            int len = Math.min(chunk, data.length - off);
            byte[] part = new byte[len];
            System.arraycopy(data, off, part, 0, len);
            c.setValue(part);
            if ((c.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
                c.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            }
            if (gatt.writeCharacteristic(c)) {
                try { Thread.sleep(20); } catch (InterruptedException ignored) { }
            } else {
                throw new IllegalStateException("ble write rejected");
            }
        }
    }

    /* ==================== 位图 → GS v 0 光栅 ==================== */

    /*
     * 网页渲染 384px(58mm)/576px(80mm) 宽的 PNG 传 base64，
     * 原生逐像素转 1-bit（亮度阈值 140），1 = 打印点，MSB = 每行最左像素。
     */
    private byte[] raster(String base64Png) throws Exception {
        byte[] png = Base64.decode(base64Png, Base64.DEFAULT);
        Bitmap bmp = BitmapFactory.decodeByteArray(png, 0, png.length);
        if (bmp == null) throw new IllegalArgumentException("bad bitmap");
        int w = bmp.getWidth(), h = bmp.getHeight();
        int rowBytes = (w + 7) / 8;
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[]{0x1B, 0x40});                              // ESC @ init
        out.write(new byte[]{0x1D, 0x76, 0x30, 0x00,                    // GS v 0 m=0
                (byte) (rowBytes & 0xFF), (byte) ((rowBytes >> 8) & 0xFF),
                (byte) (h & 0xFF), (byte) ((h >> 8) & 0xFF)});
        for (int y = 0; y < h; y++) {
            byte[] row = new byte[rowBytes];
            for (int x = 0; x < w; x++) {
                int p = px[y * w + x];
                int a = (p >>> 24) & 0xFF;
                boolean dark;
                if (a < 128) dark = false;                              // 透明当白
                else {
                    int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
                    dark = (r * 299 + g * 587 + b * 114) / 1000 < 140;
                }
                if (dark) row[x >> 3] |= (byte) (0x80 >> (x & 7));
            }
            out.write(row);
        }
        out.write(new byte[]{0x1B, 0x64, 0x04});                        // 走纸 4 行
        out.write(new byte[]{0x1D, 0x56, 0x42, 0x00});                  // 切纸
        bmp.recycle();
        return out.toByteArray();
    }

    /* ==================== 文本渲染（GBK ESC/POS，与 v1.0.7 相同） ==================== */

    private byte[] render(JSONObject doc) throws UnsupportedEncodingException {
        List<byte[]> out = new ArrayList<>();
        out.add(new byte[]{0x1B, 0x40});
        int W = (paper == 80) ? 48 : 32;

        JSONArray lines = doc.optJSONArray("lines");
        if (lines != null) {
            for (int i = 0; i < lines.length(); i++) {
                JSONObject ln = lines.optJSONObject(i);
                if (ln == null) continue;
                String t = ln.optString("t", "text");
                switch (t) {
                    case "title": {
                        out.add(cmd(0x1B, 0x61, 1));
                        out.add(size(true, true));
                        out.add(line(padCenter(gbk(ln.optString("text")), W * 2)));
                        out.add(size(false, false));
                        out.add(cmd(0x1B, 0x61, 0));
                        break;
                    }
                    case "div":
                        out.add(line(repeat('=', W)));
                        break;
                    case "kv": {
                        byte[] kb = join(gbk(ln.optString("k")), gbk(": "));
                        byte[] vb = gbk(ln.optString("v"));
                        if (wof(kb) + wof(vb) <= W) {
                            out.add(bold(true));
                            out.add(kb);
                            out.add(bold(false));
                            out.add(line(vb));
                        } else {
                            out.add(bold(true));
                            out.add(line(kb));
                            out.add(bold(false));
                            out.add(wrap(vb, W));
                        }
                        break;
                    }
                    case "kvRight": {
                        byte[] kb = gbk(ln.optString("k"));
                        byte[] vb = gbk(ln.optString("v"));
                        out.add(bold(true));
                        if (wof(kb) + wof(vb) + 2 <= W) {
                            int gap = W - wof(kb) - wof(vb);
                            out.add(line(join(join(kb, spaces(gap)), vb)));
                        } else {
                            out.add(line(kb));
                            out.add(line(join(gbk(" "), vb)));
                        }
                        out.add(bold(false));
                        break;
                    }
                    case "item": {
                        out.add(wrap(gbk(ln.optString("name")), W));
                        byte[] qb = gbk("  x" + ln.optString("qty", "1"));
                        byte[] ab = gbk(ln.optString("amount", ""));
                        if (wof(qb) + wof(ab) + 2 <= W) {
                            int gap = W - wof(qb) - wof(ab);
                            out.add(line(join(join(qb, spaces(gap)), ab)));
                        } else {
                            out.add(line(qb));
                        }
                        break;
                    }
                    case "text":
                        out.add(wrap(gbk(ln.optString("text")), W));
                        break;
                    case "center":
                        out.add(cmd(0x1B, 0x61, 1));
                        out.add(wrap(gbk(ln.optString("text")), W));
                        out.add(cmd(0x1B, 0x61, 0));
                        break;
                    case "br": {
                        int n = Math.max(1, Math.min(10, ln.optInt("n", 1)));
                        out.add(line(repeat('\n', n)));
                        break;
                    }
                    default:
                        break;
                }
            }
        }
        out.add(new byte[]{0x1B, 0x64, 0x04});
        out.add(new byte[]{0x1D, 0x56, 0x42, 0x00});
        return joinAll(out);
    }

    /* ==================== 指令与文本小工具 ==================== */

    private static byte[] cmd(int... b) {
        byte[] r = new byte[b.length];
        for (int i = 0; i < b.length; i++) r[i] = (byte) b[i];
        return r;
    }

    private static byte[] size(boolean big, boolean boldText) {
        List<byte[]> l = new ArrayList<>();
        l.add(cmd(0x1B, 0x21, (byte) (boldText ? 0x08 : 0x00)));
        l.add(cmd(0x1D, 0x21, (byte) (big ? 0x11 : 0x00)));
        return joinAll(l);
    }

    private static byte[] bold(boolean on) { return cmd(0x1B, 0x21, (byte) (on ? 0x08 : 0x00)); }

    private static byte[] line(byte[] b) { return join(b, new byte[]{'\n'}); }

    private static byte[] gbk(String s) {
        try { return (s == null ? "" : s).getBytes("GBK"); }
        catch (UnsupportedEncodingException e) { return (s == null ? "" : s).getBytes(); }
    }

    private static int wof(byte[] b) { return b.length; }

    private static byte[] wrap(byte[] src, int W) {
        if (src.length <= W) return line(src);
        List<byte[]> parts = new ArrayList<>();
        int i = 0;
        while (i < src.length) {
            int end = Math.min(i + W, src.length);
            if (end < src.length && (src[end - 1] & 0xFF) >= 0x81 && (src[end - 1] & 0xFF) <= 0xFE) {
                end--;                                                  // 别腰斩汉字
            }
            byte[] seg = new byte[end - i];
            System.arraycopy(src, i, seg, 0, seg.length);
            parts.add(line(seg));
            i = end;
        }
        return joinAll(parts);
    }

    private static byte[] padCenter(byte[] src, int W) {
        if (src.length >= W) return src;
        return join(spaces((W - src.length) / 2), src);
    }

    private static byte[] spaces(int n) { return repeat(' ', n); }

    private static byte[] repeat(char c, int n) {
        byte[] r = new byte[n];
        java.util.Arrays.fill(r, (byte) c);
        return r;
    }

    private static byte[] join(byte[] a, byte[] b) {
        byte[] r = new byte[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    private static byte[] joinAll(List<byte[]> parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        byte[] r = new byte[n];
        int o = 0;
        for (byte[] p : parts) { System.arraycopy(p, 0, r, o, p.length); o += p.length; }
        return r;
    }

    /* ==================== 通用小件 ==================== */

    private BluetoothAdapter adapter() {
        BluetoothManager mgr = (BluetoothManager) act.getSystemService(android.content.Context.BLUETOOTH_SERVICE);
        return mgr == null ? null : mgr.getAdapter();
    }

    private boolean wasConnected() { return connectedAddr != null && !connectedAddr.isEmpty(); }

    private void closeGatt() {
        try { if (gatt != null) { gatt.disconnect(); gatt.close(); } } catch (Exception ignored) { }
        gatt = null;
        bleChar = null;
    }

    private void closeSocket() {
        try { if (socket != null) socket.close(); } catch (Exception ignored) { }
        socket = null;
    }

    private void closeAll() { closeSocket(); closeGatt(); bleMode = false; }

    private void doDisconnect() {
        closeAll();
        emit("connect", "{\"ok\":false,\"closed\":true}");
    }

    private void runBg(Runnable r) {
        new Thread(() -> {
            try { r.run(); }
            catch (Exception e) { emit("print", "{\"error\":" + JSONObject.quote(safeMsg(e)) + "}"); }
        }).start();
    }

    private void emit(final String type, final String payloadJson) {
        act.runOnUiThread(() -> {
            if (web == null) return;
            String js = "window.__onPrintEvent&&window.__onPrintEvent("
                    + JSONObject.quote(type) + "," + JSONObject.quote(payloadJson) + ")";
            web.evaluateJavascript(js, null);
        });
    }

    private static String safeMsg(Throwable t) {
        String m = t.getMessage();
        return (m == null || m.isEmpty()) ? t.getClass().getSimpleName() : m;
    }
}
