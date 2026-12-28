package com.ralprong.mmtportal;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 模式切换：cat（猫猫云旧链路）/ mihomo（软路由 Mihomo）/ plugin（猫猫云官方插件）。
 * 先读取 /api/switch/plan 展示风险与步骤，再选择 dry-run 演练或确认真实切换。
 */
class ModesPage implements TabPage {
    private final MainActivity act;

    private ScrollView scroll;
    private LinearLayout body;
    private boolean busy = false;
    private boolean afBusy = false;
    private String afMsg = "";
    private int afMsgColor = Ui.MUTED;

    ModesPage(MainActivity act) {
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
        render();
        return scroll;
    }

    @Override
    public void onConfig(JSONObject config) {
    }

    @Override
    public void onStatus(JSONObject status) {
        render();
    }

    @Override
    public void onShown() {
        act.maybeAutoRefreshStatus();
        render();
    }

    @Override
    public void onHidden() {
    }

    private void render() {
        if (body == null) {
            return;
        }
        body.removeAllViews();
        JSONObject st = act.status;
        String cur = st != null ? st.optString("mode", "") : "";

        // header
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(act, "模式切换", 17f, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!cur.isEmpty()) {
            head.addView(Ui.badge(act, "当前：" + Ui.modeName(cur), Ui.modeColor(cur)));
        }
        body.addView(head);

        LinearLayout info = Ui.card(act);
        LinearLayout.LayoutParams ilp = Ui.lpWithTop(10, act);
        info.setLayoutParams(ilp);
        info.addView(Ui.text(act, "切换会修改 OpenWrt 的 armproxy 透明代理规则（仅通过受限 helper 固定动作执行）。每次切换前先展示计划与风险，可先 dry-run 演练；真实切换需勾选确认。",
                12f, Ui.MUTED, false));
        body.addView(info);

        // 自动回退总开关（默认关闭）
        boolean afOn = st != null && st.optBoolean("auto_fallback", false);
        LinearLayout afCard = Ui.card(act);
        afCard.setLayoutParams(Ui.lpWithTop(10, act));
        LinearLayout afHead = new LinearLayout(act);
        afHead.setOrientation(LinearLayout.HORIZONTAL);
        afHead.setGravity(Gravity.CENTER_VERTICAL);
        afHead.addView(Ui.text(act, "自动回退总开关", 14f, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        afHead.addView(Ui.badge(act, afOn ? "已开启" : "已关闭（默认）", afOn ? Ui.WARN : Ui.GREEN));
        afCard.addView(afHead);
        afCard.addView(Ui.text(act, "关闭时任何模式都不会自动回退或自动切换，始终以你手动选择的模式为准。开启后仅猫猫云旧链路 adapter 在连续健康检查失败时可能自动切回 Mihomo。",
                12f, Ui.MUTED, false), Ui.lpWithTop(6, act));
        final CheckBox afCheck = new CheckBox(act);
        afCheck.setText("允许自动回退");
        afCheck.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        afCheck.setTextColor(Ui.TEXT);
        afCheck.setChecked(afOn);
        afCheck.setEnabled(!afBusy);
        afCheck.setButtonTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        afCheck.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, final boolean isChecked) {
                if (afBusy) {
                    return;
                }
                afBusy = true;
                afCheck.setEnabled(false);
                afMsg = "正在设置…";
                afMsgColor = Ui.MUTED;
                render();
                act.setAutoFallback(isChecked, new MainActivity.ResCb() {
                    @Override
                    public void onDone(boolean ok, String message) {
                        afBusy = false;
                        if (act.isFinishing() || act.isDestroyed()) {
                            return;
                        }
                        afMsg = (ok ? "✓ " : "✗ ") + message;
                        afMsgColor = ok ? Ui.GREEN : Ui.WARN;
                        render();
                    }
                });
            }
        });
        afCard.addView(afCheck, Ui.lpWithTop(6, act));
        if (!afMsg.isEmpty()) {
            TextView afm = Ui.text(act, afMsg, 12f, afMsgColor, false);
            afCard.addView(afm, Ui.lpWithTop(4, act));
        }
        body.addView(afCard);

        body.addView(buildModeCard("cat", "猫猫云旧链路",
                "流量经旧猫猫云客户端（qemu GUI）与中继转发：DNS 53 → adapter 1054，TCP → tproxy 17992，relay 192.168.50.178:17892。",
                "cat · adapter 127.0.0.1:17992 / 1054", cur));
        body.addView(buildModeCard("mihomo", "软路由 Mihomo",
                "恢复 OpenWrt 原透明代理规则：DNS → 1053，tproxy → Mihomo 127.0.0.1:7893（PID 3163）。",
                "mihomo · tproxy 7893 · 规则哈希 af216644…", cur));
        body.addView(buildModeCard("plugin", "猫猫云官方插件",
                "流量转发到 OpenWrt 官方插件内核（192.168.50.180:7893）：DNS 53 → 1055，TCP → tproxy 17982；插件异常不会自动回退，自动回退总开关默认关闭，关闭时任何模式都不会自动切换。",
                "plugin · adapter 127.0.0.1:17982 / 1055", cur));

        // 最近切换 + 自动回退
        JSONObject state = st != null ? st.optJSONObject("state") : null;
        JSONObject ls = state != null ? state.optJSONObject("last_switch") : null;
        LinearLayout rec = Ui.card(act);
        LinearLayout.LayoutParams rlp = Ui.lpWithTop(12, act);
        rec.setLayoutParams(rlp);
        rec.addView(Ui.text(act, "最近切换记录", 14f, Ui.TEXT, true));
        rec.addView(Ui.spacer(act, 0, 4));
        rec.addView(Ui.kvRow(act, "结果", HomePage.lastSwitchText(ls)));
        if (ls != null && ls.optLong("ts", 0) > 0) {
            String note = ls.isNull("note") ? "" : ls.optString("note", "");
            if (!note.isEmpty()) {
                rec.addView(Ui.text(act, note, 11.5f, Ui.MUTED, false));
            }
            String err = ls.isNull("error") ? "" : ls.optString("error", "");
            if (!err.isEmpty()) {
                rec.addView(Ui.text(act, "错误：" + err, 11.5f, Ui.WARN, false));
            }
        }
        rec.addView(Ui.divider(act));
        rec.addView(Ui.kvRow(act, "自动回退总开关", afOn ? "已开启" : "已关闭（默认）"));
        body.addView(rec);
    }

    private View buildModeCard(final String target, String title, String desc, String tech, String cur) {
        boolean active = target.equals(cur);
        LinearLayout card = Ui.card(act);
        if (active) {
            card.setBackground(Ui.rounded(act, Ui.PANEL, 14f, Ui.modeColor(target), 1.5f));
        }
        LinearLayout.LayoutParams lp = Ui.lpWithTop(10, act);
        card.setLayoutParams(lp);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(act, title, 15f, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (active) {
            head.addView(Ui.badge(act, "当前生效", Ui.GREEN));
        } else {
            head.addView(Ui.badge(act, target, Ui.modeColor(target)));
        }
        card.addView(head);

        TextView d = Ui.text(act, desc, 12f, Ui.MUTED, false);
        card.addView(d, Ui.lpWithTop(6, act));

        TextView t = Ui.text(act, tech, 11f, Ui.DIM, false);
        card.addView(t, Ui.lpWithTop(4, act));

        final TextView btn = Ui.button(act, "查看计划并切换…", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        btn.setLayoutParams(Ui.lpWithTop(10, act));
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (busy) {
                    Ui.toast(act, "正在处理上一次请求…");
                    return;
                }
                busy = true;
                btn.setEnabled(false);
                btn.setText("正在获取切换计划…");
                act.loadSwitchPlan(target, new MainActivity.JsonCb() {
                    @Override
                    public void onDone(JSONObject data, String error, int code) {
                        busy = false;
                        if (act.isFinishing() || act.isDestroyed()) {
                            return;
                        }
                        btn.setEnabled(true);
                        btn.setText("查看计划并切换…");
                        if (data != null) {
                            showPlanDialog(data);
                        } else {
                            Ui.toast(act, "获取切换计划失败：" + (error == null ? "未知错误" : error));
                        }
                    }
                });
            }
        });
        card.addView(btn);
        return card;
    }

    private void showPlanDialog(final JSONObject plan) {
        final String target = plan.optString("target", "");
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(act, 20), Ui.dp(act, 16), Ui.dp(act, 20), Ui.dp(act, 8));

        box.addView(Ui.text(act, "切换到：" + Ui.modeName(target), 16f, Ui.TEXT, true));
        LinearLayout.LayoutParams rlp = Ui.lpWithTop(6, act);
        TextView risk = Ui.text(act, "风险：" + plan.optString("risk", "-"), 12.5f, Ui.WARN, false);
        box.addView(risk, rlp);

        TextView stepsTitle = Ui.text(act, "执行步骤", 12.5f, Ui.MUTED, true);
        box.addView(stepsTitle, Ui.lpWithTop(10, act));

        JSONArray steps = plan.optJSONArray("steps");
        if (steps != null) {
            for (int i = 0; i < steps.length(); i++) {
                TextView s = Ui.text(act, steps.optString(i, ""), 12f, Ui.TEXT, false);
                s.setLineSpacing(Ui.dp(act, 3), 1.0f);
                box.addView(s, Ui.lpWithTop(6, act));
            }
        }
        JSONArray blocked = plan.optJSONArray("blocked_until_approval");
        if (blocked != null && blocked.length() > 0) {
            StringBuilder sb = new StringBuilder("需先满足：");
            for (int i = 0; i < blocked.length(); i++) {
                if (i > 0) {
                    sb.append("；");
                }
                sb.append(blocked.optString(i, ""));
            }
            box.addView(Ui.text(act, sb.toString(), 12f, Ui.WARN, false), Ui.lpWithTop(8, act));
        }
        String note = plan.optString("note", "");
        if (!note.isEmpty()) {
            box.addView(Ui.text(act, note, 11.5f, Ui.DIM, false), Ui.lpWithTop(8, act));
        }

        final CheckBox confirm = new CheckBox(act);
        confirm.setText("我已知晓风险，确认执行真实切换");
        confirm.setTextSize(13f);
        confirm.setTextColor(Ui.TEXT);
        confirm.setButtonTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        box.addView(confirm, Ui.lpWithTop(8, act));

        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = Ui.lpWithTop(8, act);
        btns.setLayoutParams(blp);

        final AlertDialog[] holder = new AlertDialog[1];

        TextView dryBtn = Ui.button(act, "仅演练 (dry-run)", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l1.rightMargin = Ui.dp(act, 4);
        dryBtn.setLayoutParams(l1);
        dryBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
                runSwitch(target, true);
            }
        });
        btns.addView(dryBtn);

        TextView execBtn = Ui.button(act, "确认执行切换", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l2.leftMargin = Ui.dp(act, 4);
        execBtn.setLayoutParams(l2);
        execBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!confirm.isChecked()) {
                    Ui.toast(act, "请先勾选“我已知晓风险”");
                    return;
                }
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
                runSwitch(target, false);
            }
        });
        btns.addView(execBtn);
        box.addView(btns);

        ScrollView sv = new ScrollView(act);
        sv.addView(box);
        int maxH = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.66f);
        sv.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));

        AlertDialog d = new AlertDialog.Builder(act)
                .setView(sv)
                .setNegativeButton("取消", null)
                .create();
        d.show();
        act.styleDialog(d);
        holder[0] = d;
    }

    private void runSwitch(final String target, final boolean dryRun) {
        if (busy) {
            return;
        }
        busy = true;
        Ui.toast(act, dryRun ? "正在演练…" : "正在执行切换…");
        act.executeSwitch(target, dryRun, new MainActivity.JsonCb() {
            @Override
            public void onDone(JSONObject data, String error, int code) {
                busy = false;
                if (act.isFinishing() || act.isDestroyed()) {
                    return;
                }
                if (data != null) {
                    showResultDialog(data, dryRun);
                } else {
                    Ui.toast(act, (dryRun ? "演练" : "切换") + "失败：" + (error == null ? "未知错误" : error));
                }
            }
        });
    }

    private void showResultDialog(JSONObject res, boolean dryRun) {
        boolean ok = res.optBoolean("ok", false);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(act, 20), Ui.dp(act, 16), Ui.dp(act, 20), Ui.dp(act, 8));

        String title = (dryRun ? "演练结果" : "切换结果") + " · " + (ok ? "成功" : "失败");
        box.addView(Ui.text(act, title, 16f, ok ? Ui.GREEN : Ui.WARN, true));
        box.addView(Ui.spacer(act, 0, 6));

        box.addView(Ui.kvRow(act, "目标模式", Ui.modeName(res.optString("target", ""))));
        if (dryRun) {
            box.addView(Ui.kvRow(act, "当前模式", Ui.modeName(res.optString("from_mode", ""))));
        } else {
            box.addView(Ui.kvRow(act, "模式变化", Ui.modeShort(res.optString("from_mode", "")) + " → "
                    + Ui.modeShort(res.optString("to_mode", ""))));
            String bh = res.optString("before_hash", "");
            String ah = res.optString("after_hash", "");
            if (!bh.isEmpty() || !ah.isEmpty()) {
                box.addView(Ui.kvRow(act, "规则哈希", Ui.shortHash(bh) + " → " + Ui.shortHash(ah)));
            }
        }
        String msg = res.optString("message", "");
        if (msg.isEmpty() && !ok) {
            msg = res.optString("error", "");
        }
        if (!msg.isEmpty()) {
            box.addView(Ui.text(act, msg, 12f, ok ? Ui.MUTED : Ui.WARN, false), Ui.lpWithTop(6, act));
        }
        JSONObject helper = res.optJSONObject("helper");
        if (helper != null) {
            String herr = helper.optString("error", "");
            if (!herr.isEmpty()) {
                box.addView(Ui.text(act, "helper 错误：" + herr, 12f, Ui.WARN, false), Ui.lpWithTop(4, act));
            }
            String detail = helper.optString("detail", "");
            if (!detail.isEmpty()) {
                box.addView(Ui.text(act, "helper 详情：" + detail, 11.5f, Ui.MUTED, false), Ui.lpWithTop(4, act));
            }
        }

        JSONArray log = res.optJSONArray("log");
        if (log != null && log.length() > 0) {
            LinearLayout sub = Ui.subCard(act);
            LinearLayout.LayoutParams slp = Ui.lpWithTop(10, act);
            sub.setLayoutParams(slp);
            sub.addView(Ui.text(act, "执行日志", 12f, Ui.MUTED, true));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < log.length(); i++) {
                if (i > 0) {
                    sb.append("\n");
                }
                sb.append(log.optString(i, ""));
            }
            TextView lt = Ui.text(act, sb.toString(), 11.5f, Ui.TEXT, false);
            lt.setLineSpacing(Ui.dp(act, 2), 1.0f);
            sub.addView(lt, Ui.lpWithTop(6, act));
            box.addView(sub);
        }

        ScrollView sv = new ScrollView(act);
        sv.addView(box);
        int maxH = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.62f);
        sv.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));

        AlertDialog d = new AlertDialog.Builder(act)
                .setView(sv)
                .setPositiveButton("知道了", null)
                .create();
        d.show();
        act.styleDialog(d);
    }
}
