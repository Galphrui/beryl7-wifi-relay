package com.ralprong.mmtportal;

import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * 节点监控：直连 Mihomo API（mihomo_api_base + mihomo_secret），原生展示
 * 当前节点链路、代理组与节点延迟、实时上下行速率、活动连接 Top。
 */
class MonitorPage implements TabPage {
    private static final long POLL_MS = 2000L;

    private final MainActivity act;

    private ScrollView scroll;
    private LinearLayout content;
    private LinearLayout summaryBox;
    private LinearLayout chainBox;
    private LinearLayout groupsBox;
    private LinearLayout connsBox;
    private TextView msgView;

    private boolean visible = false;
    private boolean loading = false;
    private String mihomoBase = "";
    private String mihomoSecret = "";
    private String testUrl = "https://www.gstatic.com/generate_204";
    private int delayTimeout = 5000;
    private String panelUrl = "";

    private JSONObject proxies;
    private JSONObject conns;
    private JSONObject cfg;
    private JSONObject ver;
    private String err = "";
    private String delayStatus = "";
    private int delayStatusColor = Ui.MUTED;
    private boolean delayBusy = false;

    private long lastUpTotal = -1;
    private long lastDownTotal = -1;
    private long lastTrafficTs = 0;
    private double speedUp = 0;
    private double speedDown = 0;
    private long lastLoadAt = 0;

    private final Map<String, Integer> groupDelays = new HashMap<String, Integer>();

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            if (!visible || act.destroyed || mihomoBase.isEmpty()) {
                return;
            }
            final String base = mihomoBase;
            final String secret = mihomoSecret;
            final long started = System.currentTimeMillis();
            act.io.execute(new Runnable() {
                @Override
                public void run() {
                    final PortalClient.HttpResult r = PortalClient.mihomo(base, secret, "GET", "/connections", null, 3000, 5000);
                    act.main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!visible || act.destroyed) {
                                return;
                            }
                            if (r.code == 200) {
                                try {
                                    JSONObject c = new JSONObject(r.body);
                                    applyConnections(c, started);
                                    if (!err.isEmpty() && proxies != null) {
                                        err = "";
                                        renderMsg();
                                    }
                                } catch (Exception ignored) {
                                }
                            } else if (r.code < 0 && err.isEmpty()) {
                                err = "连接 Mihomo 中断：" + r.error;
                                renderMsg();
                            }
                            act.main.postDelayed(pollRunnable, POLL_MS);
                        }
                    });
                }
            });
        }
    };

    MonitorPage(MainActivity act) {
        this.act = act;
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

        // header
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(act, "节点监控", 17f, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView panelBtn = Ui.smallButton(act, "面板", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        panelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String url = panelUrl.isEmpty() ? (mihomoBase.isEmpty() ? "" : mihomoBase + "/ui/") : panelUrl;
                if (url.isEmpty()) {
                    Ui.toast(act, "未配置 Mihomo 面板地址");
                    return;
                }
                act.openViewer("Mihomo 面板", url);
            }
        });
        head.addView(panelBtn);
        TextView refreshBtn = Ui.smallButton(act, "刷新", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = Ui.dp(act, 6);
        refreshBtn.setLayoutParams(rlp);
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadAll(true);
            }
        });
        head.addView(refreshBtn);
        content.addView(head);

        summaryBox = new LinearLayout(act);
        summaryBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(summaryBox, Ui.lpWithTop(10, act));

        msgView = Ui.text(act, "", 12f, Ui.MUTED, false);
        msgView.setVisibility(View.GONE);
        content.addView(msgView, Ui.lpWithTop(8, act));

        // delay actions
        LinearLayout actions = new LinearLayout(act);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = Ui.lpWithTop(10, act);
        actions.setLayoutParams(alp);

        final TextView curDelayBtn = Ui.button(act, "测当前节点延迟", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l1.rightMargin = Ui.dp(act, 4);
        curDelayBtn.setLayoutParams(l1);
        curDelayBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testCurrentDelay();
            }
        });
        actions.addView(curDelayBtn);

        final TextView allDelayBtn = Ui.button(act, "全部节点测速", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l2.leftMargin = Ui.dp(act, 4);
        allDelayBtn.setLayoutParams(l2);
        allDelayBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testAllDelay();
            }
        });
        actions.addView(allDelayBtn);
        content.addView(actions);

        chainBox = new LinearLayout(act);
        chainBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(chainBox, Ui.lpWithTop(12, act));

        groupsBox = new LinearLayout(act);
        groupsBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(groupsBox, Ui.lpWithTop(4, act));

        connsBox = new LinearLayout(act);
        connsBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(connsBox, Ui.lpWithTop(4, act));

        renderAll();
        return scroll;
    }

    @Override
    public void onConfig(JSONObject config) {
        JSONObject s = config != null ? config.optJSONObject("settings") : null;
        String base = s != null ? s.optString("mihomo_api_base", "") : "";
        String secret = s != null ? s.optString("mihomo_secret", "") : "";
        String turl = s != null ? s.optString("mihomo_test_url", "") : "";
        int to = s != null ? s.optInt("mihomo_delay_timeout_ms", 5000) : 5000;
        String purl = s != null ? s.optString("mihomo_api_url", "") : "";
        if (turl != null && !turl.isEmpty()) {
            testUrl = turl;
        }
        if (to > 0) {
            delayTimeout = to;
        }
        if (purl != null && !purl.isEmpty()) {
            panelUrl = purl;
        }
        boolean changed = !base.equals(mihomoBase) || !secret.equals(mihomoSecret);
        mihomoBase = base;
        mihomoSecret = secret;
        if (changed) {
            proxies = null;
            conns = null;
            cfg = null;
            ver = null;
            groupDelays.clear();
            lastTrafficTs = 0;
            lastUpTotal = -1;
            lastDownTotal = -1;
            speedUp = 0;
            speedDown = 0;
            err = "";
            delayStatus = "";
            renderAll();
            if (visible && !mihomoBase.isEmpty()) {
                loadAll(true);
            }
        }
    }

    @Override
    public void onStatus(JSONObject status) {
    }

    @Override
    public void onShown() {
        visible = true;
        if (mihomoBase.isEmpty()) {
            renderAll();
            return;
        }
        if (proxies == null || System.currentTimeMillis() - lastLoadAt > 10000) {
            loadAll(false);
        } else {
            renderAll();
        }
        act.main.removeCallbacks(pollRunnable);
        act.main.postDelayed(pollRunnable, POLL_MS);
    }

    @Override
    public void onHidden() {
        visible = false;
        act.main.removeCallbacks(pollRunnable);
    }

    private void loadAll(final boolean userAction) {
        if (mihomoBase.isEmpty()) {
            renderAll();
            return;
        }
        if (loading) {
            return;
        }
        loading = true;
        final String base = mihomoBase;
        final String secret = mihomoSecret;
        if (userAction && proxies == null) {
            err = "";
            renderAll();
        }
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                final PortalClient.HttpResult rp = PortalClient.mihomo(base, secret, "GET", "/proxies", null, 4000, 8000);
                PortalClient.HttpResult rc = null, rcfg = null, rv = null, rprov = null;
                if (rp.code == 200) {
                    rprov = PortalClient.mihomo(base, secret, "GET", "/providers/proxies", null, 4000, 8000);
                    rc = PortalClient.mihomo(base, secret, "GET", "/connections", null, 4000, 8000);
                    rcfg = PortalClient.mihomo(base, secret, "GET", "/configs", null, 3000, 5000);
                    rv = PortalClient.mihomo(base, secret, "GET", "/version", null, 3000, 5000);
                }
                final PortalClient.HttpResult f_rp = rp, f_rc = rc, f_rcfg = rcfg, f_rv = rv, f_rprov = rprov;
                final long now = System.currentTimeMillis();
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        loading = false;
                        lastLoadAt = now;
                        if (act.destroyed) {
                            return;
                        }
                        if (f_rp.code == 200) {
                            try {
                                JSONObject root = new JSONObject(f_rp.body);
                                JSONObject pm = root.optJSONObject("proxies");
                                JSONObject merged = new JSONObject();
                                if (pm != null) {
                                    Iterator<String> mk = pm.keys();
                                    while (mk.hasNext()) {
                                        String k = mk.next();
                                        merged.put(k, pm.opt(k));
                                    }
                                }
                                // 节点明细（类型/存活/历史延迟）在 /providers/proxies 中，合并进来
                                if (f_rprov != null && f_rprov.code == 200) {
                                    JSONObject provs = new JSONObject(f_rprov.body).optJSONObject("providers");
                                    if (provs != null) {
                                        Iterator<String> pk = provs.keys();
                                        while (pk.hasNext()) {
                                            JSONObject pv = provs.optJSONObject(pk.next());
                                            if (pv == null) {
                                                continue;
                                            }
                                            JSONArray arr = pv.optJSONArray("proxies");
                                            if (arr == null) {
                                                continue;
                                            }
                                            for (int i = 0; i < arr.length(); i++) {
                                                JSONObject node = arr.optJSONObject(i);
                                                if (node == null) {
                                                    continue;
                                                }
                                                String nm = node.optString("name", "");
                                                if (!nm.isEmpty() && !merged.has(nm)) {
                                                    merged.put(nm, node);
                                                }
                                            }
                                        }
                                    }
                                }
                                proxies = merged;
                                err = "";
                            } catch (Exception e) {
                                err = "Mihomo /proxies 返回格式错误";
                            }
                            if (f_rc != null && f_rc.code == 200) {
                                try {
                                    conns = new JSONObject(f_rc.body);
                                } catch (Exception ignored) {
                                }
                            }
                            if (f_rcfg != null && f_rcfg.code == 200) {
                                try {
                                    cfg = new JSONObject(f_rcfg.body);
                                } catch (Exception ignored) {
                                }
                            }
                            if (f_rv != null && f_rv.code == 200) {
                                try {
                                    ver = new JSONObject(f_rv.body);
                                } catch (Exception ignored) {
                                }
                            }
                        } else if (f_rp.code == 401) {
                            err = "Mihomo 鉴权失败（mihomo_secret 不匹配）";
                        } else if (f_rp.code < 0) {
                            err = "无法直连 Mihomo API（" + base + "）：" + f_rp.error;
                        } else {
                            err = "Mihomo API 返回 HTTP " + f_rp.code;
                        }
                        renderAll();
                        if (visible && !mihomoBase.isEmpty()) {
                            act.main.removeCallbacks(pollRunnable);
                            act.main.postDelayed(pollRunnable, POLL_MS);
                        }
                    }
                });
            }
        });
    }

    private void applyConnections(JSONObject c, long nowMs) {
        conns = c;
        long up = c.optLong("uploadTotal", 0);
        long down = c.optLong("downloadTotal", 0);
        if (lastTrafficTs > 0) {
            double dt = (nowMs - lastTrafficTs) / 1000.0;
            if (dt > 0.2) {
                speedUp = Math.max(0, (up - lastUpTotal) / dt);
                speedDown = Math.max(0, (down - lastDownTotal) / dt);
            }
        }
        lastUpTotal = up;
        lastDownTotal = down;
        lastTrafficTs = nowMs;
        renderSummary();
        renderConns();
    }

    // ===================== rendering =====================

    private void renderAll() {
        if (content == null) {
            return;
        }
        renderSummary();
        renderMsg();
        renderChain();
        renderGroups();
        renderConns();
    }

    private void renderMsg() {
        if (msgView == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        int color = Ui.MUTED;
        if (!err.isEmpty()) {
            sb.append(err);
            color = Ui.WARN;
        }
        if (!delayStatus.isEmpty()) {
            if (sb.length() > 0) {
                sb.append("\n");
            }
            sb.append(delayStatus);
            if (err.isEmpty()) {
                color = delayStatusColor;
            }
        }
        if (sb.length() == 0) {
            msgView.setVisibility(View.GONE);
        } else {
            msgView.setVisibility(View.VISIBLE);
            msgView.setTextColor(color);
            msgView.setText(sb.toString());
        }
    }

    private void renderSummary() {
        if (summaryBox == null) {
            return;
        }
        summaryBox.removeAllViews();

        if (mihomoBase.isEmpty()) {
            LinearLayout card = Ui.card(act);
            card.setLayoutParams(Ui.lpMatch());
            card.addView(Ui.text(act, "未获取到 Mihomo 连接配置", 14f, Ui.TEXT, true));
            card.addView(Ui.text(act, "请先刷新门户配置（需要 /api/config 中的 mihomo_api_base 与 mihomo_secret）。",
                    12f, Ui.MUTED, false), Ui.lpWithTop(6, act));
            TextView retry = Ui.button(act, "刷新门户配置", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
            retry.setLayoutParams(Ui.lpWithTop(10, act));
            retry.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    act.refreshConfig(new Runnable() {
                        @Override
                        public void run() {
                            if (act.config == null) {
                                Ui.toast(act, "刷新配置失败");
                            }
                        }
                    });
                }
            });
            card.addView(retry);
            summaryBox.addView(card);
            return;
        }

        LinearLayout card = Ui.card(act);
        card.setLayoutParams(Ui.lpMatch());

        // badges row
        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        if (ver != null) {
            top.addView(Ui.badge(act, "Mihomo v" + ver.optString("version", "?"), Ui.ACCENT));
            top.addView(Ui.spacer(act, 6, 1));
        }
        if (cfg != null) {
            top.addView(Ui.badge(act, "mode " + cfg.optString("mode", "-"), Ui.MUTED));
            top.addView(Ui.spacer(act, 6, 1));
            top.addView(Ui.badge(act, "tproxy " + cfg.optInt("tproxy-port", 0), Ui.MUTED));
        }
        if (ver == null && cfg == null && proxies == null) {
            top.addView(Ui.text(act, err.isEmpty() ? "正在读取 Mihomo 状态…" : "Mihomo 不可用",
                    13f, err.isEmpty() ? Ui.MUTED : Ui.WARN, false));
        }
        card.addView(top);

        if (proxies == null) {
            if (err.isEmpty()) {
                card.addView(Ui.text(act, "正在读取节点与流量信息…", 12f, Ui.MUTED, false), Ui.lpWithTop(8, act));
            } else {
                card.addView(Ui.text(act, "无法读取 Mihomo 数据。请确认设备已连接家庭 WiFi（可直连 " + mihomoBase
                        + "），或点击右上角“面板”在应用内打开 Mihomo 面板。", 12f, Ui.MUTED, false), Ui.lpWithTop(8, act));
            }
            summaryBox.addView(card);
            return;
        }

        // speed row
        LinearLayout speedRow = new LinearLayout(act);
        speedRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srlp = Ui.lpWithTop(10, act);
        speedRow.setLayoutParams(srlp);

        LinearLayout upCol = new LinearLayout(act);
        upCol.setOrientation(LinearLayout.VERTICAL);
        upCol.addView(Ui.text(act, "↑ 上行", 11f, Ui.MUTED, false));
        upCol.addView(Ui.text(act, Ui.fmtSpeed(speedUp), 19f, Ui.GREEN, true), Ui.lpWithTop(2, act));
        upCol.addView(Ui.text(act, "累计 " + Ui.fmtBytes(lastUpTotal < 0 ? 0 : lastUpTotal), 10.5f, Ui.DIM, false));
        speedRow.addView(upCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout downCol = new LinearLayout(act);
        downCol.setOrientation(LinearLayout.VERTICAL);
        downCol.addView(Ui.text(act, "↓ 下行", 11f, Ui.MUTED, false));
        downCol.addView(Ui.text(act, Ui.fmtSpeed(speedDown), 19f, Ui.ACCENT, true), Ui.lpWithTop(2, act));
        downCol.addView(Ui.text(act, "累计 " + Ui.fmtBytes(lastDownTotal < 0 ? 0 : lastDownTotal), 10.5f, Ui.DIM, false));
        speedRow.addView(downCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(speedRow);

        long mem = conns != null ? conns.optLong("memory", 0) : 0;
        int connCount = 0;
        JSONArray arr = conns != null ? conns.optJSONArray("connections") : null;
        if (arr != null) {
            connCount = arr.length();
        }
        card.addView(Ui.kvRow(act, "内存占用", mem > 0 ? Ui.fmtBytes(mem) : "-"));
        card.addView(Ui.kvRow(act, "活动连接", connCount + " 条"));
        if (lastTrafficTs > 0) {
            card.addView(Ui.kvRow(act, "流量更新", Ui.fmtClock(lastTrafficTs / 1000)));
        }
        summaryBox.addView(card);
    }

    private void renderChain() {
        if (chainBox == null) {
            return;
        }
        chainBox.removeAllViews();
        if (proxies == null) {
            return;
        }
        String start = null;
        if (proxies.optJSONObject("GLOBAL") != null) {
            start = "GLOBAL";
        } else {
            Iterator<String> it = proxies.keys();
            while (it.hasNext()) {
                String k = it.next();
                JSONObject p = proxies.optJSONObject(k);
                if (p != null && p.optJSONArray("all") != null && "Selector".equals(p.optString("type", ""))) {
                    start = k;
                    break;
                }
            }
        }
        if (start == null) {
            return;
        }

        LinearLayout card = Ui.card(act);
        card.setLayoutParams(Ui.lpMatch());
        card.addView(Ui.text(act, "当前节点链路", 14f, Ui.TEXT, true));
        card.addView(Ui.spacer(act, 0, 6));

        List<String[]> lines = new ArrayList<String[]>(); // {name, type, indent}
        String cur = start;
        String finalNode = start;
        int guard = 0;
        while (cur != null && guard++ < 8) {
            JSONObject p = proxies.optJSONObject(cur);
            if (p == null) {
                break;
            }
            String type = p.optString("type", "");
            lines.add(new String[]{cur, type, String.valueOf(lines.size())});
            finalNode = cur;
            JSONArray all = p.optJSONArray("all");
            if (all == null) {
                break;
            }
            String now = p.optString("now", "");
            if (now.isEmpty()) {
                break;
            }
            cur = now;
        }

        for (String[] ln : lines) {
            int idx = Integer.parseInt(ln[2]);
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = Ui.lpWithTop(idx == 0 ? 2 : 6, act);
            row.setLayoutParams(rlp);
            if (idx > 0) {
                TextView arrow = Ui.text(act, "└→", 12f, Ui.DIM, false);
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                alp.leftMargin = Ui.dp(act, (idx - 1) * 12);
                alp.rightMargin = Ui.dp(act, 4);
                row.addView(arrow, alp);
            }
            TextView nt = Ui.text(act, ln[0], idx == lines.size() - 1 ? 14f : 13f,
                    idx == lines.size() - 1 ? Ui.ACCENT_SOFT : Ui.TEXT, idx == lines.size() - 1);
            nt.setMaxLines(1);
            nt.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            row.addView(nt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView tt = Ui.text(act, ln[1], 10.5f, Ui.DIM, false);
            LinearLayout.LayoutParams ttlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ttlp.leftMargin = Ui.dp(act, 6);
            row.addView(tt, ttlp);
            if (idx == lines.size() - 1) {
                int d = nodeDelay(ln[0]);
                TextView db = Ui.badge(act, delayLabel(d), delayColor(d));
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.leftMargin = Ui.dp(act, 6);
                row.addView(db, dlp);
            }
            card.addView(row);
        }
        card.addView(Ui.text(act, "当前出口节点：" + finalNode, 11.5f, Ui.MUTED, false), Ui.lpWithTop(8, act));
        chainBox.addView(card);
    }

    private void renderGroups() {
        if (groupsBox == null) {
            return;
        }
        groupsBox.removeAllViews();
        if (proxies == null) {
            return;
        }
        List<String> groupNames = new ArrayList<String>();
        Iterator<String> it = proxies.keys();
        while (it.hasNext()) {
            String k = it.next();
            JSONObject p = proxies.optJSONObject(k);
            if (p != null && p.optJSONArray("all") != null) {
                groupNames.add(k);
            }
        }
        if (groupNames.isEmpty()) {
            return;
        }
        Collections.sort(groupNames, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                if ("GLOBAL".equals(a)) {
                    return -1;
                }
                if ("GLOBAL".equals(b)) {
                    return 1;
                }
                return a.compareToIgnoreCase(b);
            }
        });

        TextView title = Ui.sectionTitle(act, "代理组与节点");
        LinearLayout.LayoutParams tlp = Ui.lpWithTop(14, act);
        tlp.bottomMargin = Ui.dp(act, 4);
        groupsBox.addView(title, tlp);

        for (String gname : groupNames) {
            JSONObject g = proxies.optJSONObject(gname);
            if (g == null) {
                continue;
            }
            LinearLayout card = Ui.card(act);
            LinearLayout.LayoutParams clp = Ui.lpWithTop(8, act);
            card.setLayoutParams(clp);

            String type = g.optString("type", "");
            String now = g.optString("now", "");

            LinearLayout head = new LinearLayout(act);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.addView(Ui.text(act, gname, 14.5f, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(Ui.badge(act, type, groupTypeColor(type)));
            card.addView(head);

            if (!now.isEmpty()) {
                int nd = nodeDelay(now);
                LinearLayout nowRow = new LinearLayout(act);
                nowRow.setOrientation(LinearLayout.HORIZONTAL);
                nowRow.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams nrlp = Ui.lpWithTop(6, act);
                nowRow.setLayoutParams(nrlp);
                TextView nl = Ui.text(act, "当前：" + now, 12.5f, Ui.ACCENT_SOFT, false);
                nl.setSingleLine(true);
                nl.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                nowRow.addView(nl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                nowRow.addView(Ui.badge(act, delayLabel(nd), delayColor(nd)));
                card.addView(nowRow);
            }

            JSONArray all = g.optJSONArray("all");
            if (all != null) {
                for (int i = 0; i < all.length(); i++) {
                    String member = all.optString(i, "");
                    if (member.isEmpty()) {
                        continue;
                    }
                    JSONObject mp = proxies.optJSONObject(member);
                    boolean isGroup = mp != null && mp.optJSONArray("all") != null;
                    boolean current = member.equals(now);
                    boolean alive = mp == null || mp.optBoolean("alive", true);

                    LinearLayout row = new LinearLayout(act);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    LinearLayout.LayoutParams rlp = Ui.lpWithTop(4, act);
                    row.setLayoutParams(rlp);
                    row.setPadding(Ui.dp(act, 8), Ui.dp(act, 7), Ui.dp(act, 8), Ui.dp(act, 7));
                    if (current) {
                        row.setBackground(Ui.rounded(act, Ui.setAlpha(Ui.ACCENT, 0.12f), 9f, Ui.setAlpha(Ui.ACCENT, 0.45f), 1f));
                    } else {
                        row.setBackground(Ui.rounded(act, Ui.PANEL2, 9f, 0, 0));
                    }

                    row.addView(Ui.dot(act, isGroup ? Ui.WARN : (alive ? Ui.GREEN : Ui.DANGER), 8));
                    TextView nt = Ui.text(act, member, 12.5f, current ? Ui.ACCENT_SOFT : Ui.TEXT, current);
                    nt.setSingleLine(true);
                    nt.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                    LinearLayout.LayoutParams ntlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    ntlp.leftMargin = Ui.dp(act, 7);
                    row.addView(nt, ntlp);

                    if (isGroup) {
                        String sub = mp.optString("now", "");
                        String label = "组" + (sub.isEmpty() ? "" : " → " + sub);
                        TextView gt = Ui.text(act, label, 10.5f, Ui.MUTED, false);
                        gt.setSingleLine(true);
                        gt.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                        gt.setMaxWidth(Ui.dp(act, 120));
                        LinearLayout.LayoutParams gtlp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        gtlp.leftMargin = Ui.dp(act, 4);
                        row.addView(gt, gtlp);
                    } else {
                        String mtype = mp != null ? mp.optString("type", "") : "";
                        if (!mtype.isEmpty()) {
                            TextView tt = Ui.text(act, mtype, 10f, Ui.DIM, false);
                            LinearLayout.LayoutParams ttlp = new LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                            ttlp.leftMargin = Ui.dp(act, 4);
                            row.addView(tt, ttlp);
                        }
                        int d = nodeDelay(member);
                        TextView db = Ui.text(act, delayLabel(d), 10.5f, delayColor(d), true);
                        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        dlp.leftMargin = Ui.dp(act, 6);
                        row.addView(db, dlp);
                    }
                    card.addView(row);
                }
            }
            groupsBox.addView(card);
        }
    }

    private void renderConns() {
        if (connsBox == null) {
            return;
        }
        connsBox.removeAllViews();
        if (conns == null) {
            return;
        }
        JSONArray arr = conns.optJSONArray("connections");
        List<JSONObject> list = new ArrayList<JSONObject>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) {
                    list.add(o);
                }
            }
        }
        Collections.sort(list, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject a, JSONObject b) {
                long ta = a.optLong("upload", 0) + a.optLong("download", 0);
                long tb = b.optLong("upload", 0) + b.optLong("download", 0);
                return Long.compare(tb, ta);
            }
        });

        TextView title = Ui.sectionTitle(act, "活动连接（共 " + list.size() + " 条）");
        LinearLayout.LayoutParams tlp = Ui.lpWithTop(14, act);
        tlp.bottomMargin = Ui.dp(act, 4);
        connsBox.addView(title, tlp);

        if (list.isEmpty()) {
            LinearLayout card = Ui.card(act);
            card.setLayoutParams(Ui.lpWithTop(6, act));
            card.addView(Ui.text(act, "当前没有活动连接", 12.5f, Ui.MUTED, false));
            connsBox.addView(card);
            return;
        }

        int max = Math.min(8, list.size());
        long nowMs = System.currentTimeMillis();
        for (int i = 0; i < max; i++) {
            JSONObject c = list.get(i);
            JSONObject meta = c.optJSONObject("metadata");
            if (meta == null) {
                meta = new JSONObject();
            }
            String host = meta.optString("host", "");
            if (host.isEmpty()) {
                host = meta.optString("sniffHost", "");
            }
            String destIp = meta.optString("destinationIP", "");
            int destPort = meta.optInt("destinationPort", 0);
            String target;
            if (!host.isEmpty()) {
                target = host + (destPort > 0 ? ":" + destPort : "");
            } else {
                target = destIp + (destPort > 0 ? ":" + destPort : "");
            }
            String network = meta.optString("network", "");
            String mtype = meta.optString("type", "");
            String rule = c.optString("rule", "");
            String rulePayload = c.optString("rulePayload", "");
            long up = c.optLong("upload", 0);
            long down = c.optLong("download", 0);
            long startMs = parseIsoMs(c.optString("start", ""));
            String dur = startMs > 0 ? Ui.fmtDur(Math.max(0, (nowMs - startMs) / 1000)) : "-";

            JSONArray chains = c.optJSONArray("chains");
            StringBuilder chainSb = new StringBuilder();
            if (chains != null) {
                for (int k = 0; k < chains.length(); k++) {
                    if (k > 0) {
                        chainSb.append(" → ");
                    }
                    chainSb.append(chains.optString(k, ""));
                }
            }

            LinearLayout card = Ui.subCard(act);
            LinearLayout.LayoutParams clp = Ui.lpWithTop(6, act);
            card.setLayoutParams(clp);

            LinearLayout row1 = new LinearLayout(act);
            row1.setOrientation(LinearLayout.HORIZONTAL);
            row1.setGravity(Gravity.CENTER_VERTICAL);
            TextView hostTv = Ui.text(act, target.isEmpty() ? "-" : target, 12.5f, Ui.TEXT, false);
            hostTv.setSingleLine(true);
            hostTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            row1.addView(hostTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView trafficTv = Ui.text(act, "↑ " + Ui.fmtBytes(up) + "  ↓ " + Ui.fmtBytes(down), 11f, Ui.MUTED, false);
            LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            trlp.leftMargin = Ui.dp(act, 8);
            row1.addView(trafficTv, trlp);
            card.addView(row1);

            StringBuilder sb = new StringBuilder();
            if (!destIp.isEmpty() && !host.isEmpty()) {
                sb.append(destIp).append(":").append(destPort);
            }
            if (!network.isEmpty() || !mtype.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append(" · ");
                }
                sb.append(network.isEmpty() ? mtype : network);
                if (!network.isEmpty() && !mtype.isEmpty() && !network.equalsIgnoreCase(mtype)) {
                    sb.append("/").append(mtype);
                }
            }
            if (!rule.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append(" · ");
                }
                sb.append("规则 ").append(rule);
                if (!rulePayload.isEmpty()) {
                    sb.append("(").append(rulePayload).append(")");
                }
            }
            if (sb.length() > 0) {
                TextView metaTv = Ui.text(act, sb.toString(), 10.5f, Ui.DIM, false);
                metaTv.setSingleLine(true);
                metaTv.setEllipsize(TextUtils.TruncateAt.END);
                card.addView(metaTv, Ui.lpWithTop(2, act));
            }
            if (chainSb.length() > 0) {
                LinearLayout row3 = new LinearLayout(act);
                row3.setOrientation(LinearLayout.HORIZONTAL);
                row3.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams r3lp = Ui.lpWithTop(2, act);
                row3.setLayoutParams(r3lp);
                TextView chTv = Ui.text(act, chainSb.toString(), 10.5f, Ui.MUTED, false);
                chTv.setSingleLine(true);
                chTv.setEllipsize(TextUtils.TruncateAt.START);
                row3.addView(chTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView durTv = Ui.text(act, dur, 10.5f, Ui.DIM, false);
                LinearLayout.LayoutParams drlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                drlp.leftMargin = Ui.dp(act, 8);
                row3.addView(durTv, drlp);
                card.addView(row3);
            }
            connsBox.addView(card);
        }
    }

    // ===================== delay tests =====================

    private void testCurrentDelay() {
        if (delayBusy || mihomoBase.isEmpty() || proxies == null) {
            Ui.toast(act, "Mihomo 数据尚未就绪");
            return;
        }
        delayBusy = true;
        delayStatus = "正在测试当前节点延迟…";
        delayStatusColor = Ui.MUTED;
        renderMsg();
        final String base = mihomoBase, secret = mihomoSecret;
        final String url = testUrl;
        final int timeout = delayTimeout;
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                String path = "/proxies/GLOBAL/delay?timeout=" + timeout + "&url=" + encode(url);
                final PortalClient.HttpResult r = PortalClient.mihomo(base, secret, "GET", path, null, 4000, timeout + 4000);
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        delayBusy = false;
                        if (act.destroyed) {
                            return;
                        }
                        if (r.code == 200) {
                            try {
                                int d = new JSONObject(r.body).optInt("delay", 0);
                                delayStatus = "当前节点延迟：" + d + " ms";
                                delayStatusColor = delayColor(d);
                            } catch (Exception e) {
                                delayStatus = "当前节点延迟：返回格式错误";
                                delayStatusColor = Ui.WARN;
                            }
                        } else if (r.code == 504) {
                            delayStatus = "当前节点延迟检测超时（" + timeout + " ms）";
                            delayStatusColor = Ui.WARN;
                        } else if (r.code < 0) {
                            delayStatus = "当前节点延迟检测失败：" + r.error;
                            delayStatusColor = Ui.WARN;
                        } else {
                            delayStatus = "当前节点延迟检测失败：HTTP " + r.code;
                            delayStatusColor = Ui.WARN;
                        }
                        renderMsg();
                    }
                });
            }
        });
    }

    private void testAllDelay() {
        if (delayBusy || mihomoBase.isEmpty() || proxies == null) {
            Ui.toast(act, "Mihomo 数据尚未就绪");
            return;
        }
        final List<String> targets = new ArrayList<String>();
        Iterator<String> it = proxies.keys();
        while (it.hasNext()) {
            String k = it.next();
            JSONObject p = proxies.optJSONObject(k);
            if (p != null && p.optJSONArray("all") != null) {
                String type = p.optString("type", "");
                if ("URLTest".equals(type) || "Fallback".equals(type) || "LoadBalance".equals(type)) {
                    targets.add(k);
                }
            }
        }
        if (targets.isEmpty()) {
            delayStatus = "没有可测速的自动选择组（URLTest / Fallback / LoadBalance）";
            delayStatusColor = Ui.MUTED;
            renderMsg();
            return;
        }
        delayBusy = true;
        delayStatus = "正在测速（" + targets.size() + " 个组）…";
        delayStatusColor = Ui.MUTED;
        renderMsg();
        final String base = mihomoBase, secret = mihomoSecret;
        final String url = testUrl;
        final int timeout = delayTimeout;
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                final Map<String, Integer> results = new HashMap<String, Integer>();
                int okGroups = 0;
                String lastErr = "";
                for (String g : targets) {
                    String path = "/group/" + Uri.encode(g) + "/delay?timeout=" + timeout + "&url=" + encode(url);
                    PortalClient.HttpResult r = PortalClient.mihomo(base, secret, "GET", path, null, 4000, timeout + 6000);
                    if (r.code == 200 || r.code == 504) {
                        try {
                            JSONObject o = new JSONObject(r.body);
                            Iterator<String> keys = o.keys();
                            int n = 0;
                            while (keys.hasNext()) {
                                String key = keys.next();
                                int d = o.optInt(key, 0);
                                if (d > 0) {
                                    results.put(key, d);
                                    n++;
                                }
                            }
                            if (n > 0) {
                                okGroups++;
                            }
                        } catch (Exception ignored) {
                        }
                    } else if (r.code < 0) {
                        lastErr = r.error;
                    } else {
                        lastErr = "HTTP " + r.code;
                    }
                }
                final int fOkGroups = okGroups;
                final String fLastErr = lastErr;
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        delayBusy = false;
                        if (act.destroyed) {
                            return;
                        }
                        if (!results.isEmpty()) {
                            groupDelays.clear();
                            groupDelays.putAll(results);
                            delayStatus = "测速完成：已更新 " + results.size() + " 个节点延迟（" + fOkGroups + " 个组）";
                            delayStatusColor = Ui.GREEN;
                        } else {
                            delayStatus = "测速失败：" + (fLastErr.isEmpty() ? "全部节点超时或不可用" : fLastErr);
                            delayStatusColor = Ui.WARN;
                        }
                        renderMsg();
                        renderChain();
                        renderGroups();
                    }
                });
            }
        });
    }

    // ===================== helpers =====================

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private int nodeDelay(String name) {
        if (name == null) {
            return -1;
        }
        Integer gd = groupDelays.get(name);
        if (gd != null) {
            return gd;
        }
        if (proxies == null) {
            return -1;
        }
        JSONObject p = proxies.optJSONObject(name);
        if (p == null) {
            return -1;
        }
        JSONArray h = p.optJSONArray("history");
        if (h != null && h.length() > 0) {
            JSONObject last = h.optJSONObject(h.length() - 1);
            if (last != null) {
                return last.optInt("delay", -1);
            }
        }
        return -1;
    }

    private String delayLabel(int d) {
        if (d <= 0) {
            return "—";
        }
        return d + " ms";
    }

    private int delayColor(int d) {
        if (d <= 0) {
            return Ui.DIM;
        }
        if (d <= 800) {
            return Ui.GREEN;
        }
        if (d <= 1600) {
            return Ui.WARN;
        }
        return Ui.DANGER;
    }

    private int groupTypeColor(String type) {
        if ("Selector".equals(type)) {
            return Ui.ACCENT;
        }
        if ("URLTest".equals(type)) {
            return Ui.GREEN;
        }
        if ("Fallback".equals(type)) {
            return Ui.WARN;
        }
        return Ui.MUTED;
    }

    private static long parseIsoMs(String s) {
        if (s == null || s.length() < 19) {
            return 0;
        }
        try {
            String t = s.substring(0, 19);
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            return f.parse(t).getTime();
        } catch (Exception e) {
            return 0;
        }
    }
}
