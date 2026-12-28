package com.ralprong.mmtportal;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 状态面板：模式/切换记录、出口检测、组件健康（旧链路 adapter、插件 adapter、官方插件）、
 * 猫猫云 GUI 暂停/恢复、容器服务、网络探测。
 */
class StatusPage implements TabPage {
    private final MainActivity act;

    private ScrollView scroll;
    private LinearLayout body;

    private String egressMsg = "";
    private int egressMsgColor = Ui.MUTED;
    private String guiMsg = "";
    private int guiMsgColor = Ui.MUTED;
    private String svcMsg = "";
    private int svcMsgColor = Ui.MUTED;
    private boolean egressBusy = false;
    private boolean guiBusy = false;

    StatusPage(MainActivity act) {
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

        body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        render(act.status);
        return scroll;
    }

    @Override
    public void onStatus(JSONObject status) {
        render(status);
    }

    @Override
    public void onConfig(JSONObject config) {
    }

    @Override
    public void onShown() {
        act.maybeAutoRefreshStatus();
        render(act.status);
    }

    @Override
    public void onHidden() {
    }

    private void render(JSONObject st) {
        if (body == null) {
            return;
        }
        int sy = scroll != null ? scroll.getScrollY() : 0;
        body.removeAllViews();

        if (st == null) {
            LinearLayout card = Ui.card(act);
            card.addView(Ui.text(act, "暂无状态数据，请点击“刷新”。", 13f, Ui.MUTED, false));
            body.addView(card);
            return;
        }

        JSONObject state = st.optJSONObject("state");
        JSONObject helper = st.optJSONObject("helper");

        // ---------------- header ----------------
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(act, "运行状态", 17f, Ui.TEXT, true);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        long ts = st.optLong("server_time", 0);
        head.addView(Ui.text(act, "更新 " + Ui.fmtClock(ts), 11.5f, Ui.MUTED, false));
        TextView refresh = Ui.smallButton(act, "刷新", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = Ui.dp(act, 8);
        refresh.setLayoutParams(rlp);
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.refreshStatus(new Runnable() {
                    @Override
                    public void run() {
                        Ui.toast(act, "状态已刷新");
                    }
                });
            }
        });
        head.addView(refresh);
        body.addView(head);

        // ---------------- 模式与切换 ----------------
        body.addView(buildModeCard(st, state, helper));

        // ---------------- 出口检测 ----------------
        body.addView(buildEgressCard(st, state));

        // ---------------- 组件健康 ----------------
        body.addView(buildHealthCard(helper, st));

        // ---------------- GUI ----------------
        body.addView(buildGuiCard(state, helper));

        // ---------------- 容器服务 ----------------
        body.addView(buildServicesCard(st, state));

        // ---------------- 网络探测 ----------------
        body.addView(buildProbesCard(st));

        final int targetY = sy;
        if (scroll != null) {
            scroll.post(new Runnable() {
                @Override
                public void run() {
                    scroll.scrollTo(0, targetY);
                }
            });
        }
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = Ui.lpWithTop(12, act);
        return lp;
    }

    private LinearLayout cardTitle(String s, String badgeText, int badgeColor) {
        LinearLayout card = Ui.card(act);
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(Ui.text(act, s, 14f, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (badgeText != null && !badgeText.isEmpty()) {
            row.addView(Ui.badge(act, badgeText, badgeColor));
        }
        card.addView(row);
        card.addView(Ui.spacer(act, 0, 4));
        return card;
    }

    private void addMsg(LinearLayout parent, String msg, int color) {
        if (msg == null || msg.isEmpty()) {
            return;
        }
        TextView t = Ui.text(act, msg, 12f, color, false);
        LinearLayout.LayoutParams lp = Ui.lpWithTop(8, act);
        parent.addView(t, lp);
    }

    private View buildModeCard(JSONObject st, JSONObject state, JSONObject helper) {
        String mode = st.optString("mode", "");
        String helperMode = helper != null ? helper.optString("mode", "") : "";
        LinearLayout card = cardTitle("模式与切换", Ui.modeName(mode), Ui.modeColor(mode));

        card.addView(Ui.kvRow(act, "门户记录模式", state != null ? Ui.modeName(state.optString("mode", "")) : "-"));
        card.addView(Ui.kvRow(act, "helper 模式", helperMode.isEmpty() ? "-" : Ui.modeName(helperMode)));
        card.addView(Ui.kvRow(act, "代理规则哈希", Ui.shortHash(st.optString("armproxy_norm_hash", ""))));

        JSONObject ls = state != null ? state.optJSONObject("last_switch") : null;
        card.addView(Ui.kvRow(act, "最近切换", HomePage.lastSwitchText(ls)));
        if (ls != null) {
            String from = ls.optString("from_mode", "");
            String to = ls.optString("to_mode", "");
            if (!from.isEmpty() || !to.isEmpty()) {
                card.addView(Ui.kvRow(act, "切换路径", Ui.modeShort(from) + " → " + Ui.modeShort(to)));
            }
            String bh = ls.optString("before_hash", "");
            String ah = ls.optString("after_hash", "");
            if (!bh.isEmpty() || !ah.isEmpty()) {
                card.addView(Ui.kvRow(act, "哈希变化", Ui.shortHash(bh) + " → " + Ui.shortHash(ah)));
            }
            String err = ls.isNull("error") ? "" : ls.optString("error", "");
            if (!err.isEmpty()) {
                card.addView(Ui.kvRow(act, "切换错误", err));
            }
            String note = ls.isNull("note") ? "" : ls.optString("note", "");
            if (!note.isEmpty()) {
                TextView n = Ui.text(act, note, 11.5f, Ui.MUTED, false);
                card.addView(n, Ui.lpWithTop(4, act));
            }
        }

        boolean afOn = st.optBoolean("auto_fallback", false);
        card.addView(Ui.kvRow(act, "自动回退总开关", afOn ? "已开启" : "已关闭（默认）"));
        long upd = state != null ? state.optLong("updated_at", 0) : 0;
        card.addView(Ui.kvRow(act, "状态更新时间", Ui.fmtTime(upd)));

        LinearLayout.LayoutParams lp = cardLp();
        card.setLayoutParams(lp);
        return card;
    }

    private View buildEgressCard(JSONObject st, JSONObject state) {
        JSONObject le = st.optJSONObject("last_egress");
        boolean ok = le != null && le.optBoolean("ok", false);
        String badge;
        int color;
        if (le == null || le.optLong("ts", 0) <= 0) {
            badge = "未检测";
            color = Ui.MUTED;
        } else if (ok) {
            badge = "正常";
            color = Ui.GREEN;
        } else {
            badge = "失败";
            color = Ui.DANGER;
        }
        LinearLayout card = cardTitle("出口检测", badge, color);
        if (le != null && le.optLong("ts", 0) > 0) {
            card.addView(Ui.kvRow(act, "检测结果", ok ? "成功" : "失败"));
            card.addView(Ui.kvRow(act, "出口 IP", le.isNull("ip") ? "-" : le.optString("ip", "")));
            card.addView(Ui.kvRow(act, "代理", le.isNull("proxy") ? "-" : le.optString("proxy", "")));
            card.addView(Ui.kvRow(act, "目标", le.isNull("target") ? "-" : le.optString("target", "")));
            String err = le.isNull("error") ? "" : le.optString("error", "");
            if (!err.isEmpty()) {
                card.addView(Ui.kvRow(act, "错误", err));
            }
            String note = le.isNull("note") ? "" : le.optString("note", "");
            if (!note.isEmpty()) {
                card.addView(Ui.kvRow(act, "说明", note));
            }
            card.addView(Ui.kvRow(act, "检测时间", Ui.fmtTime(le.optLong("ts", 0))));
        } else {
            card.addView(Ui.text(act, "尚未执行过出口检测。检测会按当前模式选择代理路径（旧链路 relay / 官方插件 SOCKS / Mihomo 控制器延迟测试）访问出口 IP 服务，成功后 5 分钟内不可重复检测。",
                    12f, Ui.MUTED, false));
        }
        addMsg(card, egressMsg, egressMsgColor);

        final TextView btn = Ui.button(act, egressBusy ? "检测中…" : "立即检测出口", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        btn.setEnabled(!egressBusy);
        btn.setLayoutParams(Ui.lpWithTop(10, act));
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (egressBusy) {
                    return;
                }
                egressBusy = true;
                egressMsg = "";
                render(act.status);
                act.doEgress(new MainActivity.ResCb() {
                    @Override
                    public void onDone(boolean ok, String message) {
                        egressBusy = false;
                        egressMsg = (ok ? "✓ " : "✗ ") + message;
                        egressMsgColor = ok ? Ui.GREEN : Ui.WARN;
                        render(act.status);
                    }
                });
            }
        });
        card.addView(btn);

        LinearLayout.LayoutParams lp = cardLp();
        card.setLayoutParams(lp);
        return card;
    }

    private View buildHealthCard(JSONObject helper, JSONObject st) {
        boolean anyBad = false;
        JSONObject ad = st.optJSONObject("adapter");
        JSONObject pad = st.optJSONObject("plugin_adapter");
        JSONObject plug = st.optJSONObject("plugin");
        if (ad != null && !ad.optBoolean("ok", false)) {
            anyBad = true;
        }
        if (pad != null && !pad.optBoolean("ok", false)) {
            anyBad = true;
        }
        if (plug != null && !plug.optBoolean("ok", false)) {
            anyBad = true;
        }
        boolean helperOk = helper != null && helper.optBoolean("ok", false);
        if (!helperOk) {
            anyBad = true;
        }
        LinearLayout card = cardTitle("组件健康", anyBad ? "存在异常" : "全部正常", anyBad ? Ui.WARN : Ui.GREEN);
        if (helper != null) {
            card.addView(Ui.kvRow(act, "受限 helper", helperOk ? "正常" : "异常"));
        }
        card.addView(buildAdapterBlock("猫猫云旧链路（adapter）", ad != null ? ad : st.optJSONObject("adapter")));
        card.addView(buildAdapterBlock("官方插件适配器（plugin_adapter）", pad));
        card.addView(buildPluginBlock(plug));

        LinearLayout.LayoutParams lp = cardLp();
        card.setLayoutParams(lp);
        return card;
    }

    private View buildAdapterBlock(String title, JSONObject adapter) {
        LinearLayout box = Ui.subCard(act);
        LinearLayout.LayoutParams blp = Ui.lpWithTop(10, act);
        box.setLayoutParams(blp);

        boolean ok = adapter != null && adapter.optBoolean("ok", false);
        JSONObject h = adapter != null ? adapter.optJSONObject("health") : null;

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(act, title, 13f, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(Ui.dot(act, adapter == null ? Ui.DIM : (ok ? Ui.GREEN : Ui.DANGER), 8));
        box.addView(head);

        if (h == null) {
            box.addView(Ui.text(act, "无数据", 12f, Ui.MUTED, false));
            return box;
        }

        // 4 health checks
        LinearLayout checks = new LinearLayout(act);
        checks.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams clp = Ui.lpWithTop(8, act);
        checks.setLayoutParams(clp);
        String[][] items = {
                {"转发", "relay_ok"},
                {"SOCKS", "socks_ok"},
                {"DNS", "dns_ok"},
                {"出口", "egress_ok"}
        };
        for (String[] it : items) {
            boolean good = h.optBoolean(it[1], false);
            LinearLayout cell = new LinearLayout(act);
            cell.setOrientation(LinearLayout.HORIZONTAL);
            cell.setGravity(Gravity.CENTER_VERTICAL);
            cell.addView(Ui.dot(act, good ? Ui.GREEN : Ui.DANGER, 7));
            TextView lt = Ui.text(act, it[0], 11.5f, good ? Ui.TEXT : Ui.WARN, false);
            LinearLayout.LayoutParams ltlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ltlp.leftMargin = Ui.dp(act, 4);
            cell.addView(lt, ltlp);
            checks.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        box.addView(checks);

        box.addView(Ui.kvRow(act, "模式", h.optString("mode", "-")));
        String egressIp = h.optString("egress_ip", "");
        if (!egressIp.isEmpty()) {
            box.addView(Ui.kvRow(act, "出口 IP", egressIp));
        }
        box.addView(Ui.kvRow(act, "SOCKS 地址", h.optString("socks_addr", "-")));
        box.addView(Ui.kvRow(act, "运行时长", Ui.fmtDur(h.optLong("uptime_seconds", 0))));
        box.addView(Ui.kvRow(act, "失败计数", "转发 " + h.optInt("relay_fails", 0)
                + " · SOCKS " + h.optInt("socks_fails", 0)
                + " · DNS " + h.optInt("dns_fails", 0)
                + " · 出口 " + h.optInt("egress_fails", 0)));
        box.addView(Ui.kvRow(act, "自动回退（adapter 生效）", h.optBoolean("auto_fallback_enabled", false) ? "已开启" : "已关闭"));
        JSONArray listeners = h.optJSONArray("listeners");
        if (listeners != null && listeners.length() > 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < listeners.length(); i++) {
                if (i > 0) {
                    sb.append("\n");
                }
                sb.append(listeners.optString(i, ""));
            }
            box.addView(Ui.kvRow(act, "监听", sb.toString()));
        }
        String err = h.optString("last_error", "");
        if (!err.isEmpty()) {
            TextView et = Ui.text(act, "最近错误：" + err, 11.5f, Ui.WARN, false);
            box.addView(et, Ui.lpWithTop(6, act));
        }
        return box;
    }

    private View buildPluginBlock(JSONObject plug) {
        LinearLayout box = Ui.subCard(act);
        LinearLayout.LayoutParams blp = Ui.lpWithTop(10, act);
        box.setLayoutParams(blp);

        boolean ok = plug != null && plug.optBoolean("ok", false);
        boolean ready = plug != null && plug.optBoolean("ready", false);
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(act, "猫猫云官方插件（plugin）", 13f, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(Ui.badge(act, plug == null ? "无数据" : (ready ? "就绪" : "未就绪"),
                plug == null ? Ui.MUTED : (ready ? Ui.GREEN : Ui.WARN)));
        box.addView(head);

        if (plug == null) {
            return box;
        }
        JSONObject core = plug.optJSONObject("core");
        JSONObject auth = plug.optJSONObject("auth");
        if (core != null) {
            String kernel = (core.optBoolean("installed", false) ? "已安装" : "未安装")
                    + " · " + (core.optBoolean("verified", false) ? "已校验" : "未校验")
                    + " · " + (core.optBoolean("loaded", false) ? "已加载" : "未加载");
            box.addView(Ui.kvRow(act, "内核", kernel));
            box.addView(Ui.kvRow(act, "内核状态", core.optString("state", "-")
                    + " · " + core.optString("mode", "-") + " · " + core.optString("arch", "-")));
        }
        if (auth != null) {
            box.addView(Ui.kvRow(act, "登录状态", auth.optBoolean("logged_in", false) ? "已登录" : "未登录"));
            box.addView(Ui.kvRow(act, "信息同步", auth.optBoolean("info_synced", false) ? "已同步" : "未同步"));
            String exp = auth.isNull("expired_at") ? "-" : auth.optString("expired_at", "-");
            box.addView(Ui.kvRow(act, "到期时间", exp));
            long used = auth.optLong("used_down", 0) + auth.optLong("used_up", 0);
            long total = auth.optLong("transfer_enable", 0);
            String traffic = Ui.fmtBytes(used) + (total > 0 ? " / " + Ui.fmtBytes(total) : "");
            box.addView(Ui.kvRow(act, "已用流量", traffic));
        }
        box.addView(Ui.kvRow(act, "代理开关", plug.optBoolean("proxy_enabled", false) ? "已开启" : "已关闭"));
        box.addView(Ui.kvRow(act, "就绪状态", ready ? "就绪" : "未就绪"));
        if (!ok) {
            box.addView(Ui.text(act, "插件状态探测异常", 11.5f, Ui.WARN, false));
        }
        return box;
    }

    private View buildGuiCard(JSONObject state, JSONObject helper) {
        JSONObject gui = helper != null ? helper.optJSONObject("gui") : null;
        String gstate = gui != null ? gui.optString("state", "") : "";
        boolean running = "running".equals(gstate);
        boolean paused = "paused".equals(gstate);
        String badge = running ? "运行中" : (paused ? "已暂停" : (gstate.isEmpty() ? "未知" : gstate));
        int color = running ? Ui.GREEN : (paused ? Ui.WARN : Ui.MUTED);
        LinearLayout card = cardTitle("猫猫云 GUI（旧客户端）", badge, color);

        if (gui != null) {
            card.addView(Ui.kvRow(act, "GUI 状态", badge));
            JSONArray pids = gui.optJSONArray("pids");
            StringBuilder sb = new StringBuilder();
            if (pids != null) {
                for (int i = 0; i < pids.length(); i++) {
                    if (i > 0) {
                        sb.append(", ");
                    }
                    sb.append(pids.opt(i));
                }
            }
            card.addView(Ui.kvRow(act, "进程 PID", sb.length() == 0 ? "-" : sb.toString()));
        } else {
            card.addView(Ui.text(act, "未读取到 GUI 状态", 12f, Ui.MUTED, false));
        }
        JSONObject la = state != null ? state.optJSONObject("last_gui_action") : null;
        if (la != null && la.optLong("ts", 0) > 0) {
            card.addView(Ui.kvRow(act, "最近操作", la.optString("action", "-") + " · "
                    + la.optString("result", "-") + " · " + Ui.fmtTime(la.optLong("ts", 0))));
            String note = la.isNull("note") ? "" : la.optString("note", "");
            if (!note.isEmpty()) {
                card.addView(Ui.text(act, note, 11.5f, Ui.MUTED, false));
            }
        }
        card.addView(Ui.text(act, "暂停 GUI 会向 qemu 进程发送暂停信号，可释放约 1 核 CPU；不会影响已加载的透明代理规则。",
                11.5f, Ui.DIM, false));
        addMsg(card, guiMsg, guiMsgColor);

        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = Ui.lpWithTop(10, act);
        btns.setLayoutParams(blp);

        final TextView pauseBtn = Ui.button(act, "暂停 GUI", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l1.rightMargin = Ui.dp(act, 4);
        pauseBtn.setLayoutParams(l1);
        pauseBtn.setEnabled(!guiBusy);
        pauseBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmGui(true);
            }
        });
        btns.addView(pauseBtn);

        final TextView resumeBtn = Ui.button(act, "恢复 GUI", Ui.BTN_GREEN, Ui.BTN_GREEN_LINE, Ui.TEXT);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l2.leftMargin = Ui.dp(act, 4);
        resumeBtn.setLayoutParams(l2);
        resumeBtn.setEnabled(!guiBusy);
        resumeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmGui(false);
            }
        });
        btns.addView(resumeBtn);
        card.addView(btns);

        LinearLayout.LayoutParams lp = cardLp();
        card.setLayoutParams(lp);
        return card;
    }

    private void confirmGui(final boolean pause) {
        if (guiBusy) {
            return;
        }
        String title = pause ? "暂停猫猫云 GUI" : "恢复猫猫云 GUI";
        String msg = pause
                ? "将向猫猫云 GUI（qemu）进程发送暂停信号以释放 CPU。\n确定暂停？"
                : "将向猫猫云 GUI（qemu）进程发送恢复信号。\n确定恢复？";
        AlertDialog d = new AlertDialog.Builder(act)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton(pause ? "确认暂停" : "确认恢复", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        guiBusy = true;
                        guiMsg = "";
                        render(act.status);
                        act.doGui(pause, new MainActivity.ResCb() {
                            @Override
                            public void onDone(boolean ok, String message) {
                                guiBusy = false;
                                guiMsg = (ok ? "✓ " : "✗ ") + message;
                                guiMsgColor = ok ? Ui.GREEN : Ui.WARN;
                                render(act.status);
                            }
                        });
                    }
                })
                .setNegativeButton("取消", null)
                .create();
        d.show();
        act.styleDialog(d);
    }

    private View buildServicesCard(JSONObject st, JSONObject state) {
        LinearLayout card = cardTitle("容器服务", null, Ui.MUTED);
        JSONObject svc = st.optJSONObject("services");
        if (svc == null) {
            JSONObject h = st.optJSONObject("helper");
            if (h != null) {
                svc = h.optJSONObject("services");
            }
        }
        addServiceRow(card, "软路由 openwrt-arm", "openwrt-arm", svc);
        addServiceRow(card, "个人博客 ra-ralprong-blog", "blog", svc);

        JSONObject ls = state != null ? state.optJSONObject("last_service_action") : null;
        if (ls != null && ls.optLong("ts", 0) > 0) {
            card.addView(Ui.kvRow(act, "最近操作", ls.optString("name", "-") + " · "
                    + ls.optString("result", "-") + " · " + ls.optString("state", "-") + " · "
                    + Ui.fmtTime(ls.optLong("ts", 0))));
            String err = ls.isNull("error") ? "" : ls.optString("error", "");
            if (!err.isEmpty()) {
                card.addView(Ui.text(act, "错误：" + err, 11.5f, Ui.WARN, false));
            }
        }
        addMsg(card, svcMsg, svcMsgColor);
        LinearLayout.LayoutParams lp = cardLp();
        card.setLayoutParams(lp);
        return card;
    }

    private void addServiceRow(LinearLayout card, String label, final String name, JSONObject svc) {
        String state = svc != null ? svc.optString(name, "") : "";
        boolean running = "running".equals(state);
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(act, 5), 0, Ui.dp(act, 5));

        row.addView(Ui.dot(act, svc == null ? Ui.DIM : (running ? Ui.GREEN : Ui.DANGER), 8));
        TextView lt = Ui.text(act, label, 12.5f, Ui.TEXT, false);
        LinearLayout.LayoutParams ltlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ltlp.leftMargin = Ui.dp(act, 6);
        row.addView(lt, ltlp);
        TextView stv = Ui.text(act, svc == null ? "未知" : (running ? "运行中" : Ui.stateZh(state)), 12f,
                running ? Ui.GREEN : (svc == null ? Ui.MUTED : Ui.DANGER), false);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.rightMargin = Ui.dp(act, 8);
        row.addView(stv, stlp);

        final TextView btn = Ui.smallButton(act, "▶ 启动", Ui.BTN_GREEN, Ui.BTN_GREEN_LINE, Ui.TEXT);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!btn.isEnabled()) {
                    return;
                }
                btn.setEnabled(false);
                btn.setText("启动中…");
                svcMsg = "";
                act.startService(name, new MainActivity.ResCb() {
                    @Override
                    public void onDone(boolean ok, String message) {
                        svcMsg = (ok ? "✓ " : "✗ ") + name + "：" + message;
                        svcMsgColor = ok ? Ui.GREEN : Ui.WARN;
                        render(act.status);
                    }
                });
            }
        });
        row.addView(btn);
        card.addView(row);
    }

    private View buildProbesCard(JSONObject st) {
        JSONObject p = st.optJSONObject("backend_probes");
        LinearLayout card = cardTitle("网络探测（门户后端）", null, Ui.MUTED);
        if (p == null) {
            card.addView(Ui.text(act, "无探测数据", 12f, Ui.MUTED, false));
        } else {
            addProbeRow(card, "局域网网关", p.optJSONObject("lan_gateway"));
            JSONObject dg = p.optJSONObject("dns_gw");
            card.addView(Ui.kvRow(act, "网关 DNS", probeText(dg) + dnsExtra(dg)));
            JSONObject dp = p.optJSONObject("dns_public");
            card.addView(Ui.kvRow(act, "公网 DNS", probeText(dp) + dnsExtra(dp)));
            card.addView(Ui.kvRow(act, "HTTP 访问", httpText(p.optJSONObject("internet_http"))));
            card.addView(Ui.kvRow(act, "HTTPS 访问", httpText(p.optJSONObject("internet_https"))));
            String cip = p.isNull("container_ip") ? "" : p.optString("container_ip", "");
            if (!cip.isEmpty()) {
                card.addView(Ui.kvRow(act, "门户容器 IP", cip));
            }
            card.addView(Ui.kvRow(act, "探测时间", Ui.fmtTime(st.optLong("backend_probes_ts", 0))));
        }
        LinearLayout.LayoutParams lp = cardLp();
        card.setLayoutParams(lp);
        return card;
    }

    private void addProbeRow(LinearLayout card, String label, JSONObject probe) {
        card.addView(Ui.kvRow(act, label, probeText(probe)));
    }

    private String probeText(JSONObject probe) {
        if (probe == null) {
            return "-";
        }
        boolean ok = probe.optBoolean("ok", false);
        return (ok ? "正常" : "异常") + " · " + probe.optInt("ms", 0) + " ms";
    }

    private String dnsExtra(JSONObject probe) {
        if (probe == null) {
            return "";
        }
        String server = probe.optString("server", "");
        StringBuilder sb = new StringBuilder();
        if (!server.isEmpty()) {
            sb.append(" · ").append(server);
        }
        JSONArray ips = probe.optJSONArray("ips");
        if (ips != null && ips.length() > 0) {
            sb.append(" → ").append(ips.optString(0, ""));
        }
        return sb.toString();
    }

    private String httpText(JSONObject probe) {
        if (probe == null) {
            return "-";
        }
        boolean ok = probe.optBoolean("ok", false);
        return (ok ? "正常" : "异常") + " · HTTP " + probe.optInt("code", 0) + " · " + probe.optInt("ms", 0) + " ms";
    }
}
