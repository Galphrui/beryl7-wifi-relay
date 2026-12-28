package com.ralprong.mmtportal;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 统一管理台 Android 客户端 v2（原生界面）：
 * 原生登录、首页（快捷启动 + 服务入口）、运行状态、模式切换、节点监控、设置；
 * 仅第三方页面（LuCI / 官方插件 / noVNC / GT远程开机 / 子路由器 / 博客等）使用应用内原生工具栏 + WebView。
 */
public class MainActivity extends Activity {
    static final String APP_VERSION = "2.5";
    static final int TAB_HOME = 0;
    static final int TAB_STATUS = 1;
    static final int TAB_ROUTERS = 2;
    static final int TAB_MODES = 3;
    static final int TAB_MONITOR = 4;
    static final int TAB_SETTINGS = 5;
    private static final String[] TAB_LABELS = {"首页", "状态", "软路由", "模式", "监控", "设置"};
    private static final int[] TAB_ICONS = {
            R.drawable.ic_nav_home, R.drawable.ic_nav_status, R.drawable.ic_nav_router,
            R.drawable.ic_nav_mode, R.drawable.ic_nav_monitor, R.drawable.ic_nav_settings
    };

    private static final int REQ_FILE = 1001;
    private static final int REQ_WRITE = 1002;
    private static final int REQ_LOCATION = 1003;

    interface JsonCb {
        void onDone(JSONObject data, String error, int code);
    }

    interface ResCb {
        void onDone(boolean ok, String message);
    }

    Prefs prefs;
    WifiHelper wifi;
    DeviceStore devices;
    SecretStore secrets;
    final Handler main = new Handler(Looper.getMainLooper());
    final ExecutorService io = Executors.newCachedThreadPool();

    String baseUrl = "";
    String cookie = "";
    JSONObject config;
    JSONObject status;
    String meUser = "";
    boolean loggedIn = false;
    boolean destroyed = false;
    long lastStatusAt = 0;
    int currentTab = TAB_HOME;
    boolean connectInFlight = false;
    /** 门户不可达时的离线模式：主壳可用，软路由页仍可管理本地设备。 */
    boolean portalOffline = false;
    String portalOfflineLog = "";

    // ---------------- root layers ----------------
    private FrameLayout root;
    private View shellLayer;
    private FrameLayout connectLayer;
    private FrameLayout viewerLayer;

    // ---------------- connect layer ----------------
    private View splashView;
    private View loginView;
    private View errorView;
    private TextView splashDetail;
    private EditText loginServer;
    private EditText loginPw;
    private CheckBox loginAuto;
    private TextView loginError;
    private TextView loginBtn;
    private TextView loginWifiLine;
    private ProgressBar loginPb;
    private boolean loginBusy = false;
    private TextView errorTitle;
    private TextView errorDetail;

    // ---------------- shell ----------------
    private LinearLayout shellRoot;
    private TextView topTitle;
    private TextView topSub;
    private TextView wifiChip;
    private ProgressBar topProgress;
    private FrameLayout tabContent;
    private final ImageView[] navIcons = new ImageView[6];
    private final TextView[] navLabels = new TextView[6];
    private final View[] navIndicators = new View[6];
    private final TabPage[] pages = new TabPage[6];
    private final View[] pageViews = new View[6];
    private TabPage currentPage;

    // ---------------- viewer ----------------
    private WebView webView;
    private ProgressBar viewerProgress;
    private TextView viewerTitle;
    private ImageButton viewerBack;
    private boolean mainFrameError = false;
    private ValueCallback<Uri[]> filePathCallback;
    private PendingDownload pendingDownload;
    private AlertDialog wifiDialog;

    private static class PendingDownload {
        final String url, userAgent, contentDisposition, mimetype;

        PendingDownload(String url, String userAgent, String contentDisposition, String mimetype) {
            this.url = url;
            this.userAgent = userAgent;
            this.contentDisposition = contentDisposition;
            this.mimetype = mimetype;
        }
    }

    // =====================================================================================
    // lifecycle
    // =====================================================================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        devices = new DeviceStore(this);
        secrets = new SecretStore(this);
        baseUrl = prefs.getServerUrl();
        cookie = prefs.getCookie();

        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);

        wifi = new WifiHelper(this, prefs.isWifiBind(), new WifiHelper.Listener() {
            @Override
            public void onWifiChanged() {
                updateWifiChip();
                if (pages[TAB_SETTINGS] instanceof SettingsPage) {
                    ((SettingsPage) pages[TAB_SETTINGS]).refreshWifi();
                }
            }
        });

        rebuildShell();
        buildConnectLayer();
        buildViewerLayer();

        wifi.start();
        updateWifiChip();
        startConnectFlow();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (root != null && shellLayer != null) {
            rebuildShell();
            updateWifiChip();
        }
        applyViewportOverride();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (wifi != null) {
            wifi.refresh();
        }
        updateWifiChip();
        if (currentTab == TAB_SETTINGS && pages[TAB_SETTINGS] instanceof SettingsPage) {
            ((SettingsPage) pages[TAB_SETTINGS]).refreshWifi();
        }
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        if (currentPage != null) {
            currentPage.onHidden();
        }
        io.shutdownNow();
        if (wifi != null) {
            wifi.stop();
        }
        if (webView != null) {
            try {
                webView.stopLoading();
                webView.setWebViewClient(null);
                webView.destroy();
            } catch (Exception ignored) {
            }
            webView = null;
        }
        super.onDestroy();
    }

    // =====================================================================================
    // shell (top bar + tab content + bottom nav)
    // =====================================================================================

    private int selectableBorderlessBg() {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
        return tv.resourceId;
    }

    private ImageButton iconButton(int res, String desc, int sizeDp, View.OnClickListener l) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(res);
        b.setContentDescription(desc);
        b.setBackgroundResource(selectableBorderlessBg());
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int pad = Ui.dp(this, 8);
        b.setPadding(pad, pad, pad, pad);
        b.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, sizeDp), Ui.dp(this, sizeDp)));
        b.setOnClickListener(l);
        return b;
    }

    int pageSidePadding() {
        int w = getResources().getDisplayMetrics().widthPixels;
        int maxW = Ui.dp(this, 980);
        return Math.max(0, (w - maxW) / 2) + Ui.dp(this, 14);
    }

    int gridColumns() {
        int w = getResources().getDisplayMetrics().widthPixels;
        int contentW = Math.min(w, Ui.dp(this, 980)) - Ui.dp(this, 28);
        return contentW >= Ui.dp(this, 600) ? 2 : 1;
    }

    private void rebuildShell() {
        if (currentPage != null) {
            currentPage.onHidden();
        }
        if (shellLayer != null) {
            root.removeView(shellLayer);
        }
        shellLayer = buildShellView();
        root.addView(shellLayer, 0);
        for (int i = 0; i < 6; i++) {
            pages[i] = null;
            pageViews[i] = null;
        }
        pages[TAB_HOME] = new HomePage(this);
        pages[TAB_STATUS] = new StatusPage(this);
        pages[TAB_ROUTERS] = new RoutersPage(this);
        pages[TAB_MODES] = new ModesPage(this);
        pages[TAB_MONITOR] = new MonitorPage(this);
        pages[TAB_SETTINGS] = new SettingsPage(this);
        for (int i = 0; i < 6; i++) {
            pageViews[i] = pages[i].build();
            if (config != null) {
                pages[i].onConfig(config);
            }
            if (status != null) {
                pages[i].onStatus(status);
            }
        }
        currentPage = null;
        if (loggedIn) {
            shellLayer.setVisibility(View.VISIBLE);
            showTab(currentTab, false);
        } else {
            shellLayer.setVisibility(View.GONE);
        }
    }

    private LinearLayout buildShellView() {
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(Ui.BG);
        shell.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- top bar ----
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(Ui.TOP);
        top.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 4), 0);
        top.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titles.setLayoutParams(tlp);
        topTitle = Ui.text(this, "统一管理台", 17f, Ui.TEXT, true);
        topTitle.setSingleLine(true);
        titles.addView(topTitle);
        topSub = Ui.text(this, "", 11f, Ui.MUTED, false);
        topSub.setSingleLine(true);
        topSub.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(topSub);
        top.addView(titles);

        wifiChip = Ui.text(this, "● WiFi …", 11.5f, Ui.MUTED, false);
        wifiChip.setSingleLine(true);
        wifiChip.setEllipsize(TextUtils.TruncateAt.END);
        wifiChip.setGravity(Gravity.CENTER_VERTICAL);
        wifiChip.setPadding(Ui.dp(this, 9), Ui.dp(this, 5), Ui.dp(this, 9), Ui.dp(this, 5));
        wifiChip.setBackground(Ui.pressable(this, Ui.PANEL, Ui.LINE, 1f, 14f));
        wifiChip.setMaxWidth(Ui.dp(this, 170));
        wifiChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showWifiDialog();
            }
        });
        LinearLayout.LayoutParams wclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wclp.rightMargin = Ui.dp(this, 4);
        top.addView(wifiChip, wclp);

        ImageButton refreshBtn = iconButton(R.drawable.ic_refresh, "刷新", 42, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (loggedIn) {
                    refreshAll(true);
                } else if (!connectInFlight) {
                    startConnectFlow();
                }
            }
        });
        top.addView(refreshBtn);
        shell.addView(top);

        topProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        topProgress.setIndeterminate(true);
        topProgress.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 2)));
        topProgress.setIndeterminateTintList(ColorStateList.valueOf(Ui.ACCENT));
        topProgress.setVisibility(View.GONE);
        shell.addView(topProgress);

        // ---- tab content ----
        tabContent = new FrameLayout(this);
        tabContent.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        shell.addView(tabContent);

        // ---- bottom nav ----
        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        shell.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1))));

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setBackgroundColor(Ui.TOP);
        nav.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 58)));
        for (int i = 0; i < 6; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
            item.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            item.setClickable(true);
            item.setBackgroundResource(selectableBorderlessBg());

            View ind = new View(this);
            GradientDrawable ig = new GradientDrawable();
            ig.setShape(GradientDrawable.RECTANGLE);
            ig.setCornerRadius(Ui.dp(this, 2));
            ig.setColor(Ui.ACCENT);
            ind.setBackground(ig);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 3));
            ilp.topMargin = Ui.dp(this, 4);
            item.addView(ind, ilp);
            navIndicators[i] = ind;

            ImageView iv = new ImageView(this);
            iv.setImageResource(TAB_ICONS[i]);
            LinearLayout.LayoutParams ivlp = new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22));
            ivlp.topMargin = Ui.dp(this, 4);
            item.addView(iv, ivlp);
            navIcons[i] = iv;

            TextView tv = Ui.text(this, TAB_LABELS[i], 10.5f, Ui.MUTED, false);
            tv.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tvlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tvlp.topMargin = Ui.dp(this, 1);
            item.addView(tv, tvlp);
            navLabels[i] = tv;

            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    switchTab(idx);
                }
            });
            nav.addView(item);
        }
        shell.addView(nav);
        return shell;
    }

    private void updateNav() {
        for (int i = 0; i < 6; i++) {
            boolean sel = i == currentTab;
            if (navIcons[i] != null) {
                navIcons[i].setColorFilter(sel ? Ui.ACCENT : Ui.MUTED);
            }
            if (navLabels[i] != null) {
                navLabels[i].setTextColor(sel ? Ui.ACCENT : Ui.MUTED);
            }
            if (navIndicators[i] != null) {
                navIndicators[i].setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
            }
        }
    }

    void switchTab(int idx) {
        if (idx < 0 || idx >= 6 || pages[idx] == null) {
            return;
        }
        if (idx == currentTab && currentPage == pages[idx]) {
            return;
        }
        if (currentPage != null) {
            currentPage.onHidden();
        }
        currentTab = idx;
        currentPage = pages[idx];
        tabContent.removeAllViews();
        tabContent.addView(pageViews[idx], new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        updateNav();
        currentPage.onShown();
    }

    private void showTab(int idx, boolean unused) {
        currentPage = null;
        currentTab = idx;
        if (pages[idx] != null) {
            currentPage = pages[idx];
            tabContent.removeAllViews();
            tabContent.addView(pageViews[idx], new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            updateNav();
            currentPage.onShown();
        }
    }

    // =====================================================================================
    // connect layer: splash / login / error
    // =====================================================================================

    private void buildConnectLayer() {
        connectLayer = new FrameLayout(this);
        connectLayer.setBackgroundColor(Ui.BG);
        connectLayer.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        connectLayer.setClickable(true);

        splashView = buildSplashView();
        loginView = buildLoginView();
        errorView = buildErrorView();
        loginView.setVisibility(View.GONE);
        errorView.setVisibility(View.GONE);
        connectLayer.addView(splashView);
        connectLayer.addView(loginView);
        connectLayer.addView(errorView);
        root.addView(connectLayer, 1);
    }

    private View buildSplashView() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Ui.BG);
        box.setPadding(Ui.dp(this, 28), Ui.dp(this, 28), Ui.dp(this, 28), Ui.dp(this, 28));
        box.setClickable(true);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher);
        box.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 72), Ui.dp(this, 72)));

        TextView title = Ui.text(this, "统一管理台", 24f, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = Ui.lpWithTop(12, this);
        tlp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(title, tlp);

        TextView sub = Ui.text(this, "正在连接统一管理平台…", 14f, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 8);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(sub, lp);

        ProgressBar pb = new ProgressBar(this);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34));
        plp.topMargin = Ui.dp(this, 20);
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        pb.setLayoutParams(plp);
        pb.setIndeterminateTintList(ColorStateList.valueOf(Ui.ACCENT));
        box.addView(pb);

        splashDetail = Ui.text(this, "", 12f, Ui.MUTED, false);
        splashDetail.setGravity(Gravity.CENTER);
        splashDetail.setLineSpacing(Ui.dp(this, 3), 1.0f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(this, 18);
        box.addView(splashDetail, dlp);
        return box;
    }

    private EditText makeInput(String value, String hint, boolean password) {
        EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        et.setTextColor(Ui.TEXT);
        et.setHintTextColor(Ui.DIM);
        et.setHint(hint);
        et.setText(value == null ? "" : value);
        if (password) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        } else {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        }
        et.setBackgroundTintList(ColorStateList.valueOf(Ui.ACCENT));
        return et;
    }

    private CheckBox makeCheck(String label, boolean checked) {
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        cb.setTextColor(Ui.TEXT);
        cb.setChecked(checked);
        cb.setButtonTintList(ColorStateList.valueOf(Ui.ACCENT));
        return cb;
    }

    private View buildLoginView() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFillViewport(true);
        int w = getResources().getDisplayMetrics().widthPixels;
        int side = Math.max(0, (w - Ui.dp(this, 460)) / 2) + Ui.dp(this, 16);
        sv.setPadding(side, Ui.dp(this, 20), side, Ui.dp(this, 24));
        sv.setClipToPadding(false);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        sv.addView(box, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 64), Ui.dp(this, 64));
        ilp.topMargin = Ui.dp(this, 14);
        ilp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(icon, ilp);

        TextView title = Ui.text(this, "统一管理台", 22f, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = Ui.lpWithTop(10, this);
        tlp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(title, tlp);

        TextView sub = Ui.text(this, "原生管理客户端 · 连接家中 WiFi 后登录", 12.5f, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = Ui.lpWithTop(4, this);
        slp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(sub, slp);

        LinearLayout card = Ui.card(this);
        LinearLayout.LayoutParams clp = Ui.lpWithTop(16, this);
        card.setLayoutParams(clp);

        card.addView(Ui.text(this, "平台地址（统一管理台 / 门户）", 12f, Ui.MUTED, false));
        loginServer = makeInput(baseUrl, "http://192.168.50.176:18080", false);
        card.addView(loginServer);

        TextView pwLabel = Ui.text(this, "访问密码", 12f, Ui.MUTED, false);
        card.addView(pwLabel, Ui.lpWithTop(10, this));
        loginPw = makeInput("", "门户访问密码", true);
        loginPw.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN)) {
                    attemptLogin();
                    return true;
                }
                return false;
            }
        });
        card.addView(loginPw);

        loginAuto = makeCheck("记住密码并自动登录", prefs.isAutoLogin());
        card.addView(loginAuto, Ui.lpWithTop(6, this));

        loginError = Ui.text(this, "", 12.5f, Ui.DANGER, false);
        loginError.setVisibility(View.GONE);
        card.addView(loginError, Ui.lpWithTop(4, this));

        loginBtn = Ui.button(this, "登 录", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        loginBtn.setLayoutParams(Ui.lpWithTop(8, this));
        loginBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                attemptLogin();
            }
        });
        card.addView(loginBtn);

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srlp = Ui.lpWithTop(8, this);
        statusRow.setLayoutParams(srlp);
        loginPb = new ProgressBar(this);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(Ui.dp(this, 16), Ui.dp(this, 16));
        pblp.rightMargin = Ui.dp(this, 6);
        loginPb.setLayoutParams(pblp);
        loginPb.setIndeterminateTintList(ColorStateList.valueOf(Ui.ACCENT));
        loginPb.setVisibility(View.GONE);
        statusRow.addView(loginPb);
        loginWifiLine = Ui.text(this, "", 11.5f, Ui.MUTED, false);
        loginWifiLine.setSingleLine(true);
        loginWifiLine.setEllipsize(TextUtils.TruncateAt.END);
        statusRow.addView(loginWifiLine, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(statusRow);

        box.addView(card);

        LinearLayout links = new LinearLayout(this);
        links.setOrientation(LinearLayout.HORIZONTAL);
        links.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams llp = Ui.lpWithTop(12, this);
        links.setLayoutParams(llp);

        TextView wifiBtn = Ui.smallButton(this, "WiFi 设置", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l1.rightMargin = Ui.dp(this, 6);
        wifiBtn.setLayoutParams(l1);
        wifiBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openWifiSettings();
            }
        });
        links.addView(wifiBtn);

        TextView recheck = Ui.smallButton(this, "重新检测服务器", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        recheck.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startConnectFlow();
            }
        });
        links.addView(recheck);
        box.addView(links);

        TextView hint = Ui.text(this, "默认地址 http://192.168.50.176:18080；密码与门户会话仅保存在本机应用私有存储。",
                11f, Ui.DIM, false);
        hint.setGravity(Gravity.CENTER);
        box.addView(hint, Ui.lpWithTop(14, this));
        return sv;
    }

    private View buildErrorView() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFillViewport(true);
        sv.setClickable(true);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(Ui.dp(this, 26), Ui.dp(this, 36), Ui.dp(this, 26), Ui.dp(this, 30));
        box.setLayoutParams(new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_error);
        box.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 54), Ui.dp(this, 54)));

        errorTitle = Ui.text(this, "无法连接到统一管理平台", 18f, Ui.TEXT, true);
        errorTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 12);
        box.addView(errorTitle, tlp);

        errorDetail = Ui.text(this, "", 13f, Ui.MUTED, false);
        errorDetail.setLineSpacing(Ui.dp(this, 4), 1.0f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(this, 12);
        box.addView(errorDetail, dlp);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams r1lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1lp.topMargin = Ui.dp(this, 20);
        row1.setLayoutParams(r1lp);

        TextView retry = Ui.button(this, "重新检测", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b1.rightMargin = Ui.dp(this, 8);
        retry.setLayoutParams(b1);
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startConnectFlow();
            }
        });
        row1.addView(retry);

        TextView editServer = Ui.button(this, "修改服务器地址", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        editServer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showServerEditDialog();
            }
        });
        row1.addView(editServer);
        box.addView(row1);

        TextView wifiBtn = Ui.button(this, "打开系统 WiFi 设置", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        wifiBtn.setLayoutParams(Ui.lpWithTop(10, this));
        wifiBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openWifiSettings();
            }
        });
        box.addView(wifiBtn);

        TextView hint = Ui.text(this, "提示：请确认设备已连接与 NAS 相同的 WiFi；若开启了代理 / VPN 请先关闭；NAS 使用 DHCP 时建议在主路由为其绑定静态 IP。",
                11.5f, Ui.DIM, false);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dp(this, 22);
        box.addView(hint, hlp);

        sv.addView(box);
        return sv;
    }

    private void showConnectSplash() {
        connectLayer.setVisibility(View.VISIBLE);
        splashView.setVisibility(View.VISIBLE);
        loginView.setVisibility(View.GONE);
        errorView.setVisibility(View.GONE);
    }

    private void showLoginView() {
        connectLayer.setVisibility(View.VISIBLE);
        splashView.setVisibility(View.GONE);
        errorView.setVisibility(View.GONE);
        loginView.setVisibility(View.VISIBLE);
        if (loginServer != null) {
            loginServer.setText(baseUrl);
        }
        if (loginAuto != null) {
            loginAuto.setChecked(prefs.isAutoLogin());
        }
        if (loginPw != null && loginPw.getText().length() == 0 && prefs.isAutoLogin()) {
            loginPw.setText(prefs.getPassword());
        }
        if (loginError != null) {
            loginError.setVisibility(View.GONE);
        }
        loginBusy = false;
        setLoginBusy(false);
    }

    private void hideConnectLayer() {
        connectLayer.setVisibility(View.GONE);
    }

    private void showLoginError(String msg) {
        if (loginError == null) {
            return;
        }
        loginError.setText(msg);
        loginError.setVisibility(View.VISIBLE);
    }

    private void setLoginBusy(boolean busy) {
        if (loginBtn != null) {
            loginBtn.setEnabled(!busy);
            loginBtn.setText(busy ? "登录中…" : "登 录");
            loginBtn.setAlpha(busy ? 0.7f : 1f);
        }
        if (loginPb != null) {
            loginPb.setVisibility(busy ? View.VISIBLE : View.GONE);
        }
        if (loginServer != null) {
            loginServer.setEnabled(!busy);
        }
        if (loginPw != null) {
            loginPw.setEnabled(!busy);
        }
        if (loginAuto != null) {
            loginAuto.setEnabled(!busy);
        }
    }

    private void showConnectError(String log) {
        connectLayer.setVisibility(View.VISIBLE);
        splashView.setVisibility(View.GONE);
        loginView.setVisibility(View.GONE);
        errorView.setVisibility(View.VISIBLE);
        errorTitle.setText("无法连接到统一管理平台");
        StringBuilder sb = new StringBuilder();
        sb.append("当前网络：").append(wifi != null ? wifi.describe() : "-").append("\n");
        sb.append("平台地址：").append(baseUrl).append("\n");
        if (log != null && !log.isEmpty()) {
            sb.append("检测结果：\n").append(log).append("\n");
        }
        sb.append("\n可能原因：\n");
        sb.append("• 未连接家里的 WiFi（需与 NAS 在同一局域网）\n");
        sb.append("• 系统代理 / VPN 正在接管流量，或当前走的是移动数据\n");
        sb.append("• NAS 的 IP 已变化（DHCP 动态分配），请点“修改服务器地址”\n");
        sb.append("• 门户容器未运行或 NAS 关机\n");
        errorDetail.setText(sb.toString());
    }

    /**
     * 门户不可达时进入「离线模式」：不卡在全屏错误页，主壳照常显示。
     * 典型场景：手机连在 Beryl 7 的 RA-5G（192.168.10.x），与门户所在 192.168.50.x 不互通，
     * 此时应仍能使用「软路由」页管理 Beryl 7，而不是整 App 不可用。
     */
    private void enterOfflineMode(String log) {
        portalOffline = true;
        portalOfflineLog = log == null ? "" : log;
        connectLayer.setVisibility(View.GONE);
        loggedIn = false;
        if (shellLayer == null) {
            return;
        }
        shellLayer.setVisibility(View.VISIBLE);
        showTab(TAB_ROUTERS, false);
        Ui.toast(this, "门户不可达，已进入离线模式（软路由页仍可用）");
    }

    /** 离线模式下用户主动重试门户连接。 */
    void retryPortal() {
        if (connectInFlight) {
            return;
        }
        Ui.toast(this, "正在重新检测门户…");
        startConnectFlow();
    }

    private void showServerEditDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 4));
        box.addView(Ui.text(this, "修改服务器地址", 16f, Ui.TEXT, true));
        box.addView(Ui.text(this, "默认 http://192.168.50.176:18080；也可使用 http://RalphRong.local:18080（若网络支持 mDNS）。",
                12f, Ui.MUTED, false), Ui.lpWithTop(6, this));
        final EditText input = makeInput(baseUrl, "http://192.168.50.176:18080", false);
        input.setLayoutParams(Ui.lpWithTop(10, this));
        box.addView(input);
        AlertDialog d = new AlertDialog.Builder(this)
                .setView(box)
                .setPositiveButton("保存并重连", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String u = PortalClient.normalizeUrl(input.getText().toString());
                        if (!PortalClient.isValidServerUrl(u)) {
                            Ui.toast(MainActivity.this, "地址格式不正确，例如 http://192.168.50.176:18080");
                            return;
                        }
                        prefs.setServerUrl(u);
                        prefs.setCookie("");
                        prefs.setCachedConfig("");
                        prefs.setCachedStatus("");
                        baseUrl = u;
                        cookie = "";
                        startConnectFlow();
                    }
                })
                .setNegativeButton("取消", null)
                .create();
        d.show();
        styleDialog(d);
    }

    void changeServer(String u) {
        boolean changed = !u.equals(baseUrl);
        prefs.setServerUrl(u);
        if (changed) {
            prefs.setCookie("");
            prefs.setCachedConfig("");
            prefs.setCachedStatus("");
            config = null;
            status = null;
            cookie = "";
            baseUrl = u;
        }
        Ui.toast(this, "已保存，正在重新连接…");
        startConnectFlow();
    }

    // =====================================================================================
    // connection / login flow
    // =====================================================================================

    private void startConnectFlow() {
        if (connectInFlight) {
            return;
        }
        connectInFlight = true;
        loggedIn = false;
        portalOffline = false;
        if (shellLayer != null) {
            shellLayer.setVisibility(View.GONE);
        }
        if (viewerLayer != null) {
            viewerLayer.setVisibility(View.GONE);
        }
        baseUrl = prefs.getServerUrl();
        showConnectSplash();
        splashDetail.setText("当前网络：" + (wifi != null ? wifi.describe() : "-") + "\n平台地址：" + baseUrl);

        final String saved = baseUrl;
        final List<String> cands = new ArrayList<String>();
        cands.add(saved);
        for (String c : PortalClient.DISCOVERY_CANDIDATES) {
            if (!cands.contains(c)) {
                cands.add(c);
            }
        }
        final String oldCookie = prefs.getCookie();
        io.execute(new Runnable() {
            @Override
            public void run() {
                String found = null;
                StringBuilder log = new StringBuilder();
                for (String c : cands) {
                    if (destroyed) {
                        return;
                    }
                    boolean ok = PortalClient.probe(c);
                    if (log.length() > 0) {
                        log.append("\n");
                    }
                    log.append(c).append(ok ? "  ✓ 可连接" : ("  ✗ " + PortalClient.probeDetail(c)));
                    if (ok) {
                        found = c;
                        break;
                    }
                }
                if (found == null) {
                    final String flog = log.toString();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            connectInFlight = false;
                            if (destroyed) {
                                return;
                            }
                            enterOfflineMode(flog);
                        }
                    });
                    return;
                }
                final String ff = found;
                // 1) existing session cookie?
                boolean cookieOk = false;
                String user = "";
                String validCookie = "";
                if (!oldCookie.isEmpty()) {
                    PortalClient.HttpResult r = PortalClient.request("GET", ff + "/api/me", oldCookie, null, 4000, 6000);
                    if (r.code == 200) {
                        cookieOk = true;
                        validCookie = oldCookie;
                        try {
                            user = new JSONObject(r.body).optString("user", "admin");
                        } catch (Exception ignored) {
                            user = "admin";
                        }
                    }
                }
                // 2) auto login if enabled
                String autoCookie = "";
                PortalClient.LoginResult autoLr = null;
                String pw = prefs.getPassword();
                if (!cookieOk && prefs.isAutoLogin() && pw != null && !pw.isEmpty()) {
                    autoLr = PortalClient.login(ff, pw);
                    if (autoLr.code == 200 && !autoLr.cookie.isEmpty()) {
                        autoCookie = autoLr.cookie;
                    }
                }
                final boolean fCookieOk = cookieOk;
                final String fUser = user;
                final String fValidCookie = validCookie;
                final String fAutoCookie = autoCookie;
                final PortalClient.LoginResult fAutoLr = autoLr;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        connectInFlight = false;
                        if (destroyed) {
                            return;
                        }
                        if (!ff.equals(prefs.getServerUrl())) {
                            prefs.setServerUrl(ff);
                            Ui.toast(MainActivity.this, "已自动连接：" + ff);
                        }
                        baseUrl = ff;
                        if (fCookieOk) {
                            cookie = fValidCookie;
                            meUser = fUser;
                            onLoggedIn();
                            return;
                        }
                        if (!fAutoCookie.isEmpty()) {
                            cookie = fAutoCookie;
                            prefs.setCookie(cookie);
                            meUser = "admin";
                            onLoggedIn();
                            return;
                        }
                        prefs.setCookie("");
                        cookie = "";
                        showLoginView();
                        if (fAutoLr != null) {
                            if (fAutoLr.code == 401) {
                                showLoginError("自动登录失败：密码错误，请重新输入");
                            } else if (fAutoLr.code == 429) {
                                showLoginError("尝试次数过多，请 " + Math.max(1, fAutoLr.retryAfter) + " 秒后重试");
                            } else if (fAutoLr.code < 0) {
                                showLoginError("自动登录失败：" + fAutoLr.error);
                            } else {
                                showLoginError("自动登录失败：HTTP " + fAutoLr.code);
                            }
                        }
                    }
                });
            }
        });
    }

    private void attemptLogin() {
        if (loginBusy || loginServer == null || loginPw == null) {
            return;
        }
        final String server = PortalClient.normalizeUrl(loginServer.getText().toString());
        if (!PortalClient.isValidServerUrl(server)) {
            showLoginError("平台地址格式不正确，例如 http://192.168.50.176:18080");
            return;
        }
        final String pw = loginPw.getText().toString();
        if (pw.isEmpty()) {
            showLoginError("请输入访问密码");
            return;
        }
        loginBusy = true;
        setLoginBusy(true);
        if (loginError != null) {
            loginError.setVisibility(View.GONE);
        }
        prefs.setServerUrl(server);
        baseUrl = server;
        final boolean auto = loginAuto != null && loginAuto.isChecked();
        io.execute(new Runnable() {
            @Override
            public void run() {
                final PortalClient.LoginResult lr = PortalClient.login(server, pw);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        loginBusy = false;
                        if (destroyed) {
                            return;
                        }
                        if (lr.code == 200 && !lr.cookie.isEmpty()) {
                            cookie = lr.cookie;
                            prefs.setCookie(cookie);
                            prefs.setPassword(pw);
                            prefs.setAutoLogin(auto);
                            setLoginBusy(false);
                            onLoggedIn();
                        } else {
                            setLoginBusy(false);
                            if (lr.code == 401) {
                                showLoginError("密码错误，请重试");
                            } else if (lr.code == 429) {
                                showLoginError("尝试次数过多，请 " + Math.max(1, lr.retryAfter) + " 秒后重试");
                            } else if (lr.code == 200) {
                                showLoginError("登录成功但未收到会话 Cookie");
                            } else if (lr.code < 0) {
                                showLoginError("无法连接服务器：" + lr.error);
                            } else {
                                showLoginError("登录失败：HTTP " + lr.code);
                            }
                        }
                    }
                });
            }
        });
    }

    private void onLoggedIn() {
        loggedIn = true;
        connectInFlight = false;
        hideConnectLayer();
        shellLayer.setVisibility(View.VISIBLE);
        syncPortalCookie();
        meUser = meUser.isEmpty() ? "admin" : meUser;
        fetchMe();
        lastStatusAt = System.currentTimeMillis();
        refreshAll(false);
        showTab(TAB_HOME, false);
    }

    void onSessionExpired() {
        if (destroyed) {
            return;
        }
        loggedIn = false;
        cookie = "";
        prefs.setCookie("");
        if (shellLayer != null) {
            shellLayer.setVisibility(View.GONE);
        }
        closeViewer();
        showLoginView();
        showLoginError("登录已过期，请重新登录");
    }

    void doLogout() {
        final String ck = cookie;
        final String base = baseUrl;
        loggedIn = false;
        cookie = "";
        prefs.setCookie("");
        try {
            CookieManager.getInstance().removeAllCookies(null);
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {
        }
        if (ck != null && !ck.isEmpty()) {
            io.execute(new Runnable() {
                @Override
                public void run() {
                    PortalClient.request("POST", base + "/api/logout", ck, null, 3000, 5000);
                }
            });
        }
        if (currentPage != null) {
            currentPage.onHidden();
        }
        if (shellLayer != null) {
            shellLayer.setVisibility(View.GONE);
        }
        closeViewer();
        showLoginView();
        if (loginPw != null) {
            loginPw.setText("");
        }
        Ui.toast(this, "已退出登录");
    }

    private void fetchMe() {
        api("GET", "/api/me", null, 8000, new JsonCb() {
            @Override
            public void onDone(JSONObject data, String error, int code) {
                if (data != null) {
                    meUser = data.optString("user", "admin");
                    if (pages[TAB_SETTINGS] != null) {
                        pages[TAB_SETTINGS].onConfig(config);
                    }
                }
            }
        });
    }

    // =====================================================================================
    // API helpers (used by pages)
    // =====================================================================================

    static String firstNonEmpty(String... arr) {
        if (arr == null) {
            return "";
        }
        for (String s : arr) {
            if (s != null && !s.trim().isEmpty()) {
                return s;
            }
        }
        return "";
    }

    void api(final String method, final String path, final String body, final int readTimeout, final JsonCb cb) {
        final String ck = cookie;
        final String base = baseUrl;
        io.execute(new Runnable() {
            @Override
            public void run() {
                final PortalClient.HttpResult r = PortalClient.request(method, base + path, ck, body, 5000, readTimeout);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) {
                            return;
                        }
                        if (r.code == 401) {
                            if (cb != null) {
                                cb.onDone(null, "登录已过期，请重新登录", 401);
                            }
                            onSessionExpired();
                            return;
                        }
                        JSONObject data = null;
                        if (r.body != null && !r.body.trim().isEmpty()) {
                            try {
                                data = new JSONObject(r.body);
                            } catch (Exception ignored) {
                            }
                        }
                        String err = null;
                        if (r.code < 0) {
                            err = "连接失败：" + r.error;
                        } else if (r.code >= 400) {
                            String m = data != null
                                    ? firstNonEmpty(data.optString("message", ""), data.optString("error", ""))
                                    : "";
                            if (r.code == 429 && data != null && data.has("retry_after")) {
                                m = "请求过于频繁，请 " + data.optInt("retry_after", 0) + " 秒后重试";
                            }
                            err = m.isEmpty() ? ("HTTP " + r.code) : m;
                        } else if (data == null) {
                            err = "返回格式错误";
                        }
                        if (cb != null) {
                            cb.onDone(data, err, r.code);
                        }
                    }
                });
            }
        });
    }

    void refreshConfig(final Runnable after) {
        if (!loggedIn) {
            return;
        }
        api("GET", "/api/config", null, 10000, new JsonCb() {
            @Override
            public void onDone(JSONObject data, String error, int code) {
                if (data != null) {
                    config = data;
                    prefs.setCachedConfig(data.toString());
                    for (TabPage p : pages) {
                        if (p != null) {
                            p.onConfig(config);
                        }
                    }
                }
                if (after != null) {
                    after.run();
                }
            }
        });
    }

    void refreshStatus(final Runnable after) {
        if (!loggedIn) {
            return;
        }
        api("GET", "/api/status", null, 20000, new JsonCb() {
            @Override
            public void onDone(JSONObject data, String error, int code) {
                if (data != null) {
                    status = data;
                    lastStatusAt = System.currentTimeMillis();
                    prefs.setCachedStatus(data.toString());
                    for (TabPage p : pages) {
                        if (p != null) {
                            p.onStatus(status);
                        }
                    }
                }
                if (after != null) {
                    after.run();
                }
            }
        });
    }

    void refreshAll(final boolean userAction) {
        if (!loggedIn) {
            return;
        }
        final String base = baseUrl;
        final String ck = cookie;
        lastStatusAt = System.currentTimeMillis();
        if (userAction && topProgress != null) {
            topProgress.setVisibility(View.VISIBLE);
        }
        io.execute(new Runnable() {
            @Override
            public void run() {
                JSONObject cfg = null;
                String cfgErr = null;
                JSONObject st = null;
                String stErr = null;
                boolean unauthorized = false;
                PortalClient.HttpResult rc = PortalClient.request("GET", base + "/api/config", ck, null, 5000, 10000);
                if (rc.code == 401) {
                    unauthorized = true;
                } else if (rc.code == 200) {
                    try {
                        cfg = new JSONObject(rc.body);
                    } catch (Exception e) {
                        cfgErr = "返回格式错误";
                    }
                } else {
                    cfgErr = rc.code < 0 ? ("连接失败：" + rc.error) : ("HTTP " + rc.code);
                }
                if (!unauthorized) {
                    PortalClient.HttpResult rs = PortalClient.request("GET", base + "/api/status", ck, null, 5000, 20000);
                    if (rs.code == 401) {
                        unauthorized = true;
                    } else if (rs.code == 200) {
                        try {
                            st = new JSONObject(rs.body);
                        } catch (Exception e) {
                            stErr = "返回格式错误";
                        }
                    } else {
                        stErr = rs.code < 0 ? ("连接失败：" + rs.error) : ("HTTP " + rs.code);
                    }
                }
                final JSONObject fcfg = cfg;
                final JSONObject fst = st;
                final String fcfgErr = cfgErr;
                final String fstErr = stErr;
                final boolean fUnauthorized = unauthorized;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) {
                            return;
                        }
                        if (userAction && topProgress != null) {
                            topProgress.setVisibility(View.GONE);
                        }
                        if (fUnauthorized) {
                            onSessionExpired();
                            return;
                        }
                        if (fcfg != null) {
                            config = fcfg;
                            prefs.setCachedConfig(fcfg.toString());
                            for (TabPage p : pages) {
                                if (p != null) {
                                    p.onConfig(config);
                                }
                            }
                        }
                        if (fst != null) {
                            status = fst;
                            lastStatusAt = System.currentTimeMillis();
                            prefs.setCachedStatus(fst.toString());
                            for (TabPage p : pages) {
                                if (p != null) {
                                    p.onStatus(status);
                                }
                            }
                        }
                        if (userAction) {
                            if (fcfgErr != null && fstErr != null) {
                                Ui.toast(MainActivity.this, "刷新失败：" + fstErr);
                            } else if (fstErr != null) {
                                Ui.toast(MainActivity.this, "状态刷新失败：" + fstErr);
                            } else if (fcfgErr != null) {
                                Ui.toast(MainActivity.this, "入口配置刷新失败：" + fcfgErr);
                            } else {
                                Ui.toast(MainActivity.this, "已刷新");
                            }
                        }
                    }
                });
            }
        });
    }

    void maybeAutoRefreshStatus() {
        if (!loggedIn) {
            return;
        }
        if (System.currentTimeMillis() - lastStatusAt > 15000) {
            refreshStatus(null);
        }
    }

    void startService(final String name, final ResCb cb) {
        api("POST", "/api/service/start", "{\"name\":" + JSONObject.quote(name) + "}", 35000, new JsonCb() {
            @Override
            public void onDone(JSONObject data, String error, int code) {
                boolean ok = false;
                String msg;
                if (data != null) {
                    ok = data.optBoolean("ok", false);
                    if (ok) {
                        msg = data.optBoolean("already_running", false) ? "已在运行" : "已启动";
                    } else {
                        msg = firstNonEmpty(data.optString("detail", ""), data.optString("message", ""),
                                data.optString("error", ""), "启动失败");
                    }
                } else {
                    msg = error == null ? "启动失败" : error;
                }
                if (cb != null) {
                    cb.onDone(ok, msg);
                }
                refreshStatus(null);
            }
        });
    }

    void doEgress(final ResCb cb) {
        api("POST", "/api/status/egress", null, 25000, new JsonCb() {
            @Override
            public void onDone(JSONObject data, String error, int code) {
                boolean ok = false;
                String msg;
                if (code == 429) {
                    msg = error != null ? error : "检测过于频繁，请稍后重试";
                } else if (data != null) {
                    ok = data.optBoolean("ok", false);
                    if (ok) {
                        String ip = data.optString("ip", "");
                        msg = ip.isEmpty() ? "出口检测成功" : ("出口 IP：" + ip);
                    } else {
                        msg = "检测失败：" + firstNonEmpty(data.optString("error", ""), "未知错误");
                    }
                } else {
                    msg = error == null ? "检测失败" : error;
                }
                if (cb != null) {
                    cb.onDone(ok, msg);
                }
                refreshStatus(null);
            }
        });
    }

    void doGui(final boolean pause, final ResCb cb) {
        String path = pause ? "/api/gui/pause" : "/api/gui/resume";
        api("POST", path, "{\"confirm\":true}", 20000, new JsonCb() {
            @Override
            public void onDone(JSONObject data, String error, int code) {
                boolean ok = data != null && data.optBoolean("ok", false);
                String msg;
                if (ok) {
                    msg = pause ? "已暂停猫猫云 GUI" : "已恢复猫猫云 GUI";
                } else if (data != null) {
                    msg = firstNonEmpty(data.optString("error", ""), error, "操作失败");
                } else {
                    msg = error == null ? "操作失败" : error;
                }
                if (cb != null) {
                    cb.onDone(ok, msg);
                }
                refreshStatus(null);
            }
        });
    }

    void loadSwitchPlan(final String target, final JsonCb cb) {
        api("GET", "/api/switch/plan?target=" + Uri.encode(target), null, 10000, cb);
    }

    void executeSwitch(final String target, final boolean dryRun, final JsonCb cb) {
        String body = "{\"target\":" + JSONObject.quote(target)
                + ",\"dry_run\":" + (dryRun ? "true" : "false")
                + ",\"confirm\":true}";
        api("POST", "/api/switch", body, 60000, new JsonCb() {
            @Override
            public void onDone(JSONObject data, String error, int code) {
                if (cb != null) {
                    cb.onDone(data, error, code);
                }
                refreshAll(false);
            }
        });
    }

    void setAutoFallback(final boolean enabled, final ResCb cb) {
        String body = "{\"enabled\":" + (enabled ? "true" : "false") + "}";
        api("POST", "/api/auto-fallback", body, 12000, new JsonCb() {
            @Override
            public void onDone(JSONObject data, String error, int code) {
                boolean ok = data != null && data.optBoolean("ok", false);
                String msg;
                if (ok) {
                    boolean cur = data.optBoolean("enabled", enabled);
                    msg = "自动回退已" + (cur ? "开启（仅猫猫云旧链路连续失败时可能自动切回 Mihomo）" : "关闭（始终以手动选择的模式为准）");
                } else if (data != null) {
                    msg = firstNonEmpty(data.optString("message", ""), data.optString("error", ""), error, "设置失败");
                } else {
                    msg = error == null ? "设置失败" : error;
                }
                if (cb != null) {
                    cb.onDone(ok, msg);
                }
                refreshStatus(null);
            }
        });
    }

    void saveSubRouterUrl(String url, final ResCb cb) {
        String body = "{\"sub_router_url\":" + JSONObject.quote(url == null ? "" : url) + "}";
        api("PUT", "/api/settings", body, 10000, new JsonCb() {
            @Override
            public void onDone(JSONObject data, String error, int code) {
                boolean ok = data != null && data.optBoolean("ok", false);
                String msg;
                if (ok) {
                    String nowUrl = data.optString("sub_router_url", "");
                    msg = "已保存：" + nowUrl + (data.optBoolean("is_default", false) ? "（默认地址）" : "");
                    refreshConfig(null);
                } else if (data != null) {
                    msg = firstNonEmpty(data.optString("message", ""), error, "保存失败");
                } else {
                    msg = error == null ? "保存失败" : error;
                }
                if (cb != null) {
                    cb.onDone(ok, msg);
                }
            }
        });
    }

    // =====================================================================================
    // entries / viewer
    // =====================================================================================

    void openCard(JSONObject card) {
        if (card == null) {
            return;
        }
        String id = card.optString("id", "");
        String title = card.optString("title", "入口");
        String url = card.optString("url", "");
        if ("c-mihomo".equals(id)) {
            switchTab(TAB_MONITOR);
            return;
        }
        if ("c-gtwall".equals(id) && config != null) {
            JSONObject s = config.optJSONObject("settings");
            if (s != null) {
                String gu = s.optString("gtwall_login_url", "");
                if (!gu.isEmpty()) {
                    url = gu;
                }
            }
        }
        if (url.isEmpty()) {
            Ui.toast(this, "该入口未配置地址");
            return;
        }
        openViewer(title, url);
    }

    private void buildViewerLayer() {
        viewerLayer = new FrameLayout(this);
        viewerLayer.setBackgroundColor(Ui.BG);
        viewerLayer.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        viewerLayer.setVisibility(View.GONE);
        viewerLayer.setClickable(true);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.TOP);
        bar.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 50)));

        viewerBack = iconButton(R.drawable.ic_arrow_back, "后退", 40, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                viewerBackPressed();
            }
        });
        bar.addView(viewerBack);

        viewerTitle = Ui.text(this, "页面", 13.5f, Ui.TEXT, false);
        viewerTitle.setSingleLine(true);
        viewerTitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        viewerTitle.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams vtlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        vtlp.leftMargin = Ui.dp(this, 2);
        bar.addView(viewerTitle, vtlp);

        ImageButton refresh = iconButton(R.drawable.ic_refresh, "刷新", 42, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (webView != null) {
                    if (webView.getUrl() == null || webView.getUrl().startsWith("about:") || webView.getUrl().startsWith("data:")) {
                        // 停留在错误页时由用户返回重开
                    } else {
                        viewerProgress.setVisibility(View.VISIBLE);
                        webView.reload();
                    }
                }
            }
        });
        bar.addView(refresh);

        ImageButton close = iconButton(R.drawable.ic_close, "关闭", 42, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeViewer();
            }
        });
        bar.addView(close);
        box.addView(bar);

        viewerProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        viewerProgress.setIndeterminate(true);
        viewerProgress.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 2)));
        viewerProgress.setIndeterminateTintList(ColorStateList.valueOf(Ui.ACCENT));
        viewerProgress.setVisibility(View.GONE);
        box.addView(viewerProgress);

        viewerWebBox = new FrameLayout(this);
        viewerWebBox.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        box.addView(viewerWebBox);

        viewerLayer.addView(box);
        root.addView(viewerLayer, 2);
    }

    private FrameLayout viewerWebBox;

    private void ensureWebView() {
        if (webView != null) {
            return;
        }
        if (viewerWebBox == null) {
            throw new IllegalStateException("viewer not built");
        }
        webView = new WebView(this);
        initWebView();
        viewerWebBox.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    void openViewer(String title, String url) {
        ensureWebView();
        viewerTitle.setText(title == null ? "" : title);
        viewerBack.setAlpha(0.4f);
        viewerLayer.setVisibility(View.VISIBLE);
        mainFrameError = false;
        viewerProgress.setVisibility(View.VISIBLE);
        syncPortalCookie();
        webView.loadUrl(url);
    }

    /** 用系统浏览器打开（用于「用浏览器打开」选项）。 */
    void openInBrowser(String url) {
        if (url == null || url.isEmpty()) {
            Ui.toast(this, "地址为空");
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(Intent.createChooser(i, "用浏览器打开"));
        } catch (Exception e) {
            Ui.toast(this, "无法打开浏览器：" + e.getClass().getSimpleName());
        }
    }

    /** 当前 WiFi 的网段前缀（如 "192.168.50."），用于判断设备是否与本机同网段。 */
    String currentWifiSubnet() {
        if (wifi == null) {
            return "";
        }
        String ip = wifi.getIp();
        if (ip == null || !ip.contains(".")) {
            return "";
        }
        return ip.substring(0, ip.lastIndexOf('.') + 1);
    }

    /** 打开 Beryl 7 网络来源页（从软路由列表进入；不在 RA-5G 时明确提示）。 */
    void showBerylNetwork() {
        String subnet = currentWifiSubnet();
        Device beryl = devices == null ? null : devices.find("p:beryl7");
        String berylSubnet = beryl == null ? "192.168.10." : (beryl.host.contains(".")
                ? beryl.host.substring(0, beryl.host.lastIndexOf('.') + 1) : "192.168.10.");
        if (subnet == null || !subnet.startsWith(berylSubnet)) {
            new AlertDialog.Builder(this)
                    .setTitle("需要连接 RA-5G")
                    .setMessage("控制 Beryl 7 需要手机连接 RA-5G（与 Beryl 7 处于同一网段 " + berylSubnet + "x）。\n\n"
                            + "当前 WiFi：" + (wifi == null ? "-" : wifi.describe()) + "\n"
                            + "请先切换到 RA-5G 后再打开此页面。")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }
        showFullscreenSheet("Beryl 7 · 网络来源", new BerylNetworkPage(this));
    }

    /**
     * 全屏子页（带原生返回工具栏），用于「网络来源」等需要滚动和交互的页面。
     * 比 AlertDialog 更可靠：不会被内层 ScrollView 吞掉按钮点击。
     */
    private FrameLayout sheetLayer;

    private void showFullscreenSheet(final String title, final TabPage page) {
        if (root == null) {
            return;
        }
        closeFullscreenSheet();

        sheetLayer = new FrameLayout(this);
        sheetLayer.setBackgroundColor(Ui.BG);
        sheetLayer.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        sheetLayer.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 顶部工具栏
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.TOP);
        bar.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)));

        TextView back = Ui.text(this, "‹", 26f, Ui.TEXT, false);
        back.setGravity(Gravity.CENTER);
        back.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        back.setClickable(true);
        back.setBackgroundResource(selectableBorderlessBg());
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeFullscreenSheet();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView tv = Ui.text(this, title == null ? "" : title, 15f, Ui.TEXT, true);
        LinearLayout.LayoutParams tvlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tvlp.leftMargin = Ui.dp(this, 6);
        bar.addView(tv, tvlp);

        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1)));

        column.addView(bar);
        column.addView(line, llp);

        final View body = page.build();
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        column.addView(body, blp);

        root.addView(sheetLayer, 3);
        sheetLayer.setVisibility(View.VISIBLE);
        sheetPage = page;
        page.onShown();
    }

    private TabPage sheetPage;

    private void closeFullscreenSheet() {
        if (sheetPage != null) {
            try {
                sheetPage.onHidden();
            } catch (Exception ignored) {
            }
            sheetPage = null;
        }
        if (sheetLayer != null) {
            root.removeView(sheetLayer);
            sheetLayer = null;
        }
    }

    private void closeViewer() {
        if (viewerLayer == null) {
            return;
        }
        viewerLayer.setVisibility(View.GONE);
        if (viewerProgress != null) {
            viewerProgress.setVisibility(View.GONE);
        }
        if (webView != null) {
            try {
                webView.stopLoading();
            } catch (Exception ignored) {
            }
        }
    }

    private void viewerBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            closeViewer();
        }
    }

    private void syncPortalCookie() {
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            String token = PortalClient.cookieValue(cookie, PortalClient.COOKIE_NAME);
            if (!token.isEmpty()) {
                cm.setCookie(baseUrl, PortalClient.COOKIE_NAME + "=" + token + "; Path=/");
            }
            cm.flush();
        } catch (Exception ignored) {
        }
    }

    private void updateViewerTitle() {
        if (webView == null || viewerTitle == null) {
            return;
        }
        String u = webView.getUrl();
        if (u == null || u.startsWith("about:") || u.startsWith("data:")) {
            return;
        }
        String t = webView.getTitle();
        if (t != null && !t.trim().isEmpty()) {
            String host = "";
            try {
                host = Uri.parse(u).getHost();
            } catch (Exception ignored) {
            }
            String disp = t.trim();
            if (host != null && !host.isEmpty() && !disp.contains(host)) {
                disp = disp + "  ·  " + host;
            }
            viewerTitle.setText(disp);
        }
        if (viewerBack != null) {
            viewerBack.setAlpha(webView.canGoBack() ? 1f : 0.4f);
        }
    }

    // 横屏平板（宽 >= 720dp 且宽 > 高）下，第三方页面若按手机视口（约 854px）渲染，
    // 会呈现“手机版被放大”或桌面布局被挤压重叠的比例异常。统一改为桌面视口宽度 1100px
    // （WebView 自动缩放适配屏幕），让响应式站点切到桌面/平板布局；竖屏时恢复站点原始 viewport。
    private static final int DESKTOP_VIEWPORT_WIDTH = 1100;

    private boolean wideLandscape() {
        Configuration c = getResources().getConfiguration();
        return c.screenWidthDp >= 720 && c.screenWidthDp > c.screenHeightDp;
    }

    private void applyViewportOverride() {
        if (webView == null) {
            return;
        }
        String js;
        if (wideLandscape()) {
            js = "(function(){try{"
                    + "var d=window.__mmtVp||(window.__mmtVp={});"
                    + "var m=document.querySelector('meta[name=\"viewport\"]');"
                    + "if(!m){m=document.createElement('meta');m.name='viewport';"
                    + "(document.head||document.documentElement).appendChild(m);d.created=true;}"
                    + "if(d.orig===undefined){d.orig=m.getAttribute('content')||'';}"
                    + "var want='width=" + DESKTOP_VIEWPORT_WIDTH + "';"
                    + "if(m.getAttribute('content')!==want){m.setAttribute('content',want);}"
                    + "}catch(e){}})()";
        } else {
            js = "(function(){try{"
                    + "var d=window.__mmtVp;if(!d){return;}"
                    + "var m=document.querySelector('meta[name=\"viewport\"]');if(!m){return;}"
                    + "if(d.orig){m.setAttribute('content',d.orig);}"
                    + "else if(d.created){m.parentNode.removeChild(m);}"
                    + "else{m.setAttribute('content','width=device-width, initial-scale=1');}"
                    + "}catch(e){}})()";
        }
        try {
            webView.evaluateJavascript(js, null);
        } catch (Exception ignored) {
        }
    }

    private void initWebView() {
        webView.setBackgroundColor(Ui.BG);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setTextZoom(100);
        s.setUserAgentString(s.getUserAgentString() + " MMTAndroid/" + APP_VERSION);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);

        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true);
        }

        webView.setWebViewClient(new ViewerClient());
        webView.setWebChromeClient(new ViewerChrome());
        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimetype, long contentLength) {
                if (url == null || url.startsWith("blob:") || url.startsWith("data:")) {
                    Ui.toast(MainActivity.this, "该类型下载暂不支持");
                    return;
                }
                if (Build.VERSION.SDK_INT < 29
                        && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
                    pendingDownload = new PendingDownload(url, userAgent, contentDisposition, mimetype);
                    requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_WRITE);
                    return;
                }
                enqueueDownload(url, userAgent, contentDisposition, mimetype);
            }
        });
    }

    private class ViewerClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return handleUrl(url);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return handleUrl(request.getUrl() == null ? null : request.getUrl().toString());
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            mainFrameError = false;
            if (viewerProgress != null) {
                viewerProgress.setVisibility(View.VISIBLE);
            }
            updateViewerTitle();
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            applyViewportOverride();
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (viewerProgress != null) {
                viewerProgress.setVisibility(View.GONE);
            }
            updateViewerTitle();
            applyViewportOverride();
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
            updateViewerTitle();
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request == null || !request.isForMainFrame()) {
                return;
            }
            int code = error != null ? error.getErrorCode() : 0;
            if (code == -3) {
                return;
            }
            String url = request.getUrl() != null ? request.getUrl().toString() : "";
            if (url.startsWith("about:") || url.startsWith("data:")) {
                return;
            }
            mainFrameError = true;
            if (viewerProgress != null) {
                viewerProgress.setVisibility(View.GONE);
            }
            showViewerError(url, error != null && error.getDescription() != null
                    ? String.valueOf(error.getDescription()) : "网络错误");
        }

        @Override
        public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse errorResponse) {
            if (request == null || !request.isForMainFrame() || errorResponse == null) {
                return;
            }
            int code = errorResponse.getStatusCode();
            if (code >= 500) {
                String url = request.getUrl() != null ? request.getUrl().toString() : "";
                mainFrameError = true;
                if (viewerProgress != null) {
                    viewerProgress.setVisibility(View.GONE);
                }
                showViewerError(url, "服务器返回 HTTP " + code);
            }
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, android.net.http.SslError error) {
            String host = null;
            try {
                host = Uri.parse(error.getUrl()).getHost();
            } catch (Exception ignored) {
            }
            String baseHost = null;
            try {
                baseHost = Uri.parse(baseUrl).getHost();
            } catch (Exception ignored) {
            }
            String issuer = "";
            try {
                android.net.http.SslCertificate cert = error.getCertificate();
                if (cert != null && cert.getIssuedBy() != null) {
                    issuer = cert.getIssuedBy().getDName();
                }
            } catch (Exception ignored) {
            }
            String lhost = host == null ? "" : host.toLowerCase(java.util.Locale.US);
            String lissuer = issuer == null ? "" : issuer.toLowerCase(java.util.Locale.US);
            // Tailscale Funnel（*.ts.net）使用 Let's Encrypt 新链（ISRG Root X1/X2）；
            // 老设备 Android 7.0 系统信任库不含该根证书，会报 SSL_UNTRUSTED。
            // 仅对 *.ts.net 且签发者为 Let's Encrypt/ISRG 的“根证书缺失”情形放行。
            boolean tsFunnel = lhost.endsWith(".ts.net")
                    && error.getPrimaryError() == android.net.http.SslError.SSL_UNTRUSTED
                    && (lissuer.contains("let's encrypt") || lissuer.contains("isrg"));
            if (host != null && (PortalClient.isPrivateHost(host)
                    || (baseHost != null && host.equalsIgnoreCase(baseHost))
                    || tsFunnel)) {
                // 局域网设备（如 OpenWrt LuCI 192.168.50.2）使用自签证书，应用内放行。
                handler.proceed();
            } else {
                handler.cancel();
                Ui.toast(MainActivity.this, "证书不受信任，已阻止访问：" + host);
            }
        }
    }

    private class ViewerChrome extends WebChromeClient {
        @Override
        public void onReceivedTitle(WebView view, String title) {
            updateViewerTitle();
        }

        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            if (viewerProgress != null && newProgress >= 100) {
                viewerProgress.setVisibility(View.GONE);
            }
        }

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                         FileChooserParams params) {
            if (filePathCallback != null) {
                filePathCallback.onReceiveValue(null);
            }
            filePathCallback = callback;
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            if (params != null && params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            }
            try {
                startActivityForResult(Intent.createChooser(intent, "选择文件"), REQ_FILE);
            } catch (Exception e) {
                filePathCallback = null;
                Ui.toast(MainActivity.this, "无法打开文件选择器");
                return false;
            }
            return true;
        }
    }

    private boolean handleUrl(String url) {
        if (url == null) {
            return false;
        }
        if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("about:")
                || url.startsWith("data:") || url.startsWith("blob:")) {
            return false; // 全部在应用内 WebView 打开，不跳转浏览器
        }
        if (url.startsWith("javascript:")) {
            return false;
        }
        try {
            Intent intent;
            if (url.startsWith("intent:")) {
                intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                intent.addCategory(Intent.CATEGORY_BROWSABLE);
                intent.setComponent(null);
                intent.setSelector(null);
            } else {
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            }
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Ui.toast(this, "未找到可处理该链接的应用");
        } catch (Exception e) {
            Ui.toast(this, "无法打开该链接");
        }
        return true;
    }

    private void showViewerError(String url, String desc) {
        if (webView == null) {
            return;
        }
        String html = "<!doctype html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>body{background:#0f141b;color:#e6edf5;font-family:sans-serif;padding:28px 22px;line-height:1.7}"
                + "h2{font-size:18px;margin:0 0 10px}p{color:#93a4b8;font-size:13px;word-break:break-all}"
                + ".k{color:#6f8299}</style></head><body><h2>页面加载失败</h2>"
                + "<p><span class='k'>地址：</span>" + TextUtils.htmlEncode(url) + "</p>"
                + "<p><span class='k'>原因：</span>" + TextUtils.htmlEncode(desc) + "</p>"
                + "<p>请检查 WiFi 连接后点击右上角刷新重试；若为内网服务，请确认设备已连入对应网络。</p>"
                + "</body></html>";
        webView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
    }

    // =====================================================================================
    // WiFi UI
    // =====================================================================================

    private void updateWifiChip() {
        if (wifi == null) {
            return;
        }
        wifi.refresh();
        String label = wifi.shortLabel();
        if (wifiChip != null) {
            SpannableString ss = new SpannableString("● " + label);
            ss.setSpan(new ForegroundColorSpan(wifi.isWifiConnected() ? Ui.GREEN : Ui.DANGER),
                    0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            wifiChip.setText(ss);
        }
        if (loginWifiLine != null) {
            loginWifiLine.setText(wifi.describe());
        }
        if (topSub != null) {
            String host = "";
            try {
                host = Uri.parse(baseUrl).getHost();
                int port = Uri.parse(baseUrl).getPort();
                if (host != null && port > 0) {
                    host = host + ":" + port;
                }
            } catch (Exception ignored) {
            }
            topSub.setText(host == null ? "" : host);
        }
    }

    void openWifiSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Exception ignored) {
                Ui.toast(this, "无法打开系统 WiFi 设置");
            }
        }
    }

    void requestSsidPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.NEARBY_WIFI_DEVICES"}, REQ_LOCATION);
        } else {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOCATION);
        }
    }

    void styleDialog(AlertDialog d) {
        Window w = d.getWindow();
        if (w == null) {
            return;
        }
        w.setBackgroundDrawable(Ui.rounded(this, Ui.PANEL, 14f, Ui.LINE, 1f));
        int width = Math.min(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 32), Ui.dp(this, 600));
        w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void showWifiDialog() {
        updateWifiChip();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, 8));

        box.addView(Ui.text(this, "WiFi 与网络", 16f, Ui.TEXT, true));
        box.addView(Ui.spacer(this, 0, 8));

        String ssidVal;
        if (!wifi.isWifiConnected()) {
            ssidVal = "-";
        } else if (!wifi.getSsid().isEmpty()) {
            ssidVal = wifi.getSsid();
        } else if (!wifi.hasSsidPermission()) {
            ssidVal = "未授权读取";
        } else {
            ssidVal = "未知（请确认系统定位已开启）";
        }
        box.addView(Ui.kvRow(this, "WiFi 状态", wifi.isWifiConnected() ? "已连接" : "未连接"));
        box.addView(Ui.kvRow(this, "WiFi 名称", ssidVal));
        box.addView(Ui.kvRow(this, "本机 IP", wifi.getIp().isEmpty() ? "-" : wifi.getIp()));
        box.addView(Ui.kvRow(this, "信号强度", wifi.getRssi() > -127 ? wifi.getRssi() + " dBm" : "-"));
        box.addView(Ui.kvRow(this, "WiFi 强制绑定", wifi.isBound() ? "已绑定（应用流量走 WiFi）"
                : (prefs.isWifiBind() ? "等待 WiFi 连接" : "已关闭")));
        box.addView(Ui.kvRow(this, "平台地址", baseUrl));

        if (wifi.isWifiConnected() && !wifi.hasSsidPermission()) {
            TextView grant = Ui.button(this, "授权读取 WiFi 名称（仅用于显示当前 WiFi）",
                    Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
            grant.setLayoutParams(Ui.lpWithTop(10, this));
            grant.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    requestSsidPermission();
                }
            });
            box.addView(grant);
        }

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = Ui.lpWithTop(14, this);
        btns.setLayoutParams(blp);

        TextView wifiSet = Ui.button(this, "打开系统 WiFi 设置", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l1.rightMargin = Ui.dp(this, 8);
        wifiSet.setLayoutParams(l1);
        wifiSet.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openWifiSettings();
            }
        });
        btns.addView(wifiSet);

        TextView recheck = Ui.button(this, "重新检测", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        recheck.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        recheck.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (wifiDialog != null) {
                    wifiDialog.dismiss();
                }
                updateWifiChip();
                if (loggedIn) {
                    refreshAll(true);
                } else {
                    startConnectFlow();
                }
            }
        });
        btns.addView(recheck);
        box.addView(btns);

        AlertDialog d = new AlertDialog.Builder(this).setView(box).setNegativeButton("关闭", null).show();
        wifiDialog = d;
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                if (wifiDialog == dialog) {
                    wifiDialog = null;
                }
            }
        });
        styleDialog(d);
    }

    // =====================================================================================
    // downloads / permissions / back
    // =====================================================================================

    private void enqueueDownload(String url, String userAgent, String contentDisposition, String mimetype) {
        try {
            String fileName = URLUtil.guessFileName(url, contentDisposition, mimetype);
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
            if (mimetype != null && !mimetype.isEmpty()) {
                req.setMimeType(mimetype);
            }
            if (userAgent != null && !userAgent.isEmpty()) {
                req.addRequestHeader("User-Agent", userAgent);
            }
            String ck = CookieManager.getInstance().getCookie(url);
            if (ck != null && !ck.isEmpty()) {
                req.addRequestHeader("Cookie", ck);
            }
            req.setTitle(fileName);
            req.setDescription("统一管理台下载");
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            if (dm == null) {
                Ui.toast(this, "系统下载服务不可用");
                return;
            }
            dm.enqueue(req);
            Ui.toast(this, "开始下载：" + fileName);
        } catch (Exception e) {
            Ui.toast(this, "下载失败：" + e.getMessage());
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean granted = grantResults != null && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQ_WRITE) {
            PendingDownload pd = pendingDownload;
            pendingDownload = null;
            if (granted && pd != null) {
                enqueueDownload(pd.url, pd.userAgent, pd.contentDisposition, pd.mimetype);
            } else {
                Ui.toast(this, "未授予存储权限，无法保存下载文件");
            }
        } else if (requestCode == REQ_LOCATION) {
            if (wifi != null) {
                wifi.refresh();
            }
            updateWifiChip();
            if (pages[TAB_SETTINGS] instanceof SettingsPage) {
                ((SettingsPage) pages[TAB_SETTINGS]).refreshWifi();
            }
            Ui.toast(this, granted ? "已授权，可显示 WiFi 名称" : "未授权：仍可正常使用，仅不显示 WiFi 名称");
            if (granted && wifiDialog != null && wifiDialog.isShowing()) {
                wifiDialog.dismiss();
                showWifiDialog();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE) {
            if (filePathCallback == null) {
                return;
            }
            Uri[] results = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int n = data.getClipData().getItemCount();
                    results = new Uri[n];
                    for (int i = 0; i < n; i++) {
                        results[i] = data.getClipData().getItemAt(i).getUri();
                    }
                } else if (data.getData() != null) {
                    results = new Uri[]{data.getData()};
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        if (sheetLayer != null) {
            closeFullscreenSheet();
            return;
        }
        if (viewerLayer != null && viewerLayer.getVisibility() == View.VISIBLE) {
            viewerBackPressed();
            return;
        }
        if (wifiDialog != null && wifiDialog.isShowing()) {
            wifiDialog.dismiss();
            return;
        }
        if (loggedIn && currentTab != TAB_HOME) {
            switchTab(TAB_HOME);
            return;
        }
        super.onBackPressed();
    }
}
