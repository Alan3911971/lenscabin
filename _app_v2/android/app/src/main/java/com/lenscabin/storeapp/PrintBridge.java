package com.lenscabin.storeapp;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.pm.PackageManager;
import android.os.Build;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 蓝牙打印桥（2026-11-11，v1.0.7）
 *
 * <p><b>设计</b>：照 VoiceBridge 的模式挂 {@code window.AndroidPrint}，
 * 原生只做「通用小票渲染器」，不认识任何单据类型——
 * 配镜单 / 取镜凭证 / 发货清单都是网页组装 JSON 传进来，以后加新单据壳不用改。
 *
 * <p><b>网页侧 API</b>（全部异步，结果走 {@code window.__onPrintEvent(type, payloadJson)}）：
 * <ul>
 *   <li>{@code AndroidPrint.listDevices()} → type="devices"，payload={"devices":[{name,address}]}</li>
 *   <li>{@code AndroidPrint.connect(address)} → type="connect"，payload={"ok":bool,"address":...,"error":...}</li>
 *   <li>{@code AndroidPrint.print(json)} → type="print"，payload={"ok":bool,"error":...}</li>
 *   <li>{@code AndroidPrint.disconnect()} → type="connect"，{"ok":false,"closed":true}</li>
 *   <li>{@code AndroidPrint.paper()} → 当前纸宽（58/80，同步返回数字）</li>
 *   <li>{@code AndroidPrint.setPaper(w)} → 设置纸宽（渲染用，不影响打印机）</li>
 * </ul>
 *
 * <p><b>权限</b>：只连「已配对」设备（getBondedDevices），不扫描周边，
 * 所以只申请 BLUETOOTH_CONNECT（Android 12+ 运行时权限）；
 * Android 11 及以下走 manifest 里的旧 BLUETOOTH/BLUETOOTH_ADMIN 静态权限。
 * 不申请 BLUETOOTH_SCAN——克制权限，和壳的既有哲学一致。
 *
 * <p><b>为什么 GBK</b>：ESC/POS 热敏机内置字库是 GB2312/GBK，
 * UTF-8 直接打过去全是乱码；排版按字节算宽（汉字 2 字节）。
 *
 * <p><b>线程</b>：蓝牙连接/写流全是阻塞 I/O，一律丢后台线程；
 * 回 JS 一律主线程 evaluateJavascript（WebView 的要求）。
 */
public class PrintBridge {

    /** 经典蓝牙 SPP（Serial Port Profile）标准 UUID，热敏小票机通用 */
    private static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    /** Android 12+ 的蓝牙运行时权限 */
    private static final String PERM_CONNECT = "android.permission.BLUETOOTH_CONNECT";
    static final int PERM_REQUEST_CODE = 2001;

    private final Activity act;
    private final WebView web;

    /** 当前纸宽：58mm 一行 32 字节（汉字16），80mm 一行 48 字节（汉字24） */
    private volatile int paper = 58;
    private volatile BluetoothSocket socket;
    private volatile String connectedAddr = "";
    private final Object ioLock = new Object();   // 打印串行化，防两条小票字节流交错

    public PrintBridge(Activity a, WebView w) { act = a; web = w; }

    /* ==================== JS API ==================== */

    @JavascriptInterface
    public void listDevices() { runBg(this::doListDevices); }

    @JavascriptInterface
    public void connect(String address) { runBg(() -> doConnect(address == null ? "" : address.trim())); }

    @JavascriptInterface
    public void disconnect() { runBg(this::doDisconnect); }

    /** json = {"paper":58, "lines":[{...}]}，行协议见 {@link #render} */
    @JavascriptInterface
    public void print(String json) { runBg(() -> doPrint(json)); }

    @JavascriptInterface
    public int paper() { return paper; }

    @JavascriptInterface
    public void setPaper(int w) { paper = (w == 80) ? 80 : 58; }

    /* ==================== 权限（MainActivity 转发） ==================== */

    /** 有权限返回 true；没有则拉起系统授权弹窗，结果从 onPermissionResult 回来 */
    boolean ensureConnectPermission() {
        if (Build.VERSION.SDK_INT < 31) return true;              // 旧版本走静态权限
        if (act.checkSelfPermission(PERM_CONNECT) == PackageManager.PERMISSION_GRANTED) return true;
        act.requestPermissions(new String[]{PERM_CONNECT}, PERM_REQUEST_CODE);
        return false;
    }

    /** MainActivity.onRequestPermissionsResult 转发到这里 */
    void onPermissionResult(int requestCode, String[] perms, int[] results) {
        if (requestCode != PERM_REQUEST_CODE) return;
        boolean ok = false;
        for (int i = 0; i < perms.length; i++) {
            if (PERM_CONNECT.equals(perms[i])) ok = results[i] == PackageManager.PERMISSION_GRANTED;
        }
        if (ok) runBg(this::doListDevices);
        else emit("devices", "{\"error\":\"denied\"}");
    }

    /* ==================== 蓝牙操作（后台线程） ==================== */

    @SuppressLint("MissingPermission")   // 权限在 ensureConnectPermission 里检查过
    private void doListDevices() {
        if (!ensureConnectPermission()) return;
        try {
            BluetoothAdapter ad = adapter();
            if (ad == null || !ad.isEnabled()) {
                emit("devices", "{\"error\":\"off\"}");          // 网页提示去开蓝牙
                return;
            }
            Set<BluetoothDevice> bonded = ad.getBondedDevices();
            List<String> arr = new ArrayList<>();
            for (BluetoothDevice d : bonded) {
                String name = d.getName() == null ? "未命名设备" : d.getName();
                arr.add("{\"name\":" + JSONObject.quote(name)
                        + ",\"address\":" + JSONObject.quote(d.getAddress()) + "}");
            }
            emit("devices", "{\"devices\":[" + String.join(",", arr) + "]}");
        } catch (Exception e) {
            emit("devices", "{\"error\":" + JSONObject.quote(safeMsg(e)) + "}");
        }
    }

    @SuppressLint("MissingPermission")
    private void doConnect(String address) {
        if (!ensureConnectPermission()) return;
        // 换设备前先断开旧的
        closeSocket();
        try {
            BluetoothAdapter ad = adapter();
            if (ad == null || !ad.isEnabled()) {
                emit("connect", "{\"ok\":false,\"error\":\"off\"}");
                return;
            }
            BluetoothDevice dev = ad.getRemoteDevice(address);
            BluetoothSocket s = dev.createRfcommSocketToServiceRecord(SPP_UUID);
            s.connect();                                          // 阻塞，可能好几秒
            socket = s;
            connectedAddr = address;
            emit("connect", "{\"ok\":true,\"address\":" + JSONObject.quote(address) + "}");
        } catch (SecurityException e) {
            emit("connect", "{\"ok\":false,\"error\":\"denied\"}");
        } catch (Exception e) {
            closeSocket();
            emit("connect", "{\"ok\":false,\"address\":" + JSONObject.quote(address)
                    + ",\"error\":" + JSONObject.quote(safeMsg(e)) + "}");
        }
    }

    private void doDisconnect() {
        closeSocket();
        emit("connect", "{\"ok\":false,\"closed\":true}");
    }

    private void doPrint(String json) {
        if (!ensureConnectPermission()) return;
        synchronized (ioLock) {
            try {
                JSONObject doc = new JSONObject(json == null || json.trim().isEmpty() ? "{}" : json);
                if (doc.has("paper")) {
                    int w = doc.optInt("paper", paper);
                    paper = (w == 80) ? 80 : 58;                  // 单据自带纸宽优先
                }
                // socket 不通（没连过/打印机断电）自动重连上次地址，店员不用先点连接
                if (socket == null || !socket.isConnected()) {
                    if (connectedAddr.isEmpty()) {
                        emit("print", "{\"ok\":false,\"error\":\"no_connection\"}");
                        return;
                    }
                    doConnect(connectedAddr);
                    if (socket == null || !socket.isConnected()) return;  // doConnect 已回错误
                }
                byte[] data = render(doc);
                OutputStream os = socket.getOutputStream();
                os.write(data);
                os.flush();
                emit("print", "{\"ok\":true}");
            } catch (Exception e) {
                closeSocket();                                    // 写失败即视为断链
                emit("print", "{\"ok\":false,\"error\":" + JSONObject.quote(safeMsg(e)) + "}");
            }
        }
    }

    /* ==================== ESC/POS 渲染 ==================== */

    /*
     * 行协议（网页组装，原生渲染）：
     *   {"t":"title","text":"配镜单"}                 居中倍高倍宽加粗
     *   {"t":"div"}                                   分隔线（等号）
     *   {"t":"kv","k":"单号","v":"GD..."}             键值行，key 加粗
     *   {"t":"kvRight","k":"应收","v":"¥128.00"}      左键右值（粗体，金额行）
     *   {"t":"item","name":"镜架X","qty":"1","amount":"¥100.00"}  商品行（名称+数量金额）
     *   {"t":"text","text":"..."}                     普通段落（自动折行）
     *   {"t":"center","text":"..."}                   居中普通
     *   {"t":"br","n":4}                              走纸 n 行
     * {"paper":58|80} 每张单据可自带纸宽
     */

    /** ESC @ 初始化 + 逐行渲染 + 走纸切纸 */
    private byte[] render(JSONObject doc) throws UnsupportedEncodingException {
        List<byte[]> out = new ArrayList<>();
        out.add(cmd(0x1B, 0x40));                                     // ESC @ init
        int W = (paper == 80) ? 48 : 32;

        JSONArray lines = doc.optJSONArray("lines");
        if (lines != null) {
            for (int i = 0; i < lines.length(); i++) {
                JSONObject ln = lines.optJSONObject(i);
                if (ln == null) continue;
                String t = ln.optString("t", "text");
                switch (t) {
                    case "title": {
                        out.add(align(1));
                        out.add(size(true, true));                    // 倍高倍宽
                        out.add(line(padCenter(gbk(ln.optString("text")), W * 2)));
                        out.add(size(false, false));
                        out.add(align(0));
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
                            out.add(kb);                              // key 加粗，不带换行
                            out.add(bold(false));
                            out.add(line(vb));                        // 值普通，换行收尾
                        } else {
                            out.add(bold(true));
                            out.add(line(kb));                        // 放不下：key 一行
                            out.add(bold(false));
                            out.add(wrap(vb, W));                     // 值折行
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
                        out.add(align(1));
                        out.add(wrap(gbk(ln.optString("text")), W));
                        out.add(align(0));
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
        out.add(cmd(0x1B, 0x64, 0x04));                               // ESC d 4 走纸 4 行
        out.add(cmd(0x1D, 0x56, 0x42, 0x00));                         // GS V B 0 切纸（不支持切纸的机型会忽略）
        return joinAll(out);
    }

    /* -------- ESC/POS 指令与文本小工具 -------- */

    private static byte[] cmd(int... b) {
        byte[] r = new byte[b.length];
        for (int i = 0; i < b.length; i++) r[i] = (byte) b[i];
        return r;
    }

    /** ESC a n：0 左 1 中 2 右 */
    private static byte[] align(int n) { return cmd(0x1B, 0x61, n); }

    /** GS ! n：倍高(bit0) 倍宽(bit4)；先 ESC ! 加粗 */
    private static byte[] size(boolean big, boolean boldText) {
        List<byte[]> l = new ArrayList<>();
        l.add(cmd(0x1B, 0x21, (byte) (boldText ? 0x08 : 0x00)));      // ESC ! 加粗
        l.add(cmd(0x1D, 0x21, (byte) (big ? 0x11 : 0x00)));           // GS ! 倍高倍宽
        return joinAll(l);
    }

    /** ESC ! n 加粗开关 */
    private static byte[] bold(boolean on) { return cmd(0x1B, 0x21, (byte) (on ? 0x08 : 0x00)); }

    private static byte[] line(byte[] b) { return join(b, new byte[]{'\n'}); }

    /** GBK 编码（热敏机内置字库口径） */
    private static byte[] gbk(String s) {
        try { return (s == null ? "" : s).getBytes("GBK"); }
        catch (UnsupportedEncodingException e) { return (s == null ? "" : s).getBytes(); }
    }

    /** 字节显示宽度（GBK 下汉字=2，ASCII=1） */
    private static int wof(byte[] b) { return b.length; }

    /** 按显示宽度折行（中文不断字：按字节回退到偶数边界） */
    private static byte[] wrap(byte[] src, int W) {
        if (src.length <= W) return line(src);
        List<byte[]> parts = new ArrayList<>();
        int i = 0;
        while (i < src.length) {
            int end = Math.min(i + W, src.length);
            // 别把汉字腰斩：GBK 首字节 0x81-0xFE，末字节若落在汉字首字节上就回退 1
            if (end < src.length && (src[end - 1] & 0xFF) >= 0x81 && (src[end - 1] & 0xFF) <= 0xFE) {
                end--;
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
        int left = (W - src.length) / 2;
        return join(spaces(left), src);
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

    private void closeSocket() {
        try { if (socket != null) socket.close(); } catch (Exception ignored) { }
        socket = null;
    }

    private void runBg(Runnable r) {
        new Thread(() -> { try { r.run(); } catch (Exception e) { emit("print", "{\"error\":" + JSONObject.quote(safeMsg(e)) + "}"); } }).start();
    }

    /** 回 JS：window.__onPrintEvent(type, payloadJson)，主线程调 WebView */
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
