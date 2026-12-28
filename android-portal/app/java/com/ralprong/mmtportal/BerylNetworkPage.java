package com.ralprong.mmtportal;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Beryl 7「网络来源」页：网线 WAN / USB 共享 / Wi-Fi 中转 三种上行统一管理。
 *
 * 全部通过 Beryl 7 本机接口 /cgi-bin/beryl-switch-api（BerylSwitchClient）完成：
 *  - 查看状态、扫描上游 Wi-Fi（走 Beryl 7 无线接口 iwinfo）、连接/断开/记住/遗忘上游；
 *  - 三种来源统一用 metric 优先级切换并校验出口 IP，失败自动恢复，可一键恢复到切换前；
 *  - 自动/手动模式与自动顺序（默认 网线 > USB > Wi-Fi 中转）。
 *
 * 安全：本页无需任何口令（Beryl 7 端仅允许局域网 192.168.10.x 调用）；上游 Wi-Fi 密码只发往
 *       Beryl 7 本机，不写入本机文件、不打印日志。
 */
class BerylNetworkPage implements TabPage {
    private final MainActivity act;
    private final DeviceStore store;

    private ScrollView scroll;
    private LinearLayout content;
    private LinearLayout srcBox;
    private LinearLayout modeBox;
    private LinearLayout wifiBox;
    private LinearLayout defBox;
    private LinearLayout hwBox;
    private LinearLayout usbDevBox;
    private TextView header;
    private TextView hint;

    private JSONObject lastStatus;
    private boolean busy = false;
    private boolean built = false;
    private boolean active = false;

    // 扫描弹窗
    private AlertDialog scanDialog;
    private TextView scanStatusView;
    private LinearLayout scanListBox;
    private ScrollView scanScroll;
    private final List<JSONObject> scanResults = new ArrayList<JSONObject>();

    // 已保存网络弹窗
    private AlertDialog savedDialog;
    private LinearLayout savedListBox;
    private TextView savedStatusView;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!active || scroll == null || !scroll.isAttachedToWindow()) {
                active = false;
                return;
            }
            if (!busy && lastStatus != null) {
                loadStatus(true);
            }
            act.main.postDelayed(this, 9000);
        }
    };

    BerylNetworkPage(MainActivity act) {
        this.act = act;
        this.store = act.devices;
    }

    @Override
    public View build() {
        scroll = new ScrollView(act);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setFillViewport(true);
        int side = act.pageSidePadding();
        scroll.setPadding(side, Ui.dp(act, 12), side, Ui.dp(act, 24));
        scroll.setClipToPadding(false);

        content = new LinearLayout(act);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        header = Ui.text(act, "", 14f, Ui.TEXT, true);
        content.addView(header);
        hint = Ui.text(act, "", 11.5f, Ui.MUTED, false);
        content.addView(hint, Ui.lpWithTop(4, act));

        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = Ui.lpMatch();
        blp.topMargin = Ui.dp(act, 10);
        bar.setLayoutParams(blp);
        TextView refresh = Ui.smallButton(act, "刷新状态", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadStatus(false);
            }
        });
        bar.addView(refresh, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView restore = Ui.smallButton(act, "恢复到切换前", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rlp.leftMargin = Ui.dp(act, 8);
        restore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmRestore();
            }
        });
        bar.addView(restore, rlp);
        content.addView(bar);

        content.addView(Ui.sectionTitle(act, "上行来源（统一 metric 优先级，数字越小越优先）"), Ui.lpWithTop(16, act));
        srcBox = new LinearLayout(act);
        srcBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(srcBox, Ui.lpWithTop(6, act));

        content.addView(Ui.sectionTitle(act, "自动模式与顺序"), Ui.lpWithTop(16, act));
        modeBox = new LinearLayout(act);
        modeBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(modeBox, Ui.lpWithTop(6, act));

        content.addView(Ui.sectionTitle(act, "Wi-Fi 中转（Beryl 7 连上游 Wi-Fi 当上行）"), Ui.lpWithTop(16, act));
        wifiBox = new LinearLayout(act);
        wifiBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(wifiBox, Ui.lpWithTop(6, act));

        content.addView(Ui.sectionTitle(act, "说明"), Ui.lpWithTop(16, act));
        TextView note = Ui.text(act,
                "· 网线 WAN：插网线自动 DHCP；USB 共享：华为随行 WiFi 3 Pro 接 USB 识别为 usb0；\n"
                        + "· Wi-Fi 中转：Beryl 7 以 STA 模式连上游 Wi-Fi（wwan），同时继续广播 RA-5G / RA-2.4G；\n"
                        + "· 扫描与连接都由 Beryl 7 无线接口执行（不是手机扫描结果）；\n"
                        + "· 三种来源统一用 uci network 接口 metric 切换：目标设为 10、其余顺延；切换前自动备份，切换后校验默认路由与出口 IP，失败自动恢复；\n"
                        + "· 自动模式按顺序使用第一个可用的上行，当前上行断开时内核自动落到下一种；手动选择后保持手动，直到切回自动；\n"
                        + "· 同频段提示：上游连 5G 时与 RA-5G 同在 5G 射频，RA-5G 会跟随上游信道且速度可能下降；建议上游连 2.4G、广播用 5G。\n"
                        + "· 需要网页认证（captive portal）的网络：连上后不会假装已联网，请用浏览器打开任意网页登录后再切换。",
                11.5f, Ui.MUTED, false);
        content.addView(note, Ui.lpWithTop(6, act));

        content.addView(Ui.sectionTitle(act, "接口定义（uci network）"), Ui.lpWithTop(16, act));
        defBox = new LinearLayout(act);
        defBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(defBox, Ui.lpWithTop(6, act));
        content.addView(Ui.sectionTitle(act, "硬件网卡（内核 /sys/class/net）"), Ui.lpWithTop(16, act));
        hwBox = new LinearLayout(act);
        hwBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(hwBox, Ui.lpWithTop(6, act));
        content.addView(Ui.sectionTitle(act, "USB 总线设备（/sys/bus/usb）"), Ui.lpWithTop(16, act));
        usbDevBox = new LinearLayout(act);
        usbDevBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(usbDevBox, Ui.lpWithTop(6, act));
        built = true;
        return scroll;
    }

    @Override
    public void onConfig(JSONObject config) {
    }

    @Override
    public void onStatus(JSONObject status) {
    }

    @Override
    public void onShown() {
        if (!built) {
            return;
        }
        active = true;
        String subnet = act.currentWifiSubnet();
        Device beryl = store.find("p:beryl7");
        String berylSubnet = beryl == null ? "192.168.10." : (beryl.host.contains(".")
                ? beryl.host.substring(0, beryl.host.lastIndexOf('.') + 1) : "192.168.10.");
        if (subnet == null || !subnet.startsWith(berylSubnet)) {
            header.setText("Beryl 7 未连接");
            hint.setText("请先连接 RA-5G（与 Beryl 7 处于同一网段 192.168.10.x），再查看或切换网络来源。");
            srcBox.removeAllViews();
            modeBox.removeAllViews();
            wifiBox.removeAllViews();
            return;
        }
        header.setText("Beryl 7 · 网络来源");
        hint.setText("正在读取当前状态…");
        loadStatus(false);
        act.main.removeCallbacks(ticker);
        act.main.postDelayed(ticker, 9000);
    }

    @Override
    public void onHidden() {
        active = false;
        act.main.removeCallbacks(ticker);
        dismissScanDialog();
        dismissSavedDialog();
    }

    // ---------------- client helpers ----------------

    private BerylSwitchClient client() {
        Device d = store.find("p:beryl7");
        String host = d == null ? "192.168.10.1" : d.host;
        int port = d == null ? 80 : d.port;
        String scheme = d == null ? "http" : d.scheme;
        return new BerylSwitchClient(scheme, host, port);
    }

    private static String s(JSONObject o, String k) {
        return o == null ? "" : o.optString(k, "");
    }

    private static String jstr(JSONObject o, String k, String def) {
        if (o == null || !o.has(k) || o.isNull(k)) {
            return def;
        }
        return o.optString(k, def);
    }

    private JSONObject wifi() {
        return lastStatus == null ? null : lastStatus.optJSONObject("wifi");
    }

    private JSONObject source(String id) {
        if (lastStatus == null) {
            return null;
        }
        JSONArray arr = lastStatus.optJSONArray("sources");
        if (arr == null) {
            return null;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && id.equals(o.optString("id"))) {
                return o;
            }
        }
        return null;
    }

    private void toast(String m) {
        if (m != null && !m.isEmpty()) {
            Ui.toast(act, m);
        }
    }

    private void showResult(String title, String msg) {
        if (msg == null || msg.isEmpty()) {
            msg = "完成";
        }
        new AlertDialog.Builder(act)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton("知道了", null)
                .show();
    }

    // ---------------- status ----------------

    private void loadStatus(final boolean silent) {
        if (busy) {
            return;
        }
        busy = true;
        if (!silent) {
            hint.setText("正在读取当前状态…");
        }
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                final JSONObject r = client().status();
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (!built || !active) {
                            return;
                        }
                        if (!r.optBoolean("ok", false)) {
                            String err = s(r, "error");
                            if ("bad_passcode".equals(err) || "setup_required".equals(err)) {
                                hint.setText("Beryl 7 上的接口还是旧版（仍要求口令）。请在 Beryl 7 上重新运行新版 install.sh 更新路由器端后，点「刷新状态」。");
                            } else {
                                hint.setText(s(r, "message").isEmpty()
                                        ? "读取状态失败，请确认已连接 RA-5G 且 Beryl 7 的 beryl-switch 已安装。" : s(r, "message"));
                            }
                            return;
                        }
                        lastStatus = r;
                        if (!silent || srcBox.getChildCount() == 0) {
                            hint.setText("已更新 · " + Ui.fmtClock(r.optLong("ts", 0)));
                        }
                        renderAll();
                    }
                });
            }
        });
    }

    private void renderAll() {
        renderSources();
        renderMode();
        renderWifi();
        renderDefs();
        renderHw();
        renderUsb();
    }

    // ---------------- render: sources ----------------

    private String badgeText(JSONObject src, boolean active) {
        if (active) {
            return "当前生效";
        }
        if (src.optBoolean("portal", false)) {
            return "需要网页认证";
        }
        if (src.optBoolean("online", src.optBoolean("up", false))) {
            return "在线";
        }
        if ("wwan".equals(src.optString("id"))) {
            return "未连接";
        }
        return "离线";
    }

    private int badgeColor(JSONObject src, boolean active) {
        if (active) {
            return Ui.ACCENT;
        }
        if (src.optBoolean("portal", false)) {
            return Ui.WARN;
        }
        if (src.optBoolean("online", src.optBoolean("up", false))) {
            return Ui.GREEN;
        }
        return Ui.MUTED;
    }

    private void renderSources() {
        srcBox.removeAllViews();
        if (lastStatus == null) {
            return;
        }
        JSONArray arr = lastStatus.optJSONArray("sources");
        JSONObject w = wifi();
        if (arr == null || arr.length() == 0) {
            srcBox.addView(Ui.text(act, "未读取到上行来源（检查 Beryl 7 的 /etc/beryl-switch/sources.conf）", 12f, Ui.MUTED, false));
            return;
        }
        String mode = s(lastStatus, "mode");
        for (int i = 0; i < arr.length(); i++) {
            final JSONObject src = arr.optJSONObject(i);
            if (src == null) {
                continue;
            }
            final String id = src.optString("id");
            final boolean isWifi = "wwan".equals(id);
            boolean up = src.optBoolean("up", false);
            boolean online = src.optBoolean("online", up);
            boolean portal = src.optBoolean("portal", false);
            boolean activeSrc = src.optBoolean("active", false);
            String label = isWifi ? "Wi-Fi 中转" : src.optString("label");

            LinearLayout card = Ui.card(act);
            if (activeSrc) {
                card.setBackground(Ui.rounded(act, Ui.PANEL, 14f, Ui.BTN_PRIMARY_LINE, 1.2f));
            }
            LinearLayout head = new LinearLayout(act);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            int dotColor = activeSrc ? Ui.ACCENT : (portal ? Ui.WARN : (online ? Ui.GREEN : Ui.DIM));
            head.addView(Ui.dot(act, dotColor, 8));
            TextView name = Ui.text(act, label, 13.5f, Ui.TEXT, true);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nlp.leftMargin = Ui.dp(act, 8);
            head.addView(name, nlp);
            if (activeSrc) {
                head.addView(Ui.badge(act, "当前生效", Ui.ACCENT));
                if (mode.isEmpty() || "auto".equals(mode)) {
                    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    mlp.leftMargin = Ui.dp(act, 4);
                    head.addView(Ui.badge(act, "自动", Ui.MUTED), mlp);
                }
            } else {
                head.addView(Ui.badge(act, badgeText(src, false), badgeColor(src, false)));
            }
            card.addView(head);

            String iface = src.optString("iface");
            String dev = src.optString("device");
            card.addView(Ui.kvRow(act, "接口 / 设备", iface + (dev.isEmpty() ? "" : " / " + dev)));
            if (isWifi) {
                String ssid = src.optString("ssid");
                card.addView(Ui.kvRow(act, "上游 SSID", up && !ssid.isEmpty() ? ssid : "未连接"));
                String sig = src.optString("signal");
                String sigTxt = "-";
                if (up && !sig.isEmpty()) {
                    sigTxt = sig + " dBm";
                    if (w != null && w.optInt("signal_pct", -1) >= 0) {
                        sigTxt += "（" + w.optInt("signal_pct") + "%）";
                    }
                }
                card.addView(Ui.kvRow(act, "信号强度", sigTxt));
                String band = w == null ? "" : w.optString("band");
                String ch = w == null ? "" : jstr(w, "channel", "");
                card.addView(Ui.kvRow(act, "上游频段 / 信道", up ? ((band.isEmpty() ? "-" : band) + (ch.isEmpty() ? "" : " · 信道 " + ch)) : "-"));
                String apss = w == null ? "" : w.optString("ap_ssid");
                boolean apok = w != null && w.optBoolean("ap_ok", false);
                card.addView(Ui.kvRow(act, "广播（" + (apss.isEmpty() ? "RA-5G" : apss) + "）", apok ? "广播正常" : "未广播"));
            }
            card.addView(Ui.kvRow(act, "IPv4", src.optString("ip").isEmpty() ? "-" : src.optString("ip")));
            card.addView(Ui.kvRow(act, "网关", src.optString("gateway").isEmpty() ? "-" : src.optString("gateway")));
            String lat = src.optString("latency_ms");
            card.addView(Ui.kvRow(act, "延迟（ping 网关）", up ? (lat.isEmpty() ? "无响应" : lat + " ms") : "-"));
            card.addView(Ui.kvRow(act, "metric（越小越优先）", src.optString("metric")));

            String note = src.optString("note");
            if (!note.isEmpty()) {
                TextView nt = Ui.text(act, note, 11.5f, portal ? Ui.WARN : Ui.MUTED, false);
                LinearLayout.LayoutParams nlp2 = Ui.lpWithTop(6, act);
                card.addView(nt, nlp2);
            }
            if (isWifi && w != null) {
                String warn = w.optString("dual_band_warn");
                if (!warn.isEmpty()) {
                    TextView wt = Ui.text(act, "⚠ " + warn, 11.5f, Ui.WARN, false);
                    wt.setBackground(Ui.rounded(act, 0x33241F10, 8f, 0x665C4A1F, 1f));
                    wt.setPadding(Ui.dp(act, 8), Ui.dp(act, 6), Ui.dp(act, 8), Ui.dp(act, 6));
                    LinearLayout.LayoutParams wlp = Ui.lpWithTop(8, act);
                    card.addView(wt, wlp);
                }
                String le = w.optString("last_error_msg");
                if (!up && !le.isEmpty()) {
                    card.addView(Ui.text(act, "上次连接失败：" + le, 11.5f, Ui.DANGER, false), Ui.lpWithTop(6, act));
                }
            }

            // 操作按钮
            if (isWifi) {
                LinearLayout btns = new LinearLayout(act);
                btns.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams blp = Ui.lpWithTop(10, act);
                btns.setLayoutParams(blp);
                final boolean canSwitch = up && online && !activeSrc && !portal && !busy;
                TextView use = Ui.smallButton(act, activeSrc ? "当前来源" : "设为优先", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
                use.setEnabled(canSwitch);
                use.setAlpha(canSwitch ? 1f : 0.45f);
                use.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        confirmSwitch("wwan");
                    }
                });
                btns.addView(use, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView scanBtn = Ui.smallButton(act, "扫描上游 Wi-Fi", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f);
                slp.leftMargin = Ui.dp(act, 6);
                scanBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showScanDialog();
                    }
                });
                btns.addView(scanBtn, slp);

                TextView savedBtn = Ui.smallButton(act, "已保存(" + lastStatus.optInt("saved_count", 0) + ")", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
                LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.95f);
                svlp.leftMargin = Ui.dp(act, 6);
                savedBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showSavedDialog();
                    }
                });
                btns.addView(savedBtn, svlp);
                card.addView(btns);

                if (w != null && (w.optBoolean("configured", false) || w.optBoolean("connected", false))) {
                    TextView disc = Ui.smallButton(act, "断开中转（关闭 STA，恢复仅网线/USB）", Ui.BTN_DANGER, Ui.BTN_DANGER_LINE, Ui.TEXT);
                    LinearLayout.LayoutParams dlp = Ui.lpWithTop(8, act);
                    disc.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            confirmDisconnect();
                        }
                    });
                    card.addView(disc, dlp);
                }
            } else {
                LinearLayout btns = new LinearLayout(act);
                btns.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams blp = Ui.lpWithTop(8, act);
                btns.setLayoutParams(blp);
                final boolean canSwitch = up && online && !activeSrc && !busy;
                TextView use = Ui.smallButton(act, activeSrc ? "当前来源" : "设为优先", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
                use.setEnabled(canSwitch);
                use.setAlpha(canSwitch ? 1f : 0.45f);
                final String fid = id;
                use.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        confirmSwitch(fid);
                    }
                });
                btns.addView(use, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                card.addView(btns);
            }
            srcBox.addView(card, Ui.lpWithTop(8, act));
        }
    }

    // ---------------- render: auto mode & order ----------------

    private String labelOf(String id) {
        if ("wan".equals(id)) {
            return "网线 WAN";
        }
        if ("usb".equals(id)) {
            return "USB 共享";
        }
        if ("wwan".equals(id)) {
            return "Wi-Fi 中转";
        }
        return id;
    }

    private void renderMode() {
        modeBox.removeAllViews();
        if (lastStatus == null) {
            return;
        }
        final String mode = s(lastStatus, "mode");
        boolean auto = !"manual".equals(mode);
        final List<String> order = new ArrayList<String>();
        JSONArray oa = lastStatus.optJSONArray("order");
        if (oa != null) {
            for (int i = 0; i < oa.length(); i++) {
                order.add(oa.optString(i));
            }
        }
        LinearLayout card = Ui.card(act);
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = Ui.text(act, "当前模式", 13f, Ui.TEXT, true);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(Ui.badge(act, auto ? "自动" : "手动", auto ? Ui.GREEN : Ui.ACCENT));
        card.addView(head);
        String desc = auto
                ? "自动：按下面顺序使用第一个可用的上行；当前上行断开（拔网线 / 拔 USB / 上游 Wi-Fi 断开）时内核自动落到下一种。"
                : "手动：保持当前优先级（上次手动切换的来源为最高），插回其他上行不会自动抢占；点「切换为自动」恢复按顺序自动选择。";
        card.addView(Ui.text(act, desc, 11.5f, Ui.MUTED, false), Ui.lpWithTop(6, act));

        // 顺序列表
        for (int i = 0; i < order.size(); i++) {
            final int idx = i;
            final String id = order.get(i);
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(act, 5), 0, Ui.dp(act, 5));
            TextView num = Ui.text(act, (i + 1) + ".", 12.5f, Ui.MUTED, false);
            row.addView(num, new LinearLayout.LayoutParams(Ui.dp(act, 22), ViewGroup.LayoutParams.WRAP_CONTENT));
            JSONObject src = source(id);
            String extra = "";
            if (src != null) {
                extra = " · metric " + src.optString("metric");
                if (src.optBoolean("up", false) && src.optBoolean("online", src.optBoolean("up", false))) {
                    extra += " · 可用";
                } else {
                    extra += " · 不可用";
                }
            }
            TextView nm = Ui.text(act, labelOf(id) + extra, 12.5f, Ui.TEXT, false);
            row.addView(nm, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView upBtn = Ui.smallButton(act, "↑", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
            upBtn.setEnabled(idx > 0 && !busy);
            upBtn.setAlpha((idx > 0 && !busy) ? 1f : 0.35f);
            upBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (idx <= 0) {
                        return;
                    }
                    List<String> next = new ArrayList<String>(order);
                    String tmp = next.get(idx - 1);
                    next.set(idx - 1, next.get(idx));
                    next.set(idx, tmp);
                    applyOrder(next);
                }
            });
            row.addView(upBtn);
            TextView dnBtn = Ui.smallButton(act, "↓", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.leftMargin = Ui.dp(act, 6);
            dnBtn.setEnabled(idx < order.size() - 1 && !busy);
            dnBtn.setAlpha((idx < order.size() - 1 && !busy) ? 1f : 0.35f);
            dnBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (idx >= order.size() - 1) {
                        return;
                    }
                    List<String> next = new ArrayList<String>(order);
                    String tmp = next.get(idx + 1);
                    next.set(idx + 1, next.get(idx));
                    next.set(idx, tmp);
                    applyOrder(next);
                }
            });
            row.addView(dnBtn, dlp);
            card.addView(row);
        }
        TextView hint2 = Ui.text(act, "↑ ↓ 调整顺序后立即保存；自动模式下同步重排 metric（10 / 20 / 30）。", 11f, Ui.MUTED, false);
        card.addView(hint2, Ui.lpWithTop(4, act));

        TextView toggle = Ui.smallButton(act, auto ? "切换为手动模式" : "切换为自动模式", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        LinearLayout.LayoutParams tlp = Ui.lpWithTop(10, act);
        toggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmMode(auto ? "manual" : "auto");
            }
        });
        card.addView(toggle, tlp);
        modeBox.addView(card, Ui.lpWithTop(8, act));
    }

    // ---------------- render: wifi details ----------------

    private void renderWifi() {
        wifiBox.removeAllViews();
        if (lastStatus == null) {
            return;
        }
        JSONObject w = wifi();
        if (w == null) {
            return;
        }
        boolean configured = w.optBoolean("configured", false);
        boolean connected = w.optBoolean("connected", false);
        boolean portal = w.optBoolean("portal", false);
        boolean internet = w.optBoolean("internet", false);
        LinearLayout card = Ui.card(act);
        if (!connected) {
            card.addView(Ui.kvRow(act, "状态", configured ? "未连接（已配置 STA，正在重连或上游不可用）" : "未连接"));
            card.addView(Ui.text(act,
                    "未连接上游 Wi-Fi。点下方「扫描上游 Wi-Fi」列出周围网络（由 Beryl 7 无线接口扫描），选一个输入密码即可连接；"
                            + "连过后会记住，下次可在「已保存」里一键重连。",
                    11.5f, Ui.MUTED, false), Ui.lpWithTop(6, act));
        } else {
            card.addView(Ui.kvRow(act, "上游 SSID", w.optString("ssid")));
            String stateTxt;
            int stateColor;
            if (portal) {
                stateTxt = "需要网页认证";
                stateColor = Ui.WARN;
            } else if (internet) {
                stateTxt = "在线";
                stateColor = Ui.GREEN;
            } else {
                stateTxt = "无法访问外网";
                stateColor = Ui.WARN;
            }
            card.addView(Ui.kvRow(act, "联网状态", stateTxt));
            String sig = jstr(w, "signal", "");
            card.addView(Ui.kvRow(act, "信号强度", sig.isEmpty() ? "-" : (sig + " dBm（" + w.optInt("signal_pct", 0) + "%）")));
            String band = w.optString("band");
            String ch = jstr(w, "channel", "");
            card.addView(Ui.kvRow(act, "上游频段 / 信道", (band.isEmpty() ? "-" : band) + (ch.isEmpty() ? "" : " · 信道 " + ch)));
            card.addView(Ui.kvRow(act, "上游射频", w.optString("radio") + "（STA）"));
            card.addView(Ui.kvRow(act, "广播射频", w.optString("ap_radio") + "（" + w.optString("ap_ssid") + "，"
                    + (w.optBoolean("ap_ok", false) ? "广播正常" : "未广播") + "）"));
            card.addView(Ui.kvRow(act, "IP 地址", w.optString("ip")));
            card.addView(Ui.kvRow(act, "网关", w.optString("gateway")));
            String lat = w.optString("latency_ms");
            card.addView(Ui.kvRow(act, "延迟（ping 网关）", lat.isEmpty() ? "无响应" : lat + " ms"));
            long up = w.optLong("uptime", 0);
            card.addView(Ui.kvRow(act, "在线时长", up > 0 ? Ui.fmtDur(up) : "-"));

            String pmsg = w.optString("portal_message");
            if (!pmsg.isEmpty()) {
                TextView pt = Ui.text(act, "⚠ " + pmsg, 12f, portal ? Ui.WARN : Ui.DANGER, true);
                pt.setBackground(Ui.rounded(act, 0x33241F10, 8f, 0x665C4A1F, 1f));
                pt.setPadding(Ui.dp(act, 10), Ui.dp(act, 8), Ui.dp(act, 10), Ui.dp(act, 8));
                card.addView(pt, Ui.lpWithTop(8, act));
            }
            String warn = w.optString("dual_band_warn");
            if (!warn.isEmpty()) {
                TextView wt = Ui.text(act, "⚠ " + warn, 11.5f, Ui.WARN, false);
                wt.setBackground(Ui.rounded(act, 0x33241F10, 8f, 0x665C4A1F, 1f));
                wt.setPadding(Ui.dp(act, 10), Ui.dp(act, 8), Ui.dp(act, 10), Ui.dp(act, 8));
                card.addView(wt, Ui.lpWithTop(8, act));
            }
        }
        String le = w.optString("last_error_msg");
        if (!connected && !le.isEmpty()) {
            card.addView(Ui.text(act, "上次连接失败：" + le, 11.5f, Ui.DANGER, false), Ui.lpWithTop(6, act));
        }
        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = Ui.lpWithTop(10, act);
        btns.setLayoutParams(blp);
        TextView scanBtn = Ui.smallButton(act, "扫描上游 Wi-Fi", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        scanBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showScanDialog();
            }
        });
        btns.addView(scanBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView savedBtn = Ui.smallButton(act, "已保存网络（" + lastStatus.optInt("saved_count", 0) + "）", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        slp.leftMargin = Ui.dp(act, 8);
        savedBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSavedDialog();
            }
        });
        btns.addView(savedBtn, slp);
        card.addView(btns);
        wifiBox.addView(card, Ui.lpWithTop(8, act));
    }

    private void renderDefs() {
        defBox.removeAllViews();
        if (lastStatus == null) {
            return;
        }
        JSONArray arr = lastStatus.optJSONArray("defs");
        if (arr == null || arr.length() == 0) {
            defBox.addView(Ui.text(act, "未读取到接口定义", 12f, Ui.MUTED, false));
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject d = arr.optJSONObject(i);
            if (d == null) {
                continue;
            }
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(act, 4), 0, Ui.dp(act, 4));
            TextView k = Ui.text(act, d.optString("name"), 12.5f, Ui.TEXT, true);
            row.addView(k, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            String label = d.optString("proto") + (d.optString("device").isEmpty() ? "" : " · " + d.optString("device"));
            String met = d.optString("metric");
            if (!met.isEmpty()) {
                label += " · metric " + met;
            }
            row.addView(Ui.text(act, label, 12f, Ui.MUTED, false));
            defBox.addView(row);
        }
    }

    private void renderHw() {
        hwBox.removeAllViews();
        if (lastStatus == null) {
            return;
        }
        JSONArray arr = lastStatus.optJSONArray("hw");
        if (arr == null || arr.length() == 0) {
            hwBox.addView(Ui.text(act, "未读取到网卡列表", 12f, Ui.MUTED, false));
            return;
        }
        boolean usbSeen = false;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            String n = arr.optString(i);
            String low = n.toLowerCase(Locale.US);
            boolean isUsb = low.startsWith("usb") || low.contains("rndis") || low.contains("ecm");
            usbSeen |= isUsb;
            if (sb.length() > 0) {
                sb.append("   ");
            }
            sb.append(n);
            if (isUsb) {
                sb.append("（USB 网卡）");
            }
        }
        hwBox.addView(Ui.text(act, sb.toString(), 12f, Ui.TEXT, false));
        if (!usbSeen) {
            hwBox.addView(Ui.text(act,
                    "未发现 USB 网卡（usb0/rndis/ecm）。请确认华为随行 WiFi 已插入 Beryl 7 的 USB 口，并等待约 10 秒后刷新。",
                    11.5f, Ui.MUTED, false), Ui.lpWithTop(6, act));
        }
    }

    private void renderUsb() {
        usbDevBox.removeAllViews();
        if (lastStatus == null) {
            return;
        }
        JSONArray arr = lastStatus.optJSONArray("usb");
        if (arr == null || arr.length() == 0) {
            usbDevBox.addView(Ui.text(act, "未发现 USB 设备", 12f, Ui.MUTED, false));
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(arr.optString(i));
        }
        usbDevBox.addView(Ui.text(act, sb.toString(), 12f, Ui.TEXT, false));
    }

    // ---------------- scan dialog ----------------

    private void dismissScanDialog() {
        if (scanDialog != null) {
            try {
                scanDialog.dismiss();
            } catch (Exception ignored) {
            }
        }
        scanDialog = null;
        scanStatusView = null;
        scanListBox = null;
        scanScroll = null;
    }

    private void showScanDialog() {
        if (busy) {
            return;
        }
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.dp(act, 18), Ui.dp(act, 12), Ui.dp(act, 18), Ui.dp(act, 4));

        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(act, "扫描上游 Wi-Fi", 15f, Ui.TEXT, true);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView refresh = Ui.smallButton(act, "刷新", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runScan();
            }
        });
        top.addView(refresh);
        root.addView(top);

        TextView sub = Ui.text(act,
                "由 Beryl 7 无线接口扫描（不是手机扫描结果）；按信号强弱排序；在列表顶部下拉可刷新；点一个网络连接。",
                11f, Ui.MUTED, false);
        root.addView(sub, Ui.lpWithTop(4, act));

        scanStatusView = Ui.text(act, "正在扫描…", 12f, Ui.ACCENT, false);
        root.addView(scanStatusView, Ui.lpWithTop(8, act));

        scanScroll = new ScrollView(act);
        scanScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 360)));
        scanListBox = new LinearLayout(act);
        scanListBox.setOrientation(LinearLayout.VERTICAL);
        scanScroll.addView(scanListBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 下拉刷新：列表在顶部时向下拖超过阈值触发重新扫描
        scanScroll.setOnTouchListener(new View.OnTouchListener() {
            float downY = 0;

            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                    downY = ev.getY();
                } else if (ev.getAction() == MotionEvent.ACTION_UP) {
                    if (scanScroll != null && scanScroll.getScrollY() == 0 && (ev.getY() - downY) > Ui.dp(act, 110)) {
                        runScan();
                    }
                }
                return false;
            }
        });
        root.addView(scanScroll);

        scanDialog = new AlertDialog.Builder(act)
                .setView(root)
                .setNegativeButton("关闭", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dismissScanDialog();
                    }
                })
                .setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override
                    public void onDismiss(DialogInterface dialog) {
                        if (scanDialog == dialog) {
                            scanDialog = null;
                        }
                    }
                })
                .show();
        runScan();
    }

    private void runScan() {
        if (busy) {
            return;
        }
        busy = true;
        if (scanStatusView != null) {
            scanStatusView.setText("正在扫描（Beryl 7 双频扫描，最长约 15 秒）…");
        }
        if (scanListBox != null) {
            scanListBox.removeAllViews();
        }
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                final JSONObject r = client().scan();
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (scanDialog == null || scanListBox == null) {
                            return;
                        }
                        if (!r.optBoolean("ok", false)) {
                            String m = s(r, "message");
                            if (m.isEmpty()) {
                                m = "扫描失败或超时，请确认 Beryl 7 无线正常后重试。";
                            }
                            scanStatusView.setText(m);
                            scanStatusView.setTextColor(Ui.DANGER);
                            return;
                        }
                        scanResults.clear();
                        JSONArray aps = r.optJSONArray("aps");
                        int n = aps == null ? 0 : aps.length();
                        for (int i = 0; i < n; i++) {
                            JSONObject o = aps.optJSONObject(i);
                            if (o != null) {
                                scanResults.add(o);
                            }
                        }
                        scanStatusView.setTextColor(Ui.MUTED);
                        scanStatusView.setText("发现 " + scanResults.size() + " 个网络（Beryl 7 扫描 · " + Ui.fmtClock(r.optLong("ts", 0)) + "）");
                        renderScanList();
                    }
                });
            }
        });
    }

    private void renderScanList() {
        if (scanListBox == null) {
            return;
        }
        scanListBox.removeAllViews();
        if (scanResults.isEmpty()) {
            scanListBox.addView(Ui.text(act, "未扫描到 Wi-Fi（请确认 Beryl 7 无线已启用且在信号范围内）", 12f, Ui.MUTED, false));
            return;
        }
        for (int i = 0; i < scanResults.size(); i++) {
            final JSONObject ap = scanResults.get(i);
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackground(Ui.pressable(act, Ui.PANEL2, Ui.LINE, 1f, 10f));
            row.setPadding(Ui.dp(act, 12), Ui.dp(act, 9), Ui.dp(act, 12), Ui.dp(act, 9));
            row.setClickable(true);
            LinearLayout.LayoutParams rlp = Ui.lpMatch();
            rlp.topMargin = Ui.dp(act, 8);
            row.setLayoutParams(rlp);

            LinearLayout line1 = new LinearLayout(act);
            line1.setOrientation(LinearLayout.HORIZONTAL);
            line1.setGravity(Gravity.CENTER_VERTICAL);
            TextView ssid = Ui.text(act, ap.optString("ssid"), 13.5f, Ui.TEXT, true);
            line1.addView(ssid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            line1.addView(Ui.badge(act, ap.optString("band"), "5G".equals(ap.optString("band")) ? Ui.PURPLE : Ui.ACCENT));
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.leftMargin = Ui.dp(act, 5);
            line1.addView(Ui.badge(act, ap.optBoolean("encrypted", true) ? "加密" : "开放",
                    ap.optBoolean("encrypted", true) ? Ui.MUTED : Ui.GREEN), elp);
            row.addView(line1);

            int sig = ap.optInt("signal", -99);
            int pct = ap.optInt("signal_pct", 0);
            String sigTxt = "信号 " + sig + " dBm（" + pct + "%）";
            if (ap.optBoolean("same_band", false)) {
                sigTxt += " · 与 RA-5G 同为 5G（同频段共存）";
            }
            TextView line2 = Ui.text(act, sigTxt, 11.5f, ap.optBoolean("same_band", false) ? Ui.WARN : Ui.MUTED, false);
            row.addView(line2, Ui.lpWithTop(3, act));
            if (!ap.optString("encryption").isEmpty() && ap.optBoolean("encrypted", true)) {
                row.addView(Ui.text(act, ap.optString("encryption"), 11f, Ui.DIM, false), Ui.lpWithTop(2, act));
            }
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismissScanDialog();
                    showConnectDialog(ap);
                }
            });
            scanListBox.addView(row);
        }
    }

    // ---------------- connect dialog ----------------

    private void showConnectDialog(final JSONObject ap) {
        final String ssid = ap.optString("ssid");
        final String bandKey = ap.optString("band_key", "auto");
        final boolean encrypted = ap.optBoolean("encrypted", true);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(act, 20), Ui.dp(act, 10), Ui.dp(act, 20), Ui.dp(act, 4));

        box.addView(Ui.text(act, "SSID：" + ssid, 13f, Ui.TEXT, true));
        String info = "频段：" + ap.optString("band") + " · 信号：" + ap.optInt("signal", -99) + " dBm"
                + " · " + (encrypted ? "加密（" + ap.optString("encryption") + "）" : "开放网络");
        box.addView(Ui.text(act, info, 11.5f, Ui.MUTED, false), Ui.lpWithTop(4, act));
        if (ap.optBoolean("same_band", false)) {
            TextView wt = Ui.text(act,
                    "⚠ 该网络在 5G 频段，与 RA-5G 同频段共存：RA-5G 会跟随上游信道，速度可能下降。若同一 SSID 有 2.4G 频段，建议改选 2.4G（上游连 2.4G、广播用 5G）。",
                    11.5f, Ui.WARN, false);
            box.addView(wt, Ui.lpWithTop(6, act));
        }

        final EditText et = new EditText(act);
        et.setHint(encrypted ? "上游 Wi-Fi 密码" : "开放网络，无需密码");
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        et.setSingleLine(true);
        et.setTextColor(Ui.TEXT);
        et.setHintTextColor(Ui.DIM);
        et.setEnabled(encrypted);
        box.addView(et, Ui.lpWithTop(10, act));

        final CheckBox remember = new CheckBox(act);
        remember.setText("记住此网络（下次一键重连）");
        remember.setTextColor(Ui.TEXT);
        remember.setTextSize(12.5f);
        remember.setChecked(true);
        box.addView(remember, Ui.lpWithTop(4, act));

        TextView note = Ui.text(act,
                "密码只保存在 Beryl 7 本机配置（/etc/config/wireless 与 beryl_switch），不会写入日志或报告。"
                        + "连接最长约 30 秒，失败会给出原因并自动回滚。",
                11f, Ui.MUTED, false);
        box.addView(note, Ui.lpWithTop(4, act));

        new AlertDialog.Builder(act)
                .setTitle("连接上游 Wi-Fi")
                .setView(box)
                .setPositiveButton("连接", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String key = encrypted ? et.getText().toString() : "";
                        if (encrypted && key.isEmpty()) {
                            toast("请输入密码（开放网络请直接点连接）");
                            return;
                        }
                        doConnect(ssid, key, bandKey, remember.isChecked(), false);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doConnect(final String ssid, final String key, final String band, final boolean remember, final boolean reconnect) {
        if (busy) {
            return;
        }
        busy = true;
        hint.setText("正在连接「" + ssid + "」…（最长约 30 秒）");
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                BerylSwitchClient c = client();
                final JSONObject r = reconnect ? c.reconnect( ssid) : c.connect( ssid, key, band, remember);
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (r.optBoolean("ok", false)) {
                            String msg = s(r, "message");
                            if (r.optBoolean("portal", false)) {
                                String pm = s(r, "portal_message");
                                if (!pm.isEmpty() && !msg.contains(pm)) {
                                    msg = msg + "\n\n" + pm;
                                }
                            }
                            String warn = s(r, "warning");
                            if (!warn.isEmpty()) {
                                msg = msg + "\n\n提示：" + warn;
                            }
                            hint.setText("已连接「" + ssid + "」");
                            showResult(r.optBoolean("portal", false) ? "已连接（需要网页认证）" : "连接成功", msg);
                            loadStatus(false);
                        } else {
                            String em = s(r, "message");
                            if (em.isEmpty()) {
                                em = "连接失败（超时或 Beryl 7 无响应），请检查上游 Wi-Fi 是否可用后重试。";
                            }
                            if (r.optBoolean("restored", false)) {
                                em = em + "\n\n已自动回滚无线配置，RA-5G 广播保持正常。";
                            }
                            hint.setText("连接失败：" + em.replace("\n", " "));
                            showResult("连接失败", em);
                            loadStatus(true);
                        }
                    }
                });
            }
        });
    }

    // ---------------- saved networks dialog ----------------

    private void dismissSavedDialog() {
        if (savedDialog != null) {
            try {
                savedDialog.dismiss();
            } catch (Exception ignored) {
            }
        }
        savedDialog = null;
        savedListBox = null;
        savedStatusView = null;
    }

    private void showSavedDialog() {
        if (busy) {
            return;
        }
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.dp(act, 18), Ui.dp(act, 12), Ui.dp(act, 18), Ui.dp(act, 4));
        TextView title = Ui.text(act, "已记住的上游 Wi-Fi", 15f, Ui.TEXT, true);
        root.addView(title);
        root.addView(Ui.text(act, "保存在 Beryl 7 本机（不含明文回传）；点「一键重连」立即连接，点「删除」移除记住的网络。",
                11f, Ui.MUTED, false), Ui.lpWithTop(4, act));
        savedStatusView = Ui.text(act, "正在读取…", 12f, Ui.ACCENT, false);
        root.addView(savedStatusView, Ui.lpWithTop(8, act));
        ScrollView sv = new ScrollView(act);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 320)));
        savedListBox = new LinearLayout(act);
        savedListBox.setOrientation(LinearLayout.VERTICAL);
        sv.addView(savedListBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv);
        savedDialog = new AlertDialog.Builder(act)
                .setView(root)
                .setNegativeButton("关闭", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dismissSavedDialog();
                    }
                })
                .setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override
                    public void onDismiss(DialogInterface dialog) {
                        if (savedDialog == dialog) {
                            savedDialog = null;
                        }
                    }
                })
                .show();
        loadSavedList();
    }

    private void loadSavedList() {
        if (busy) {
            return;
        }
        busy = true;
        if (savedStatusView != null) {
            savedStatusView.setText("正在读取…");
            savedStatusView.setTextColor(Ui.ACCENT);
        }
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                final JSONObject r = client().saved();
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (savedDialog == null || savedListBox == null) {
                            return;
                        }
                        if (!r.optBoolean("ok", false)) {
                            savedStatusView.setText(s(r, "message").isEmpty() ? "读取失败" : s(r, "message"));
                            savedStatusView.setTextColor(Ui.DANGER);
                            return;
                        }
                        renderSavedList(r.optJSONArray("saved"));
                    }
                });
            }
        });
    }

    private void renderSavedList(JSONArray saved) {
        if (savedListBox == null) {
            return;
        }
        savedListBox.removeAllViews();
        int n = saved == null ? 0 : saved.length();
        if (savedStatusView != null) {
            savedStatusView.setTextColor(Ui.MUTED);
            savedStatusView.setText(n == 0 ? "还没有记住的上游 Wi-Fi" : ("共 " + n + " 个"));
        }
        if (n == 0) {
            savedListBox.addView(Ui.text(act,
                    "连接一次并勾选「记住此网络」后会出现在这里。",
                    12f, Ui.MUTED, false), Ui.lpWithTop(6, act));
            return;
        }
        for (int i = 0; i < n; i++) {
            final JSONObject o = saved.optJSONObject(i);
            if (o == null) {
                continue;
            }
            final String ssid = o.optString("ssid");
            boolean connected = o.optBoolean("connected", false);
            LinearLayout card = Ui.subCard(act);
            LinearLayout.LayoutParams clp = Ui.lpWithTop(8, act);
            card.setLayoutParams(clp);
            LinearLayout head = new LinearLayout(act);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView nm = Ui.text(act, ssid, 13f, Ui.TEXT, true);
            head.addView(nm, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (connected) {
                head.addView(Ui.badge(act, "已连接", Ui.GREEN));
            } else {
                head.addView(Ui.badge(act, o.optString("band"), "5G".equals(o.optString("band")) ? Ui.PURPLE : Ui.ACCENT));
            }
            card.addView(head);
            long ts = o.optLong("ts", 0);
            String sub = "上次连接：" + (ts > 0 ? Ui.fmtTime(ts) : "-") + (o.optString("encryption").equals("none") ? " · 开放" : " · 已存密码");
            card.addView(Ui.text(act, sub, 11f, Ui.MUTED, false), Ui.lpWithTop(3, act));

            LinearLayout btns = new LinearLayout(act);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams blp = Ui.lpWithTop(8, act);
            btns.setLayoutParams(blp);
            TextView re = Ui.smallButton(act, "一键重连", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
            re.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismissSavedDialog();
                    doConnect(ssid, "", "auto", true, true);
                }
            });
            btns.addView(re, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView del = Ui.smallButton(act, "删除", Ui.BTN_DANGER, Ui.BTN_DANGER_LINE, Ui.TEXT);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f);
            dlp.leftMargin = Ui.dp(act, 8);
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmForget(ssid, connected);
                }
            });
            btns.addView(del, dlp);
            card.addView(btns);
            savedListBox.addView(card);
        }
    }

    private void confirmForget(final String ssid, final boolean connected) {
        String msg = "删除记住的网络「" + ssid + "」？\n\n将同时删除 Beryl 7 上保存的该网络配置（SSID + 密码）。";
        if (connected) {
            msg += "\n该网络当前正在使用，删除会同时断开中转（RA-5G 广播不受影响）。";
        }
        new AlertDialog.Builder(act)
                .setTitle("删除记住的网络")
                .setMessage(msg)
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        doForget(ssid);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doForget(final String ssid) {
        if (busy) {
            return;
        }
        busy = true;
        hint.setText("正在删除「" + ssid + "」…");
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                final JSONObject r = client().forget( ssid);
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (r.optBoolean("ok", false)) {
                            toast(s(r, "message").isEmpty() ? "已删除" : s(r, "message"));
                        } else {
                            showResult("删除失败", s(r, "message").isEmpty() ? "删除失败，请重试。" : s(r, "message"));
                        }
                        if (savedDialog != null) {
                            loadSavedList();
                        }
                        loadStatus(true);
                    }
                });
            }
        });
    }

    // ---------------- disconnect / switch / mode / order / restore ----------------

    private void confirmDisconnect() {
        new AlertDialog.Builder(act)
                .setTitle("断开 Wi-Fi 中转")
                .setMessage("将断开上游 Wi-Fi 并关闭 STA，恢复到只有网线 / USB 的状态。\n\n"
                        + "· RA-5G 广播不受影响；\n"
                        + "· 记住的上游网络列表保留，之后可一键重连；\n"
                        + "· 如果当前默认路由走的是 Wi-Fi 中转，会自动落回网线 / USB。\n\n是否继续？")
                .setPositiveButton("断开", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        doDisconnect();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doDisconnect() {
        if (busy) {
            return;
        }
        busy = true;
        hint.setText("正在断开上游 Wi-Fi 并恢复 RA-5G…");
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                final JSONObject r = client().disconnect();
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (r.optBoolean("ok", false)) {
                            hint.setText("已断开 Wi-Fi 中转");
                            showResult("已断开中转", s(r, "message"));
                        } else {
                            hint.setText("断开中转失败");
                            showResult("断开中转失败", s(r, "message"));
                        }
                        loadStatus(true);
                    }
                });
            }
        });
    }

    private void confirmSwitch(final String id) {
        String label = labelOf(id);
        new AlertDialog.Builder(act)
                .setTitle("切换上行来源")
                .setMessage("将把「" + label + "」设为最高优先级（metric 最小），其余来源顺延。\n\n"
                        + "· 切换前自动备份 network 配置；\n"
                        + "· 切换后校验默认路由与出口 IP，未通过会自动恢复原配置；\n"
                        + "· 之后模式变为「手动」，不会因插拔其他上行自动抢占；切回自动请在「自动模式与顺序」里操作；\n"
                        + "· 如需回退，可点「恢复到切换前」。\n\n是否继续？")
                .setPositiveButton("继续", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        doSwitch(id);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doSwitch(final String id) {
        if (busy) {
            return;
        }
        busy = true;
        hint.setText("正在切换到 " + labelOf(id) + "…（校验默认路由与出口 IP）");
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                final JSONObject r = client().switchTo( id);
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (r.optBoolean("ok", false)) {
                            if (r.optBoolean("noop", false)) {
                                hint.setText(s(r, "message"));
                                toast(s(r, "message"));
                            } else {
                                StringBuilder sb = new StringBuilder();
                                sb.append(s(r, "message"));
                                JSONObject before = r.optJSONObject("before");
                                JSONObject after = r.optJSONObject("after");
                                if (before != null && after != null) {
                                    sb.append("\n\n出口 IP：").append(before.optString("egress", "探测失败"))
                                            .append(" → ").append(after.optString("egress", "探测失败"));
                                    sb.append("\n出口 IP 是否变化：");
                                    Object ch = r.opt("egress_changed");
                                    if (ch != null && ch != JSONObject.NULL) {
                                        sb.append(r.optBoolean("egress_changed") ? "是" : "否（同一出口）");
                                    } else {
                                        sb.append("未知（探测失败）");
                                    }
                                    sb.append("\n校验：").append(r.optBoolean("verified", false) ? "通过（默认路由已切到目标接口）" : "未通过");
                                }
                                hint.setText("已切换到 " + labelOf(id));
                                showResult("切换成功", sb.toString());
                            }
                        } else {
                            String em = s(r, "message");
                            if (em.isEmpty()) {
                                em = "切换失败（超时或 Beryl 7 无响应），请稍后重试。";
                            }
                            if (r.optBoolean("restored", false)) {
                                em += "\n\n已自动恢复切换前的配置。";
                            }
                            hint.setText("切换失败：" + em.replace("\n", " "));
                            showResult("切换失败", em);
                        }
                        loadStatus(false);
                    }
                });
            }
        });
    }

    private void confirmMode(final String mode) {
        final boolean toAuto = "auto".equals(mode);
        new AlertDialog.Builder(act)
                .setTitle(toAuto ? "切换为自动模式" : "切换为手动模式")
                .setMessage(toAuto
                        ? "将按当前顺序重排 metric（如 网线 10 / USB 20 / Wi-Fi 中转 30），自动使用第一个可用上行；当前上行断开时自动落到下一种。"
                        : "将保持当前优先级不变，之后插拔其他上行不会自动切换；可用「设为优先」手动切换。")
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        doMode(mode);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doMode(final String mode) {
        if (busy) {
            return;
        }
        busy = true;
        hint.setText("auto".equals(mode) ? "正在切换为自动模式并重排 metric…" : "正在切换为手动模式…");
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                final JSONObject r = client().setMode( mode);
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (r.optBoolean("ok", false)) {
                            hint.setText(s(r, "message"));
                            toast(s(r, "message"));
                        } else {
                            showResult("设置失败", s(r, "message").isEmpty() ? "设置模式失败，请重试。" : s(r, "message"));
                        }
                        loadStatus(false);
                    }
                });
            }
        });
    }

    private void applyOrder(final List<String> order) {
        if (busy) {
            return;
        }
        busy = true;
        StringBuilder csv = new StringBuilder();
        for (int i = 0; i < order.size(); i++) {
            if (i > 0) {
                csv.append(",");
            }
            csv.append(order.get(i));
        }
        final String orderCsv = csv.toString();
        hint.setText("正在保存自动顺序：" + orderCsv.replace(",", " > ") + " …");
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                final JSONObject r = client().setOrder( orderCsv);
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (r.optBoolean("ok", false)) {
                            hint.setText(s(r, "message"));
                        } else {
                            showResult("顺序保存失败", s(r, "message").isEmpty() ? "保存顺序失败，请重试。" : s(r, "message"));
                        }
                        loadStatus(false);
                    }
                });
            }
        });
    }

    private void confirmRestore() {
        if (busy) {
            return;
        }
        new AlertDialog.Builder(act)
                .setTitle("恢复到切换前")
                .setMessage("将把接口优先级（metric）以及模式 / 自动顺序恢复为最近一次切换前的状态，并等待默认路由回到原上行。")
                .setPositiveButton("恢复", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        doRestore();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doRestore() {
        if (busy) {
            return;
        }
        busy = true;
        hint.setText("正在恢复到切换前…");
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                final JSONObject r = client().restore();
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (r.optBoolean("ok", false)) {
                            hint.setText("已恢复到切换前");
                            showResult("已恢复", s(r, "message"));
                        } else {
                            showResult("恢复失败", s(r, "message").isEmpty() ? "没有可恢复的备份（本次会话尚未切换过）或恢复失败。" : s(r, "message"));
                        }
                        loadStatus(false);
                    }
                });
            }
        });
    }

}
