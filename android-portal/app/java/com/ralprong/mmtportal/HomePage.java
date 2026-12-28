package com.ralprong.mmtportal;

import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 首页：快捷启动（软路由 / 博客）、当前状态摘要、来自门户 /api/config 的原生卡片入口。
 */
class HomePage implements TabPage {
    private final MainActivity act;

    private ScrollView scroll;
    private LinearLayout content;
    private LinearLayout statusBox;
    private LinearLayout entriesBox;
    private LinearLayout offlineBar;

    private final TextView[] svcBtn = new TextView[2];
    private final View[] svcDot = new View[2];
    private final TextView[] svcState = new TextView[2];
    private TextView svcMsg;

    private boolean statusBusy = false;

    HomePage(MainActivity act) {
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

        // ---- 门户离线提示（离线模式下置顶） ----
        offlineBar = new LinearLayout(act);
        offlineBar.setOrientation(LinearLayout.VERTICAL);
        offlineBar.setBackground(Ui.rounded(act, Ui.BTN_DANGER, 10f, Ui.BTN_DANGER_LINE, 1f));
        offlineBar.setPadding(Ui.dp(act, 12), Ui.dp(act, 10), Ui.dp(act, 12), Ui.dp(act, 10));
        TextView offTitle = Ui.text(act, "门户不可达 · 离线模式", 12.5f, Ui.DANGER, true);
        offlineBar.addView(offTitle);
        TextView offDesc = Ui.text(act,
                "当前 WiFi 与门户不在同一网段，状态 / 模式 / 监控暂不可用；「软路由」页仍可管理同网段设备。",
                11f, Ui.MUTED, false);
        offlineBar.addView(offDesc, Ui.lpWithTop(4, act));
        TextView offBtn = Ui.smallButton(act, "重新检测门户", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        offBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.retryPortal();
            }
        });
        offlineBar.addView(offBtn, Ui.lpWithTop(8, act));
        offlineBar.setVisibility(act.portalOffline ? View.VISIBLE : View.GONE);
        content.addView(offlineBar);

        // ---- 快捷启动 ----
        content.addView(Ui.sectionTitle(act, "快捷启动"));

        LinearLayout svcRow = new LinearLayout(act);
        svcRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srlp = Ui.lpMatch();
        srlp.topMargin = Ui.dp(act, 8);
        svcRow.setLayoutParams(srlp);
        svcRow.addView(buildServiceCard(0, "软路由", "openwrt-arm", "OpenWrt 25.12 · Mihomo · 透明代理"),
                weightedLp(0));
        svcRow.addView(buildServiceCard(1, "个人博客", "ra-ralprong-blog", "Tailscale Funnel 公网入口"),
                weightedLp(1));
        content.addView(svcRow);

        svcMsg = Ui.text(act, "", 11.5f, Ui.MUTED, false);
        svcMsg.setVisibility(View.GONE);
        LinearLayout.LayoutParams smlp = Ui.lpWithTop(8, act);
        content.addView(svcMsg, smlp);

        // ---- 当前状态 ----
        TextView stTitle = Ui.sectionTitle(act, "当前状态");
        LinearLayout.LayoutParams stlp = Ui.lpWithTop(16, act);
        content.addView(stTitle, stlp);

        statusBox = new LinearLayout(act);
        statusBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sblp = Ui.lpWithTop(8, act);
        content.addView(statusBox, sblp);

        // ---- 服务入口 ----
        TextView enTitle = Ui.sectionTitle(act, "服务入口");
        LinearLayout.LayoutParams enlp = Ui.lpWithTop(16, act);
        content.addView(enTitle, enlp);

        entriesBox = new LinearLayout(act);
        entriesBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams eblp = Ui.lpWithTop(8, act);
        content.addView(entriesBox, eblp);

        renderStatus(act.status);
        renderEntries(act.config);
        return scroll;
    }

    private LinearLayout.LayoutParams weightedLp(int index) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (index == 0) {
            lp.rightMargin = Ui.dp(act, 5);
        } else {
            lp.leftMargin = Ui.dp(act, 5);
        }
        return lp;
    }

    private View buildServiceCard(final int idx, String title, final String container, String desc) {
        LinearLayout card = Ui.card(act);
        card.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView t = Ui.text(act, title, 15f, Ui.TEXT, true);
        card.addView(t);

        TextView c = Ui.text(act, container, 10.5f, Ui.DIM, false);
        c.setSingleLine(true);
        c.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams clp = Ui.lpWithTop(2, act);
        card.addView(c, clp);

        TextView d = Ui.text(act, desc, 11.5f, Ui.MUTED, false);
        d.setMaxLines(2);
        d.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dlp = Ui.lpWithTop(4, act);
        card.addView(d, dlp);

        LinearLayout stateRow = new LinearLayout(act);
        stateRow.setOrientation(LinearLayout.HORIZONTAL);
        stateRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srp = Ui.lpWithTop(10, act);
        stateRow.setLayoutParams(srp);
        svcDot[idx] = Ui.dot(act, Ui.DIM, 8);
        stateRow.addView(svcDot[idx]);
        svcState[idx] = Ui.text(act, "读取中…", 12.5f, Ui.MUTED, false);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.leftMargin = Ui.dp(act, 6);
        stateRow.addView(svcState[idx], stlp);
        card.addView(stateRow);

        final TextView btn = Ui.button(act, "▶ 启动", Ui.BTN_GREEN, Ui.BTN_GREEN_LINE, Ui.TEXT);
        LinearLayout.LayoutParams blp = Ui.lpWithTop(10, act);
        btn.setLayoutParams(blp);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (statusBusy) {
                    return;
                }
                startService(idx, container, btn);
            }
        });
        svcBtn[idx] = btn;
        card.addView(btn);
        return card;
    }

    private void startService(final int idx, final String name, final TextView btn) {
        if (!btn.isEnabled()) {
            return;
        }
        statusBusy = true;
        final String label = idx == 0 ? "软路由" : "博客";
        btn.setEnabled(false);
        btn.setText("启动中…");
        svcMsg.setVisibility(View.VISIBLE);
        svcMsg.setTextColor(Ui.MUTED);
        svcMsg.setText("正在启动" + label + "…");
        act.startService(name, new MainActivity.ResCb() {
            @Override
            public void onDone(boolean ok, String message) {
                statusBusy = false;
                if (act.isFinishing() || act.isDestroyed()) {
                    return;
                }
                btn.setEnabled(true);
                btn.setText("▶ 启动");
                svcMsg.setVisibility(View.VISIBLE);
                svcMsg.setTextColor(ok ? Ui.GREEN : Ui.WARN);
                svcMsg.setText((ok ? "✓ " : "✗ ") + label + "：" + message);
            }
        });
    }

    @Override
    public void onStatus(JSONObject status) {
        renderStatus(status);
    }

    @Override
    public void onConfig(JSONObject config) {
        renderEntries(config);
    }

    private void renderStatus(JSONObject st) {
        if (statusBox == null) {
            return;
        }
        JSONObject svc = null;
        if (st != null) {
            svc = st.optJSONObject("services");
            if (svc == null) {
                JSONObject h = st.optJSONObject("helper");
                if (h != null) {
                    svc = h.optJSONObject("services");
                }
            }
        }
        String[] names = {"openwrt-arm", "blog"};
        for (int i = 0; i < 2; i++) {
            String state = svc != null ? svc.optString(names[i], "") : "";
            boolean running = "running".equals(state);
            if (svcDot[i] != null) {
                svcDot[i].setBackground(Ui.circle(act, st == null ? Ui.DIM : (running ? Ui.GREEN : Ui.DANGER), 0, 0));
            }
            if (svcState[i] != null) {
                if (st == null) {
                    svcState[i].setText("状态未知");
                    svcState[i].setTextColor(Ui.MUTED);
                } else if (running) {
                    svcState[i].setText("运行中");
                    svcState[i].setTextColor(Ui.GREEN);
                } else {
                    svcState[i].setText(Ui.stateZh(state));
                    svcState[i].setTextColor(Ui.DANGER);
                }
            }
        }

        statusBox.removeAllViews();
        if (st == null) {
            LinearLayout card = Ui.card(act);
            card.addView(Ui.text(act, "暂无状态数据，下拉或点击右上角刷新", 12.5f, Ui.MUTED, false));
            statusBox.addView(card);
            return;
        }

        LinearLayout card = Ui.card(act);

        // mode row
        LinearLayout modeRow = new LinearLayout(act);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView ml = Ui.text(act, "当前生效模式", 12.5f, Ui.MUTED, false);
        modeRow.addView(ml, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String mode = st.optString("mode", "");
        modeRow.addView(Ui.badge(act, Ui.modeName(mode) + " · " + Ui.modeShort(mode), Ui.modeColor(mode)));
        card.addView(modeRow);

        card.addView(Ui.kvRow(act, "代理规则哈希", Ui.shortHash(st.optString("armproxy_norm_hash", ""))));

        JSONObject state = st.optJSONObject("state");
        JSONObject ls = state != null ? state.optJSONObject("last_switch") : null;
        card.addView(Ui.kvRow(act, "最近切换", lastSwitchText(ls)));

        JSONObject le = st.optJSONObject("last_egress");
        card.addView(Ui.kvRow(act, "最近出口检测", egressText(le)));

        boolean afOn = st.optBoolean("auto_fallback", false);
        card.addView(Ui.kvRow(act, "自动回退", afOn ? "已开启（异常时可能自动切回 Mihomo）" : "已关闭（默认，始终以手动选择为准）"));

        long upd = state != null ? state.optLong("updated_at", 0) : 0;
        long stime = st.optLong("server_time", 0);
        card.addView(Ui.kvRow(act, "状态时间", Ui.fmtTime(upd > 0 ? upd : stime)));

        // buttons
        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = Ui.lpWithTop(10, act);
        btns.setLayoutParams(blp);

        final TextView egressBtn = Ui.button(act, "检测出口", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        egressBtn.setLayoutParams(weightedBtnLp(0));
        egressBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!egressBtn.isEnabled()) {
                    return;
                }
                final String original = "检测出口";
                egressBtn.setEnabled(false);
                egressBtn.setText("检测中…");
                act.doEgress(new MainActivity.ResCb() {
                    @Override
                    public void onDone(boolean ok, String message) {
                        if (act.isFinishing() || act.isDestroyed()) {
                            return;
                        }
                        egressBtn.setEnabled(true);
                        egressBtn.setText(original);
                        Ui.toast(act, message);
                    }
                });
            }
        });
        btns.addView(egressBtn);

        TextView detailBtn = Ui.button(act, "状态详情", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        detailBtn.setLayoutParams(weightedBtnLp(1));
        detailBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.switchTab(MainActivity.TAB_STATUS);
            }
        });
        btns.addView(detailBtn);
        card.addView(btns);

        statusBox.addView(card);
    }

    private LinearLayout.LayoutParams weightedBtnLp(int index) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (index == 0) {
            lp.rightMargin = Ui.dp(act, 4);
        } else {
            lp.leftMargin = Ui.dp(act, 4);
        }
        return lp;
    }

    static String lastSwitchText(JSONObject ls) {
        if (ls == null || ls.optLong("ts", 0) <= 0) {
            return "暂无记录";
        }
        String from = ls.optString("from_mode", "");
        String to = ls.optString("to_mode", ls.optString("target", ""));
        String res = ls.optString("result", "");
        String resZh;
        if ("ok".equals(res) || "dry-run-ok".equals(res)) {
            resZh = "成功";
        } else if ("dry-run-failed".equals(res) || "failed".equals(res)) {
            resZh = "失败";
        } else {
            resZh = res;
        }
        if (ls.optBoolean("dry_run", false)) {
            resZh = "演练" + ("成功".equals(resZh) ? "成功" : ("失败".equals(resZh) ? "失败" : resZh));
        }
        StringBuilder sb = new StringBuilder();
        if (!from.isEmpty()) {
            sb.append(Ui.modeShort(from)).append(" → ");
        }
        sb.append(Ui.modeShort(to)).append(" · ").append(resZh).append(" · ").append(Ui.fmtTime(ls.optLong("ts", 0)));
        return sb.toString();
    }

    static String egressText(JSONObject le) {
        if (le == null || le.optLong("ts", 0) <= 0) {
            return "尚未检测";
        }
        if (le.optBoolean("ok", false)) {
            String ip = le.optString("ip", "");
            return (ip.isEmpty() ? "成功" : ip) + " · " + Ui.fmtTime(le.optLong("ts", 0));
        }
        return "失败 · " + Ui.fmtTime(le.optLong("ts", 0));
    }

    // ===================== entries from /api/config =====================

    private void renderEntries(JSONObject cfg) {
        if (entriesBox == null) {
            return;
        }
        entriesBox.removeAllViews();
        if (cfg == null) {
            entriesBox.addView(Ui.text(act, "尚未读取门户配置", 12.5f, Ui.MUTED, false));
            return;
        }
        try {
            Map<String, String> groupNames = new LinkedHashMap<String, String>();
            JSONArray groups = cfg.optJSONArray("groups");
            if (groups != null) {
                for (int i = 0; i < groups.length(); i++) {
                    JSONObject g = groups.optJSONObject(i);
                    if (g != null) {
                        String gid = g.optString("id", "");
                        if (!gid.isEmpty()) {
                            groupNames.put(gid, g.optString("name", gid));
                        }
                    }
                }
            }
            JSONArray cards = cfg.optJSONArray("cards");
            if (cards == null) {
                cards = new JSONArray();
            }
            Map<String, List<JSONObject>> byGroup = new LinkedHashMap<String, List<JSONObject>>();
            for (String gid : groupNames.keySet()) {
                byGroup.put(gid, new ArrayList<JSONObject>());
            }
            for (int i = 0; i < cards.length(); i++) {
                JSONObject c = cards.optJSONObject(i);
                if (c == null) {
                    continue;
                }
                String gid = c.optString("group", "other");
                if (!byGroup.containsKey(gid)) {
                    byGroup.put(gid, new ArrayList<JSONObject>());
                    if (!groupNames.containsKey(gid)) {
                        groupNames.put(gid, gid);
                    }
                }
                byGroup.get(gid).add(c);
            }
            int cols = act.gridColumns();
            boolean firstGroup = true;
            for (Map.Entry<String, List<JSONObject>> e : byGroup.entrySet()) {
                List<JSONObject> list = e.getValue();
                if (list.isEmpty()) {
                    continue;
                }
                Collections.sort(list, new Comparator<JSONObject>() {
                    @Override
                    public int compare(JSONObject a, JSONObject b) {
                        return a.optInt("order", 999) - b.optInt("order", 999);
                    }
                });
                TextView gt = Ui.text(act, groupNames.get(e.getKey()), 12.5f, Ui.MUTED, true);
                LinearLayout.LayoutParams gtlp = Ui.lpWithTop(firstGroup ? 4 : 12, act);
                gtlp.bottomMargin = Ui.dp(act, 2);
                entriesBox.addView(gt, gtlp);
                firstGroup = false;

                for (int i = 0; i < list.size(); i += cols) {
                    LinearLayout row = new LinearLayout(act);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rlp = Ui.lpWithTop(8, act);
                    row.setLayoutParams(rlp);
                    for (int k = 0; k < cols; k++) {
                        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                        if (k > 0) {
                            clp.leftMargin = Ui.dp(act, 5);
                        }
                        if (k < cols - 1) {
                            clp.rightMargin = Ui.dp(act, 5);
                        }
                        if (i + k < list.size()) {
                            row.addView(buildEntryCard(list.get(i + k)), clp);
                        } else {
                            View placeholder = new View(act);
                            row.addView(placeholder, clp);
                        }
                    }
                    entriesBox.addView(row);
                }
            }
            TextView footer = Ui.text(act, "统一管理台 v" + MainActivity.APP_VERSION
                            + " · 门户配置 v" + cfg.optInt("version", 0)
                            + "\n卡片来自门户 /api/config，点击在应用内打开",
                    11f, Ui.DIM, false);
            footer.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams flp = Ui.lpWithTop(18, act);
            entriesBox.addView(footer, flp);
        } catch (Exception e) {
            entriesBox.addView(Ui.text(act, "入口渲染失败：" + e.getMessage(), 12f, Ui.WARN, false));
        }
    }

    private View buildEntryCard(final JSONObject card) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.pressable(act, Ui.PANEL, Ui.LINE, 1f, 12f));
        row.setPadding(Ui.dp(act, 12), Ui.dp(act, 11), Ui.dp(act, 10), Ui.dp(act, 11));
        row.setClickable(true);

        String icon = card.optString("icon", "🔗");
        if (icon.isEmpty()) {
            icon = "🔗";
        }
        TextView ic = Ui.text(act, icon, 17f, Ui.TEXT, false);
        ic.setGravity(Gravity.CENTER);
        ic.setBackground(Ui.rounded(act, Ui.ICON_BG, 10f, 0, 0));
        row.addView(ic, new LinearLayout.LayoutParams(Ui.dp(act, 38), Ui.dp(act, 38)));

        LinearLayout texts = new LinearLayout(act);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dp(act, 10);
        texts.setLayoutParams(tlp);

        String title = card.optString("title", "入口");
        String url = card.optString("url", "");
        String id = card.optString("id", "");

        LinearLayout titleRow = new LinearLayout(act);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView tt = Ui.text(act, title, 14f, Ui.TEXT, false);
        tt.setMaxLines(2);
        tt.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(tt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if ("c-mihomo".equals(id)) {
            titleRow.addView(Ui.badge(act, "原生监控", Ui.ACCENT));
        }
        texts.addView(titleRow);

        String desc = card.optString("description", "");
        if (!desc.isEmpty()) {
            TextView dt = Ui.text(act, desc, 11.5f, Ui.MUTED, false);
            dt.setMaxLines(2);
            dt.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams dlp = Ui.lpWithTop(2, act);
            texts.addView(dt, dlp);
        }

        String host = "";
        try {
            Uri u = Uri.parse(url);
            host = u.getHost() == null ? "" : u.getHost();
            if (u.getPort() > 0) {
                host += ":" + u.getPort();
            }
        } catch (Exception ignored) {
        }
        if (!host.isEmpty()) {
            TextView ht = Ui.text(act, host, 10.5f, Ui.DIM, false);
            ht.setSingleLine(true);
            LinearLayout.LayoutParams hlp = Ui.lpWithTop(3, act);
            texts.addView(ht, hlp);
        }
        row.addView(texts);

        ImageView chev = new ImageView(act);
        chev.setImageResource(R.drawable.ic_chevron_right);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.dp(act, 18), Ui.dp(act, 18));
        clp.leftMargin = Ui.dp(act, 4);
        row.addView(chev, clp);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.openCard(card);
            }
        });
        return row;
    }

    @Override
    public void onShown() {
        act.maybeAutoRefreshStatus();
    }

    @Override
    public void onHidden() {
    }
}
