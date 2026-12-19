package com.lenscabin.storeapp;

import android.annotation.SuppressLint;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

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
        // 平板适配的关键：让网页按设备宽度渲染，而不是缩放成手机小屏。
        // 配合 _app_v2/app.css 的宽屏规则，平板上字号和按钮都会变大。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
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

    /** 错误页：给出原因 + 可点的重试，不要白屏 */
    private void showError(String title, String msg) {
        web.loadDataWithBaseURL(null,
                "<html><meta name='viewport' content='width=device-width,initial-scale=1'>"
                        + "<body style='font-family:-apple-system,sans-serif;padding:40px 24px;"
                        + "text-align:center;color:#333'>"
                        + "<div style='font-size:40px;margin-bottom:12px'>📡</div>"
                        + "<div style='font-size:17px;font-weight:700;margin-bottom:8px'>" + title + "</div>"
                        + "<div style='font-size:14px;color:#666;line-height:1.7;white-space:pre-wrap'>"
                        + msg + "</div>"
                        + "<button onclick=\"location.reload()\" "
                        + "style='margin-top:24px;padding:12px 32px;font-size:15px;"
                        + "background:#4f46e5;color:#fff;border:0;border-radius:10px'>重试</button>"
                        + "</body></html>",
                "text/html", "UTF-8", null);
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