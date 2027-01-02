package com.lenscabin.storeapp;

import android.annotation.SuppressLint;
import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.provider.MediaStore;
import android.speech.RecognizerIntent;
import android.widget.FrameLayout;
import android.widget.ProgressBar;

import androidx.core.content.FileProvider;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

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
    /** 网页 <input type=file> 的文件选择请求码（v1.0.9） */
    private static final int REQ_FILE = 1002;
    /** 拍照前申请相机权限的请求码（v1.0.11） */
    private static final int REQ_PERM_CAMERA = 1003;

    /** 文件选择回调：WebView 靠它在网页里触发 change 事件 */
    private ValueCallback<Uri[]> filePathCallback;
    /** 拍照时相机写入的目标 Uri（用 MediaStore 建，不需要 FileProvider） */
    private Uri cameraOutUri;
    /** 本次 <input type=file> 允许的 MIME（授权回调后要接着用它弹选择器） */
    private String[] pendingMimes;
    /** 本次是否允许多选 */
    private boolean pendingMultiple;

    // =============================================================
    // v1.0.13：跟加工厂端对齐的三件事
    //------------------------------------------------------------
    // 1) 上传前压缩：店员拍镜框/验光单也是三四兆的原图，压到 200~400KB 再传；
    // 2) 下拉刷新 + 顶部进度条：店员看单子的第一动作也是往下拉；
    // 3) 版本自检：壳改了必须重装，店员不会自己来找新版本。
    // =============================================================

    /** 上传前压缩的长边上限、JPEG 质量（和加工厂端同一套参数，别各调各的） */
    private static final int MAX_EDGE = 1600;
    private static final int JPEG_QUALITY = 85;

    /** 版本清单（静态 json），发新版时改它 */
    private static final String VERSION_JSON = "https://lenscabin.com/apk/storeapp-version.json";

    /** 下拉刷新容器：WebView 自己没有这个手势 */
    private SwipeRefreshLayout swipe;
    /** 网页真实滚动偏移；WebView.getScrollY() 对网页内容滚动恒为 0，不能作为判据 */
    private volatile int webScrollY = 0;
    /**
     * 安装网页滚动监听并立即回报当前位置（幂等）。
     * 同时覆盖 window 滚动与旧壳 .scroll / .sh-list 等内部滚动容器；
     * 只有真实滚到顶（<=2px）才允许下拉刷新，中途反向回划不会误触 reload。
     */
    private static final String SCROLL_SYNC_JS =
        "(function(){" +
        "if(!window.__lcScrollBridgeInstalled){" +
          "window.__lcScrollBridgeInstalled=true;" +
          "function topOf(el){" +
            "var y=window.pageYOffset||document.documentElement.scrollTop||document.body.scrollTop||0;" +
            "var n=el;" +
            "while(n&&n!==document.body&&n!==document.documentElement){" +
              "var st=n.scrollTop||0;" +
              "if(st>0){y=Math.max(y,st);break;}" +
              "n=n.parentElement;" +
            "}" +
            "if(y<=0){" +
              "var c=document.querySelector('.scroll,.sh-list,.sheet .bd');" +
              "if(c&&(c.scrollTop||0)>0)y=Math.max(y,c.scrollTop);" +
            "}" +
            "return Math.round(y);" +
          "}" +
          "function report(e){" +
            "if(window.LCScroll&&window.LCScroll.onScroll)window.LCScroll.onScroll(topOf(e&&e.target));" +
          "}" +
          "window.addEventListener('scroll',report,true);" +
          "document.addEventListener('touchstart',report,true);" +
          "document.addEventListener('touchmove',report,true);" +
          "document.addEventListener('touchend',report,true);" +
        "}" +
        "var y=window.pageYOffset||document.documentElement.scrollTop||document.body.scrollTop||0;" +
        "var c=document.querySelector('.scroll,.sh-list,.sheet .bd');" +
        "if(c&&(c.scrollTop||0)>y)y=c.scrollTop;" +
        "if(window.LCScroll&&window.LCScroll.onScroll)window.LCScroll.onScroll(Math.round(y));" +
        "})();";
    /** 顶部 3dp 加载进度条 */
    private ProgressBar progress;

    // 待办提醒（v1.0.13）：页面用「token 存 localStorage + Authorization: Bearer」鉴权，
    // 壳里不能直接读 localStorage，只能让页面返回一次 token 再自己请求。
    private static final String TODO_API = "https://lenscabin.com/merchant/api/app/todo";
    private static final String TODO_PAGE = "https://lenscabin.com/storeapp/todo.html";
    private static final long POLL_MS = 60_000L;
    /** 后台（切走/锁屏但进程还在）降频：还在提醒，但不至于每分钟醒一次 */
    private static final long POLL_BG_MS = 180_000L;
    private static final String CH_TODO = "store_todo";
    private static final int REQ_PERM_NOTIF = 1004;
    private static final int NID_TODO = 2001;

    /** 上一次看到的待办总数。-1 = 还没基线（刚开 App），只记不喊 */
    private volatile int lastTodo = -1;

    /** 否则 onPause 一停，提醒就只在「人正看着 App」时响，等于没提醒 */
    private volatile boolean foreground = false;

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            pollTodo();
            ui.postDelayed(this, foreground ? POLL_MS : POLL_BG_MS);
        }
    };

    /** 解码/缩放原图必须离开主线程，否则拍照后界面会卡住 */
    private final java.util.concurrent.ExecutorService io =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        web = new WebView(this);

        // =============================================================
        // v1.0.13 布局：顶部 3dp 进度条 + 下拉刷新包住 WebView
        //------------------------------------------------------------
        // 原先是 setContentView(web)。WebView 本身不支持下拉刷新，
        // 而店员想刷新订单/待办时的第一动作就是往下拉 —— 拉不动只能杀进程重开。
        // 顶部再加一条细进度，网络慢时不至于对着白屏不知道在不在转。
        // =============================================================
        FrameLayout root = new FrameLayout(this);
        // 只有页面真正滚到顶部才允许下拉刷新。
        // 坑（2027-01-02-09）：WebView.getScrollY() 对网页内容滚动恒为 0，
        // 旧判据等于没生效，长列表滑到一半反向回划仍会误触 reload；
        // 改由网页 JS 桥回报真实 scrollTop（含内部滚动容器），见 SCROLL_SYNC_JS。
        swipe = new SwipeRefreshLayout(this) {
            @Override
            public boolean canChildScrollUp() {
                return webScrollY > 2;
            }
        };
        swipe.addView(web, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        swipe.setColorSchemeColors(0xFF2563EB);        // 店员端品牌蓝
        swipe.setOnRefreshListener(() -> web.reload());
        web.addJavascriptInterface(new ScrollBridge(), "LCScroll");

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
        plp.gravity = Gravity.TOP;
        progress.setLayoutParams(plp);
        progress.setMax(100);
        progress.setProgress(0);

        root.addView(swipe, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(progress);
        setContentView(root);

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
        // ★ 文件选择（2026-11-24 v1.0.9）
        //------------------------------------------------------------
        // 为什么必须有它：网页里 `<input type="file">` 只有在壳实现了
        // WebChromeClient.onShowFileChooser 时才会弹选择器；没实现时
        // 点击完全静默（v1.0.6 就是这种状态），于是「拍照 / 上传图片 /
        // 上传文档(PDF/Excel)」在真机上全是死按钮 —— 商品上架拿不到图片。
        // 这里：图片/视频走 ACTION_GET_CONTENT，另挂一个 ACTION_IMAGE_CAPTURE
        // 作为「拍照」选项（相机写入 MediaStore 建的 Uri，避开 FileProvider）。
        // 不申请存储权限：API 29+ 通过 MediaStore 插入图片不需要。
        // =============================================================
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (progress == null) return;
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);   // 上一次没回收，先兜底
                    filePathCallback = null;
                }
                filePathCallback = callback;
                cameraOutUri = null;
                pendingMimes = mimeTypes(params == null ? null : params.getAcceptTypes());
                pendingMultiple = params != null && params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE;
                // v1.0.11：清单里声明了 CAMERA 但运行时没授权时，华为相机被拉起后
                // 会立刻退出（真机实测：光标一闪就回网页）。所以先要权限，再弹选择器。
                if (wantsCamera(pendingMimes)
                        && checkSelfPermission(Manifest.permission.CAMERA)
                        != PackageManager.PERMISSION_GRANTED) {
                    try {
                        requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_PERM_CAMERA);
                        return true;
                    } catch (Exception ignored) {
                        // 要权限失败就退化成「只有文件」的选择器
                    }
                }
                launchFileChooser();
                return true;
            }
        });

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
            public void onPageFinished(WebView view, String url) {
                // 下拉刷新的圈必须收掉，否则拉一下就永远转下去
                if (swipe != null) swipe.setRefreshing(false);
                // 新文档重建了 window，重新安装滚动监听并回报初始位置
                syncSwipeEnabled();
                if (progress != null) progress.setVisibility(View.GONE);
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

        // 进程被杀之后点通知进来：onNewIntent 不会触发，得在首屏就把待办页顶上去
        Intent fromLaunch = getIntent();
        if (fromLaunch != null && "todo".equals(fromLaunch.getStringExtra("open"))) {
            web.loadUrl(TODO_PAGE + "?_=" + System.currentTimeMillis());
        }

        // v1.0.13：启动就问一次有没有新包
        checkUpdate();
        // 待办提醒要通知权限（Android 13+ 必须运行时申请，否则通知被静默拦掉）
        requestNotificationPermissionIfNeeded();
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
    /** 向网页注入滚动监听；真实 scrollTop 由 ScrollBridge 回报后决定 swipe 是否放行 */
    private void syncSwipeEnabled() {
        if (web != null) {
            web.evaluateJavascript(SCROLL_SYNC_JS, null);
        }
    }

    /** 网页 → 原生：真实滚动位置；只有滚到顶（<=2px）才开启下拉刷新 */
    private class ScrollBridge {
        @JavascriptInterface
        public void onScroll(final int y) {
            webScrollY = y;
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (swipe != null) swipe.setEnabled(y <= 2);
                }
            });
        }
    }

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

    /** 把 accept 属性（image/*、.pdf、spreadsheet 等）翻译成 Android MIME 列表 */
    private String[] mimeTypes(String[] accept) {
        if (accept == null || accept.length == 0) return null;
        List<String> out = new ArrayList<>();
        for (String raw : accept) {
            if (raw == null) continue;
            String a = raw.trim().toLowerCase();
            if (a.isEmpty()) continue;
            if (a.startsWith("image/") || a.endsWith(".jpg") || a.endsWith(".jpeg")
                    || a.endsWith(".png") || a.endsWith(".heic")) {
                addOnce(out, "image/*");
            } else if (a.startsWith("video/") || a.endsWith(".mp4") || a.endsWith(".mov")) {
                addOnce(out, "video/*");
            } else if (a.contains("spreadsheetml") || a.endsWith(".xlsx")) {
                addOnce(out, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            } else if (a.contains("ms-excel") || a.endsWith(".xls")) {
                addOnce(out, "application/vnd.ms-excel");
            } else if (a.contains("csv") || a.endsWith(".csv")) {
                addOnce(out, "text/csv");
            } else if (a.contains("pdf") || a.endsWith(".pdf")) {
                addOnce(out, "application/pdf");
            }
        }
        return out.isEmpty() ? null : out.toArray(new String[0]);
    }

    private void addOnce(List<String> list, String mime) {
        if (!list.contains(mime)) list.add(mime);
    }

    /** 建一个相机可写的图片 Uri（API 29+ 走 MediaStore 不需要存储权限） */
    private Uri createImageUri() {
        try {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Images.Media.DISPLAY_NAME,
                    "lc_" + System.currentTimeMillis() + ".jpg");
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            return getContentResolver()
                    .insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
        } catch (Exception e) {
            return null;   // 建不出来就只走「文件/相册」入口
        }
    }

    /** 这次选择的 accept 里是否可能要拍照（没给 accept 时按图片处理） */
    private boolean wantsCamera(String[] mimes) {
        if (mimes == null || mimes.length == 0) return true;
        for (String m : mimes) {
            if (m == null) continue;
            if (m.startsWith("image/") || m.equals("*/*")) return true;
        }
        return false;
    }

    /**
     * 弹「文件 / 相机」选择器。
     * 相机那一条挂 EXTRA_INITIAL_INTENTS，写入 MediaStore 建的 Uri，避开 FileProvider。
     */
    private void launchFileChooser() {
        Intent content = new Intent(Intent.ACTION_GET_CONTENT);
        content.addCategory(Intent.CATEGORY_OPENABLE);
        content.setType("*/*");
        if (pendingMimes != null && pendingMimes.length > 0) {
            content.putExtra(Intent.EXTRA_MIME_TYPES, pendingMimes);
            content.setType(pendingMimes[0]);
        }
        if (pendingMultiple) {
            content.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }

        Intent chooser = Intent.createChooser(content, "选择照片或文件");
        try {
            Intent camera = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            cameraOutUri = createImageUri();
            if (cameraOutUri != null) {
                camera.putExtra(MediaStore.EXTRA_OUTPUT, cameraOutUri);
                // 必须给相机授写权限，否则相机拿不到 EXTRA_OUTPUT 的写权限会瞬间退出
                camera.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{camera});
            }
        } catch (Exception ignored) {
            // 没有相机 App 就只给「文件/相册」那一条，不影响选择
        }
        try {
            startActivityForResult(chooser, REQ_FILE);
        } catch (ActivityNotFoundException e) {
            ValueCallback<Uri[]> cb = filePathCallback;
            filePathCallback = null;
            if (cb != null) cb.onReceiveValue(null);
        }
    }

    /** dp → px（进度条高度 3dp） */
    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /**
     * 把一张图片压到长边 ≤ {@link #MAX_EDGE} 的 JPEG，写到 cacheDir/upload/，
     * 用 FileProvider 换成 content:// 交给网页（v1.0.13）。
     *
     * <p>店员拍镜框/验光单原图也是三四兆，压完通常 200~400KB。
     * 任何一步失败都原样返回原 Uri —— 宁可上传慢，也不能让店员点了拍照网页什么都没收到。
     */
    private Uri shrink(Uri src) {
        if (src == null) return null;
        try {
            String type = getContentResolver().getType(src);
            if (type != null && !type.startsWith("image/")) return src;   // PDF/Excel 原样给

            BitmapFactory.Options probe = new BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            try (java.io.InputStream in = getContentResolver().openInputStream(src)) {
                if (in == null) return src;
                BitmapFactory.decodeStream(in, null, probe);
            }
            int w = probe.outWidth, h = probe.outHeight;
            if (w <= 0 || h <= 0) return src;
            int longEdge = Math.max(w, h);
            if (longEdge <= MAX_EDGE && "image/jpeg".equals(probe.outMimeType)) return src;

            int sample = 1;
            while (longEdge / sample > MAX_EDGE * 2) sample *= 2;
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inSampleSize = sample;
            Bitmap bm;
            try (java.io.InputStream in = getContentResolver().openInputStream(src)) {
                if (in == null) return src;
                bm = BitmapFactory.decodeStream(in, null, opt);
            }
            if (bm == null) return src;

            bm = fitLongEdge(bm);
            bm = applyExifRotation(src, bm);

            java.io.File dir = new java.io.File(getCacheDir(), "upload");
            if (!dir.exists() && !dir.mkdirs()) return src;
            cleanOldShrunk(dir);
            java.io.File f = new java.io.File(dir, "up_" + System.currentTimeMillis() + ".jpg");
            try (java.io.OutputStream os = new java.io.FileOutputStream(f)) {
                bm.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, os);
            }
            bm.recycle();
            if (f.length() < 1024) {          // 压出空文件说明解码没成，退回原图
                f.delete();
                return src;
            }
            return FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
        } catch (Throwable t) {
            return src;
        }
    }

    private Bitmap fitLongEdge(Bitmap bm) {
        int w = bm.getWidth(), h = bm.getHeight();
        int longEdge = Math.max(w, h);
        if (longEdge <= MAX_EDGE) return bm;
        float r = MAX_EDGE / (float) longEdge;
        Bitmap out = Bitmap.createScaledBitmap(bm, Math.round(w * r), Math.round(h * r), true);
        if (out != bm) bm.recycle();
        return out;
    }

    /**
     * 按 EXIF 把照片转正。手机竖拍的像素常常是横着存的，只标一个 90°；
     * 不转正直接重编码会把标记丢掉，上传上去就是一张躺着的照片。
     */
    private Bitmap applyExifRotation(Uri src, Bitmap bm) {
        try (java.io.InputStream in = getContentResolver().openInputStream(src)) {
            if (in == null) return bm;
            android.media.ExifInterface ex = new android.media.ExifInterface(in);
            int o = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL);
            int deg;
            if (o == android.media.ExifInterface.ORIENTATION_ROTATE_90) deg = 90;
            else if (o == android.media.ExifInterface.ORIENTATION_ROTATE_180) deg = 180;
            else if (o == android.media.ExifInterface.ORIENTATION_ROTATE_270) deg = 270;
            else return bm;
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.postRotate(deg);
            Bitmap r = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
            if (r != bm) bm.recycle();
            return r;
        } catch (Throwable t) {
            return bm;
        }
    }

    /** 删掉相机写进相册的原图：压缩图已替代它，别在店员相册里堆一地商品照 */
    private void deleteQuietly(Uri u) {
        try {
            getContentResolver().delete(u, null, null);
        } catch (Throwable ignored) {
        }
    }

    /** 清掉一天前的压缩图，避免缓存越攒越大 */
    private void cleanOldShrunk(java.io.File dir) {
        try {
            long cutoff = System.currentTimeMillis() - 24L * 3600_000L;
            java.io.File[] fs = dir.listFiles();
            if (fs == null) return;
            for (java.io.File f : fs) {
                if (f.isFile() && f.lastModified() < cutoff) f.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    // =============================================================
    // v1.0.13：版本自检
    //------------------------------------------------------------
    // 壳改了只能靠重装，而店员不会自己来找新版本。
    // 服务器 /apk/storeapp-version.json 写最新 versionCode，启动比一下，
    // 比它小就提示「去下载」。点过「稍后」的同一版不再拦人。
    // =============================================================

    private void checkUpdate() {
        new Thread(() -> {
            String body = httpGet(VERSION_JSON, null);
            if (body == null) return;
            try {
                JSONObject j = new JSONObject(body);
                final int vc = j.optInt("versionCode", 0);
                if (vc <= BuildConfig.VERSION_CODE) return;
                final String ver = j.optString("versionName", "");
                final String note = j.optString("note", "");
                final String url = j.optString("url", "");
                if (url.isEmpty()) return;
                int skipped = getSharedPreferences("lc_storeapp_prefs", MODE_PRIVATE)
                        .getInt("skip_version", 0);
                if (skipped == vc) return;
                ui.post(() -> askUpdate(vc, ver, note, url));
            } catch (Throwable ignored) {
            }
        }).start();
    }

    private void askUpdate(int vc, String ver, String note, String url) {
        try {
            new android.app.AlertDialog.Builder(this)
                    .setTitle("有新版本 v" + ver)
                    .setMessage(note.isEmpty() ? "建议更新到最新版本。" : note)
                    .setPositiveButton("去下载", (d, w) -> {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                        } catch (Throwable ignored) {
                        }
                    })
                    .setNegativeButton("稍后", (d, w) -> getSharedPreferences("lc_storeapp_prefs", MODE_PRIVATE)
                            .edit().putInt("skip_version", vc).apply())
                    .show();
        } catch (Throwable ignored) {
        }
    }

    private String httpGet(String url, String token) {
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("Accept", "application/json");
            if (token != null && !token.isEmpty()) {
                c.setRequestProperty("Authorization", "Bearer " + token);
            }
            if (c.getResponseCode() != 200) return null;
            try (java.io.InputStream in = c.getInputStream()) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[2048];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                return bo.toString("UTF-8");
            }
        } catch (Throwable t) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // =============================================================
    // v1.0.13：待办提醒
    //------------------------------------------------------------
    // 店员最怕「有单要发货/有顾客来取镜/有退款要审，却没人看手机」。
    // 只在 App 前台时每 60 秒问一次 /merchant/api/app/todo（页面同一个接口，
    // 四类计数：待发货 / 待取镜 / 待加工 / 退款待审），总数变多才响一声。
    // 这是刻意不做成推送的：国内没有可用的免费推送通道，厂商通道要各家 SDK + 审核。
    // =============================================================

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        ui.removeCallbacks(pollTask);
        ui.postDelayed(pollTask, 2000);   // 首轮稍等，别和页面首屏抢带宽
    }

    @Override
    protected void onPause() {
        // 刻意不 removeCallbacks：店员锁屏干活的时候才最需要提醒，
        // 停掉等于「人在看的时候才提醒」。改成把间隔拉到 3 分钟。
        foreground = false;
        super.onPause();
    }

    /** 点通知进来：直接落待办页 */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && "todo".equals(intent.getStringExtra("open")) && web != null) {
            web.loadUrl(TODO_PAGE + "?_=" + System.currentTimeMillis());
        }
    }

    /**
     * 问一次待办数。token 在页面的 localStorage 里（key 是 lc_app_token），
     * 壳读不到 localStorage，只能让页面把这个字符串返回出来，再自己带 Bearer 请求。
     * 未登录（token 为空/请求失败）就静默，不打扰人。
     */
    private void pollTodo() {
        if (web == null) return;
        try {
            web.evaluateJavascript(
                    "(function(){try{return localStorage.getItem('lc_app_token')||''}catch(e){return ''}})()",
                    value -> {
                        String token = value == null ? "" : value.replace("\"", "").trim();
                        if (token.isEmpty() || "null".equals(token)) {
                            lastTodo = -1;      // 没登录：清基线，等登录后自然恢复
                            return;
                        }
                        new Thread(() -> doPollTodo(token)).start();
                    });
        } catch (Throwable ignored) {
        }
    }

    private void doPollTodo(String token) {
        String body = httpGet(TODO_API, token);
        if (body == null) return;
        try {
            JSONObject j = new JSONObject(body);
            if (!j.optBoolean("success", false)) return;
            JSONObject c = j.optJSONObject("counts");
            if (c == null) return;
            final int delivery = c.optInt("pendingDelivery", 0);
            final int pickup = c.optInt("readyPickup", 0);
            final int process = c.optInt("pendingProcess", 0);
            final int refund = c.optInt("refundReview", 0);
            final int now = delivery + pickup + process + refund;
            final int delta;
            synchronized (MainActivity.this) {
                if (lastTodo < 0) {          // 首次只记基线，不喊
                    lastTodo = now;
                    return;
                }
                delta = now - lastTodo;
                lastTodo = now;
            }
            if (delta > 0) {
                ui.post(() -> notifyTodo(delta, delivery, pickup, process, refund));
            }
        } catch (Throwable ignored) {
        }
    }

    /** 本地通知：只报「多了几件」，并且说清是哪一类，别让店员点开才发现是退款 */
    private void notifyTodo(int delta, int delivery, int pickup, int process, int refund) {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                android.app.NotificationChannel ch = new android.app.NotificationChannel(
                        CH_TODO, "待办提醒", android.app.NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("有订单要发货、顾客要取镜、退款要审时提醒");
                ch.enableVibration(true);
                nm.createNotificationChannel(ch);
            }
            StringBuilder sb = new StringBuilder();
            if (delivery > 0) sb.append("待发货 ").append(delivery).append(" · ");
            if (pickup > 0) sb.append("待取镜 ").append(pickup).append(" · ");
            if (process > 0) sb.append("待加工 ").append(process).append(" · ");
            if (refund > 0) sb.append("退款待审 ").append(refund).append(" · ");
            String detail = sb.length() >= 3 ? sb.substring(0, sb.length() - 3) : "点开看待办";
            Intent it = new Intent(this, MainActivity.class)
                    .putExtra("open", "todo")
                    .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(this, 0, it,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT
                            | android.app.PendingIntent.FLAG_IMMUTABLE);
            androidx.core.app.NotificationCompat.Builder b =
                    new androidx.core.app.NotificationCompat.Builder(this, CH_TODO);
            b.setSmallIcon(R.drawable.ic_stat_todo)
                    .setContentTitle("新增 " + delta + " 件待办")
                    .setContentText(detail)
                    .setStyle(new androidx.core.app.NotificationCompat.BigTextStyle().bigText(detail))
                    .setAutoCancel(true)
                    .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
                    .setDefaults(androidx.core.app.NotificationCompat.DEFAULT_VIBRATE)
                    .setContentIntent(pi);
            nm.notify(NID_TODO, b.build());
        } catch (Throwable ignored) {
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_PERM_NOTIF);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQ_FILE) {
            // 先把回调摘下来：压缩要几百毫秒，这期间不能让别的事件再摸它
            final ValueCallback<Uri[]> cb = filePathCallback;
            filePathCallback = null;
            if (cb == null) return;

            final Uri[] picked;
            if (resultCode != RESULT_OK) {
                picked = null;
            } else if (data != null && data.getClipData() != null) {
                // 多选：逐个取，最多 10 个（和后端参考图上限对齐）
                int n = Math.min(data.getClipData().getItemCount(), 10);
                picked = new Uri[n];
                for (int i = 0; i < n; i++) {
                    picked[i] = data.getClipData().getItemAt(i).getUri();
                }
            } else if (data != null && data.getData() != null) {
                picked = new Uri[]{data.getData()};
            } else if (cameraOutUri != null) {
                picked = new Uri[]{cameraOutUri};   // 相机只回 Uri，内容已写进 MediaStore
            } else {
                picked = null;
            }
            final Uri camUri = cameraOutUri;    // 相机刚写进相册的原图，压缩成功后要删掉
            cameraOutUri = null;

            if (picked == null || picked.length == 0) {
                cb.onReceiveValue(null);
                return;
            }

            // v1.0.13：压缩后再交给网页。必须压完一次性回调 ——
            // 网页 input 的 change 只触发一次，先给原图再换等于没换。
            io.execute(() -> {
                Uri[] out = new Uri[picked.length];
                boolean shrunk = false;
                for (int i = 0; i < picked.length; i++) {
                    out[i] = shrink(picked[i]);
                    if (out[i] != null && !out[i].equals(picked[i])) shrunk = true;
                }
                if (shrunk && camUri != null) deleteQuietly(camUri);
                ui.post(() -> cb.onReceiveValue(out));
            });
            return;
        }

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

    /** 权限结果：蓝牙交给打印桥，相机权限用来决定选择器里的「相机」是否挂上 */
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (printBridge != null) printBridge.onPermissionResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERM_CAMERA && filePathCallback != null) {
            launchFileChooser();   // 允许或拒绝都继续，只是拒绝时相机那条可能拉不起来
        }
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
        io.shutdownNow();                  // 压缩线程别在 Activity 销毁后还攥着 Bitmap
        ui.removeCallbacks(pollTask);
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}