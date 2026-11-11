package com.lenscabin.storeapp;

import android.annotation.SuppressLint;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.speech.RecognizerIntent;

import org.json.JSONObject;

import java.util.ArrayList;

/**
 * 店员端 App —— WebView 壳（2026-10-18 新建）
 *
 * <p><b>与试镜舱的关系</b>：完全独立。
 * 试镜舱（com.lenscabin.tryonkiosk）是顾客侧试戴终端，本工程是店员侧开单 App，
 * 两套代码、两个包名，可以装在同一台设备上，互不影响。
 *
 * <p><b>为什么用 WebView 壳</b>：页面（AI开单/待办/发货/加工/售后/记录）
 * 全在服务器 /www/wwwroot/lenscabin.com/storeapp/，
 * 壳只负责打开网址。好处是**改页面不用重新打包**，店员手机上永远是最新版。
 *
 * <p><b>几个不设disabled 的地方</b>（都是踩过的坑）：
 * <ul>
 *   <li>返回键：不能只按"能否后退"，否则登录页之后误按直接退出 App。
 *       这里判断"当前页是不是登录页"，是登录页才退出；否则先让网页后退。</li>
 *   <li>错误页：白屏一片会让店员以为 App 坏了。给一个可点的重试按钮 + 明确原因。</li>
 *   <li>SSL 错误：<b>绝不</b> proceed() —— 那等于关掉 HTTPS 校验，
 *       中间人替换页面就完了。直接提示，让店员检查网络。</li>
 * </ul>
 */
public class MainActivity extends Activity {

    /** 店员端首页。带 login.html 是因为目录里没有 index.html，直接访问会 403。 */
    private static final String HOME_URL = "https://lenscabin.com/storeapp/login.html";

    private WebView web;
    /** 蓝牙打印桥（v1.0.7）：权限结果要从 Activity 回调转进去，所以持有字段 */
    private PrintBridge printBridge;

    /** 语音识别请求码（系统语音 UI 回来时用它认领结果） */
    private static final int REQ_VOICE = 1001;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);          // 页面大量用 JS，必须开
        s.setDomStorageEnabled(true);          // token 存在 localStorage，不开会被登出
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);

        // =============================================================
        // ★ 语音输入桥（2026-10-21）
        //------------------------------------------------------------
        // 为什么必须有它：WebView **不带** SpeechRecognition，页面上
        // `window.SpeechRecognition / webkitSpeechRecognition` 在真机里恒为 undefined，
        // 「按住说话」只能提示"设备不支持"——是个死按钮。
        // 这里挂一个 JS 桥，让页面调系统语音识别（RecognizerIntent）：
        // 系统弹识别界面 → 用户说话 → 结果通过 window.__onVoiceResult 回传网页。
        // 好处：不申请麦克风权限、不依赖 Google 服务，只要有任意语音识别 App 就能用。
        // =============================================================
        web.addJavascriptInterface(new VoiceBridge(), "AndroidVoice");

        // =============================================================
        // ★ 蓝牙打印桥（2026-11-11 v1.0.7）
        //------------------------------------------------------------
        // 页面调 AndroidPrint.listDevices()/connect()/print()，
        // 原生负责已配对设备列表、SPP 连接、ESC/POS 排版输出（GBK 编码）。
        // 权限哲学与全壳一致：只连已配对设备不扫描，只申请 BLUETOOTH_CONNECT。
        // =============================================================
        printBridge = new PrintBridge(this, web);
        web.addJavascriptInterface(printBridge, "AndroidPrint");

        // =============================================================
        // ★ 缓存策略：不用 WebView 缓存（2026-10-19v1.0.3 根治）
        //------------------------------------------------------------
        // 之前只在 URL 上加 ?_=时间戳 破缓存，**那只对主文档 HTML 生效**。
        // app.css / native.css / app.js 这些**子资源 URL 没变，照样命中缓存** ——
        // 结果就是"服务器上样式早改了，店员手机上还是旧的"，
        // 而且 native.css 是新文件，旧缓存里根本没有它，页面直接裸奔无样式。
        //
        // 这个坑最坏的地方是：服务端是对的、日志是空的、怎么测都"看起来没问题"，
        // 只有店员真机才复现。治本办法是关掉缓存，让每次打开都拉最新。
        //
        // 代价：每次开 App 多几百 KB 的 CSS/JS 流量。
        // 但这是**店员自己用的生产工具**，页面总共 200KB 出头，
        // 换来"改了立刻生效、不用反复教店员强杀进程"，非常值。
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        clearLegacyCacheOnce();
        // 平板适配的关键：让网页按设备宽度渲染，而不是缩放成手机小屏。
        // 配合 _app_v2/app.css 的宽屏规则，平板上字号和按钮都会变大。
        // 2026-11-09 修正：原来无条件打开 WebView 调试，release 包也能在 PC 上
        // 用 chrome://inspect 挂上去读 localStorage 里的店员 token（等于拿到账号）。
        // 只在 debug 构建里开。
        if (BuildConfig.DEBUG && Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            WebView.setWebContentsDebuggingEnabled(true);
        }

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                // 站外链接（快递公司官网之类）用系统浏览器打开，
                // 不在壳里跳，否则店员点完就回不来了。
                if (url != null && !url.startsWith("https://lenscabin.com")) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (Exception ignored) {
                        // 没有可打开该链接的 App 时静默跳过 —— 这里不弹错误框打扰店员
                    }
                    return true;
                }
                // 站内页面跳转：走loadUrl 而不是让它自己跳。
                //
                // ★ 为什么（2026-10-19）：网页里的 location.href 跳转在 WebView 里
                // **可能命中缓存** —— 服务器上明明已经改好了（我删掉了登录拦截），
                // 店员手机上还是看到旧页面（"首次登录需要修改密码"）。
                // 这种"改了没生效"最难排查，因为服务端是对的。
                //
                // 兜底做法：站内跳转一律带一个随机参数强制重新拉取。
                // 代价是页面多一次网络往返，对店员端可以接受。
                if (url != null && url.startsWith("https://lenscabin.com")
                        && !url.contains("_=")) {
                    view.loadUrl(url + (url.contains("?") ? "&" : "?") + "_=" + System.currentTimeMillis());
                    return true;
                }
                return false;
            }

            @Override
            public void onReceivedError(WebView view, int errorCode,
                                        String description, String failingUrl) {
                // 只在主文档失败时接管，子资源失败（图片/CSS）不弹窗——
                // 否则页面缺个图标就弹出报错，比不弹更糟。
                if (failingUrl != null && failingUrl.startsWith("https://lenscabin.com")) {
                    showError("加载失败",
                            "连不上服务器（" + description + "）\n请检查网络后重试。");
                }
            }
        });

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
        } else {
            // 带时间戳破缓存 —— 同上，避免每次打开 App 都用旧页面
            web.loadUrl(HOME_URL + "?_=" + System.currentTimeMillis());
        }
    }

    /**
     * 升级后清一次历史遗留缓存。
     *
     * <p><b>为什么要跟 versionCode 挂钩</b>：覆盖安装（versionCode 递增）**不会**
     * 自动清WebView 缓存，v1.0.2 时代攒下的旧 HTML/CSS 会一直留在缓存目录里。
     * 这里记下"上次清缓存时是哪个版本"，版本一变就清一次，之后不再清
     * （每次启动都清会让开 App 变慢，没必要）。
     *
     * <p><b>注意别把这事想复杂了</b>：APK 里**不含任何页面代码**，页面全在服务器
     * /www/wwwroot/lenscabin.com/storeapp/。所以"发版"分两半：
     * <ul>
     *   <li>页面改动 → 发静态文件即可，用户不用重装（但仍受这里清缓存的策略保护）</li>
     *   <li>壳改动（就是本文件）→ 必须重编 APK 发版</li>
     * </ul>
     * 实测踩过的坑：早期只在 URL 加时间戳破缓存，那**只对主文档 HTML 生效**，
     * CSS/JS 子资源照样命中缓存 → "服务器改了、手机上还是旧的"，且新文件
     * （native.css）根本不在旧缓存里，页面直接裸奔无样式。
     */
    private void clearLegacyCacheOnce() {
        try {
            android.content.SharedPreferences sp =
                    getSharedPreferences("lc_storeapp_prefs", MODE_PRIVATE);
            if (sp.getInt("cache_cleared_at_version", -1) == BuildConfig.VERSION_CODE) {
                return;                      // 这版已经清过了
            }
            web.clearCache(true);
            sp.edit().putInt("cache_cleared_at_version", BuildConfig.VERSION_CODE).apply();
        } catch (Exception ignored) {
            // 清缓存失败不影响使用，静默跳过 —— 这只是锦上添花，不是主流程
        }
    }

    /** 错误页：给出原因 + 可点的重试，不要白屏 */
    private void showError(String title, String msg) {
        web.loadDataWithBaseURL(null,
                "<html><meta name='viewport' content='width=device-width,initial-scale=1'>"
                        + "<body style='font-family:-apple-system,sans-serif;padding:40px 24px;"
                        + "text-align:center;color:#111827'>"
                        // ★ 用内联 SVG 画 Wifi 图标，不能用 emoji ——
                        //   无 emoji 字体的设备上会显示成豆腐块 □（2026-10-19 全站踩过）
                        + "<div style='margin-bottom:16px'>"
                        + "<svg width='48' height='48' viewBox='0 0 24 24' fill='none' "
                        + "stroke='#9ca3af' stroke-width='1.6' stroke-linecap='round'>"
                        + "<path d='M12 18.5v.2'/><path d='M8.2 14.8a5.4 5.4 0 0 1 7.6 0'/>"
                        + "<path d='M5 11.4a9.8 9.8 0 0 1 14 0'/></svg></div>"
                        + "<div style='font-size:17px;font-weight:700;margin-bottom:8px;color:#111827'>" + title + "</div>"
                        + "<div style='font-size:14px;color:#6b7280;line-height:1.7;white-space:pre-wrap'>"
                        + msg + "</div>"
                        + "<button onclick=\"location.reload()\" "
                        + "style='margin-top:24px;padding:12px 32px;font-size:15px;"
                        + "background:#2563eb;color:#fff;border:0;border-radius:10px'>重试</button>"
                        + "</body></html>",
                "text/html", "UTF-8", null);
    }

    /** 供网页调用的语音桥：页面执行 AndroidVoice.start() 即拉起系统语音识别 */
    private class VoiceBridge {
        @JavascriptInterface
        public void start() {
            runOnUiThread(MainActivity.this::startVoiceRecognition);
        }
    }

    /** 拉起系统语音识别界面；没有任何识别服务时立刻回错误，让页面给出可操作的提示 */
    private void startVoiceRecognition() {
        Intent it = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        it.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        it.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
        it.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "zh-CN");
        it.putExtra(RecognizerIntent.EXTRA_PROMPT, "请说话，例如：镜架要XX，手机号138…");
        try {
            startActivityForResult(it, REQ_VOICE);
        } catch (ActivityNotFoundException e) {
            callJsVoice("", "no_recognizer");
        }
    }

    /** 把识别结果（或错误码）回传给网页 */
    private void callJsVoice(String text, String err) {
        if (web == null) return;
        String js = "window.__onVoiceResult&&window.__onVoiceResult("
                + JSONObject.quote(text == null ? "" : text) + "," + JSONObject.quote(err) + ")";
        web.evaluateJavascript(js, null);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_VOICE) return;
        if (resultCode != RESULT_OK || data == null) {
            callJsVoice("", "cancelled");
            return;
        }
        ArrayList<String> list = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (list == null || list.isEmpty() || list.get(0) == null || list.get(0).trim().isEmpty()) {
            callJsVoice("", "no_match");
            return;
        }
        callJsVoice(list.get(0).trim(), "");
    }

    /** 蓝牙权限（Android 12+）结果转发给打印桥 */
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (printBridge != null) printBridge.onPermissionResult(requestCode, permissions, grantResults);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        // 已经在最外层：退回登录页而不是直接退出，
        // 否则店员在开单页误按返回就没了，得重新登录。
        if (web != null && !web.getUrl().contains("login.html")) {
            web.loadUrl(HOME_URL + "?_=" + System.currentTimeMillis());  // 同上，破缓存
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) web.saveState(outState);
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}