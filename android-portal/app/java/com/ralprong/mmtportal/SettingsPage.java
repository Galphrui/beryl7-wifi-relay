package com.ralprong.mmtportal;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * 设置：服务器地址与登录、WiFi 绑定与信息、子路由器地址（PUT /api/settings）、关于。
 */
class SettingsPage implements TabPage {
    private final MainActivity act;

    private ScrollView scroll;
    private LinearLayout content;
    private EditText serverInput;
    private EditText subInput;
    private TextView subMsg;
    private LinearLayout wifiBox;
    private CheckBox wifiBindCheck;
    private TextView grantBtn;
    private TextView userValue;

    SettingsPage(MainActivity act) {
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

        content.addView(Ui.text(act, "设置", 17f, Ui.TEXT, true));

        // ---------------- 服务器与登录 ----------------
        LinearLayout serverCard = Ui.card(act);
        serverCard.setLayoutParams(Ui.lpWithTop(10, act));
        serverCard.addView(Ui.text(act, "服务器与登录", 14f, Ui.TEXT, true));
        serverCard.addView(Ui.text(act, "平台地址（统一管理台 / 门户）", 12f, Ui.MUTED, false), Ui.lpWithTop(8, act));
        serverInput = makeInput(act.baseUrl, "http://192.168.50.176:18080", false);
        serverCard.addView(serverInput);
        TextView saveServer = Ui.button(act, "保存并重新连接", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        saveServer.setLayoutParams(Ui.lpWithTop(8, act));
        saveServer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideIme(serverInput);
                String u = PortalClient.normalizeUrl(serverInput.getText().toString());
                if (!PortalClient.isValidServerUrl(u)) {
                    Ui.toast(act, "地址格式不正确，例如 http://192.168.50.176:18080");
                    return;
                }
                act.changeServer(u);
            }
        });
        serverCard.addView(saveServer);

        LinearLayout userRow = new LinearLayout(act);
        userRow.setOrientation(LinearLayout.HORIZONTAL);
        userRow.setGravity(Gravity.CENTER_VERTICAL);
        userRow.setPadding(0, Ui.dp(act, 8), 0, 0);
        userRow.addView(Ui.text(act, "当前登录用户", 12.5f, Ui.MUTED, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        userValue = Ui.text(act, act.meUser.isEmpty() ? "-" : act.meUser, 12.5f, Ui.TEXT, false);
        userRow.addView(userValue);
        serverCard.addView(userRow);

        TextView logout = Ui.button(act, "退出登录", Ui.BTN_DANGER, Ui.BTN_DANGER_LINE, Ui.TEXT);
        logout.setLayoutParams(Ui.lpWithTop(10, act));
        logout.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(act)
                        .setTitle("退出登录")
                        .setMessage("退出后将清除本机保存的门户会话，需要重新输入密码登录。")
                        .setPositiveButton("退出", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                act.doLogout();
                            }
                        })
                        .setNegativeButton("取消", null)
                        .show();
            }
        });
        serverCard.addView(logout);
        content.addView(serverCard);

        // ---------------- WiFi ----------------
        LinearLayout wifiCard = Ui.card(act);
        wifiCard.setLayoutParams(Ui.lpWithTop(12, act));
        wifiCard.addView(Ui.text(act, "WiFi 与网络", 14f, Ui.TEXT, true));
        wifiBox = new LinearLayout(act);
        wifiBox.setOrientation(LinearLayout.VERTICAL);
        wifiCard.addView(wifiBox, Ui.lpWithTop(4, act));

        wifiBindCheck = new CheckBox(act);
        wifiBindCheck.setText("强制通过 WiFi 访问（推荐）");
        wifiBindCheck.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        wifiBindCheck.setTextColor(Ui.TEXT);
        wifiBindCheck.setChecked(act.prefs.isWifiBind());
        wifiBindCheck.setButtonTintList(ColorStateList.valueOf(Ui.ACCENT));
        wifiBindCheck.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                act.prefs.setWifiBind(isChecked);
                if (act.wifi != null) {
                    act.wifi.setBindEnabled(isChecked);
                }
                refreshWifi();
            }
        });
        wifiCard.addView(wifiBindCheck, Ui.lpWithTop(6, act));

        grantBtn = Ui.button(act, "授权读取 WiFi 名称", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        grantBtn.setLayoutParams(Ui.lpWithTop(8, act));
        grantBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.requestSsidPermission();
            }
        });
        wifiCard.addView(grantBtn);

        LinearLayout wifiBtns = new LinearLayout(act);
        wifiBtns.setOrientation(LinearLayout.HORIZONTAL);
        wifiBtns.setLayoutParams(Ui.lpWithTop(8, act));

        TextView openWifi = Ui.button(act, "系统 WiFi 设置", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l1.rightMargin = Ui.dp(act, 4);
        openWifi.setLayoutParams(l1);
        openWifi.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.openWifiSettings();
            }
        });
        wifiBtns.addView(openWifi);

        TextView recheck = Ui.button(act, "刷新 WiFi 信息", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l2.leftMargin = Ui.dp(act, 4);
        recheck.setLayoutParams(l2);
        recheck.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (act.wifi != null) {
                    act.wifi.refresh();
                }
                refreshWifi();
            }
        });
        wifiBtns.addView(recheck);
        wifiCard.addView(wifiBtns);
        content.addView(wifiCard);

        // ---------------- 子路由地址 ----------------
        LinearLayout subCard = Ui.card(act);
        subCard.setLayoutParams(Ui.lpWithTop(12, act));
        subCard.addView(Ui.text(act, "子路由器地址", 14f, Ui.TEXT, true));
        subCard.addView(Ui.text(act, "门户仅允许修改子路由器地址（PUT /api/settings）；留空保存可恢复默认 http://192.168.5.1/。",
                12f, Ui.MUTED, false), Ui.lpWithTop(6, act));
        subInput = makeInput("", "http://192.168.5.1/", false);
        subInput.setLayoutParams(Ui.lpWithTop(8, act));
        subCard.addView(subInput);
        subMsg = Ui.text(act, "", 12f, Ui.MUTED, false);
        subMsg.setVisibility(View.GONE);
        subCard.addView(subMsg, Ui.lpWithTop(6, act));
        TextView saveSub = Ui.button(act, "保存子路由地址", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        saveSub.setLayoutParams(Ui.lpWithTop(8, act));
        saveSub.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideIme(subInput);
                String raw = subInput.getText().toString().trim();
                String u = raw.isEmpty() ? "" : PortalClient.normalizeUrl(raw);
                if (!u.isEmpty() && !PortalClient.isValidServerUrl(u)) {
                    subMsg.setVisibility(View.VISIBLE);
                    subMsg.setTextColor(Ui.WARN);
                    subMsg.setText("地址格式不正确，请输入以 http:// 或 https:// 开头的有效地址");
                    return;
                }
                subMsg.setVisibility(View.VISIBLE);
                subMsg.setTextColor(Ui.MUTED);
                subMsg.setText("正在保存…");
                act.saveSubRouterUrl(u, new MainActivity.ResCb() {
                    @Override
                    public void onDone(boolean ok, String message) {
                        if (act.isFinishing() || act.isDestroyed() || subMsg == null) {
                            return;
                        }
                        subMsg.setVisibility(View.VISIBLE);
                        subMsg.setTextColor(ok ? Ui.GREEN : Ui.WARN);
                        subMsg.setText((ok ? "✓ " : "✗ ") + message);
                    }
                });
            }
        });
        subCard.addView(saveSub);
        content.addView(subCard);

        // ---------------- 关于 ----------------
        LinearLayout aboutCard = Ui.card(act);
        aboutCard.setLayoutParams(Ui.lpWithTop(12, act));
        aboutCard.addView(Ui.text(act, "关于", 14f, Ui.TEXT, true));
        String about = "统一管理台 Android 客户端 v" + MainActivity.APP_VERSION + "（原生界面）\n\n"
                + "• 原生页面：首页（快捷启动 + 服务入口）、运行状态、模式切换、节点监控、设置。\n"
                + "• 第三方页面（LuCI、猫猫云官方插件、noVNC、GT远程开机、子路由器、博客、控制台等）在应用内以原生工具栏 + WebView 打开，不跳转外部浏览器。\n"
                + "• 节点监控直连软路由 Mihomo API（http://192.168.50.2:9090），实时显示链路、延迟、速率与连接。\n"
                + "• 已连接 WiFi 时可强制本应用流量走 WiFi，即使该 WiFi 没有外网也能访问局域网。\n"
                + "• 密码、会话 Cookie 与缓存仅保存在本机应用私有存储。";
        TextView aboutTv = Ui.text(act, about, 12f, Ui.MUTED, false);
        aboutTv.setLineSpacing(Ui.dp(act, 3), 1.0f);
        aboutCard.addView(aboutTv, Ui.lpWithTop(6, act));
        content.addView(aboutCard);

        content.addView(Ui.spacer(act, 0, 10));
        refreshWifi();
        onConfig(act.config);
        return scroll;
    }

    private EditText makeInput(String value, String hint, boolean password) {
        EditText et = new EditText(act);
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

    private void hideIme(View v) {
        try {
            InputMethodManager imm = (InputMethodManager) act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null && v != null) {
                imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onConfig(JSONObject config) {
        if (subInput != null) {
            String cur = "";
            if (config != null) {
                JSONObject s = config.optJSONObject("settings");
                if (s != null) {
                    cur = s.optString("sub_router_url", "");
                }
            }
            if (!subInput.hasFocus() && !cur.equals(subInput.getText().toString())) {
                subInput.setText(cur);
            }
        }
        if (userValue != null) {
            userValue.setText(act.meUser.isEmpty() ? "-" : act.meUser);
        }
        if (serverInput != null && !serverInput.hasFocus()) {
            serverInput.setText(act.baseUrl);
        }
    }

    @Override
    public void onStatus(JSONObject status) {
    }

    @Override
    public void onShown() {
        refreshWifi();
        if (act.wifi != null) {
            act.wifi.refresh();
            refreshWifi();
        }
    }

    @Override
    public void onHidden() {
        hideIme(subInput);
        hideIme(serverInput);
    }

    void refreshWifi() {
        if (wifiBox == null || act.wifi == null) {
            return;
        }
        act.wifi.refresh();
        wifiBox.removeAllViews();
        String ssidVal;
        if (!act.wifi.isWifiConnected()) {
            ssidVal = "-";
        } else if (!act.wifi.getSsid().isEmpty()) {
            ssidVal = act.wifi.getSsid();
        } else if (!act.wifi.hasSsidPermission()) {
            ssidVal = "未授权读取";
        } else {
            ssidVal = "未知（请确认系统定位已开启）";
        }
        wifiBox.addView(Ui.kvRow(act, "WiFi 状态", act.wifi.isWifiConnected() ? "已连接" : "未连接"));
        wifiBox.addView(Ui.kvRow(act, "WiFi 名称", ssidVal));
        wifiBox.addView(Ui.kvRow(act, "本机 IP", act.wifi.getIp().isEmpty() ? "-" : act.wifi.getIp()));
        wifiBox.addView(Ui.kvRow(act, "信号强度", act.wifi.getRssi() > -127 ? act.wifi.getRssi() + " dBm" : "-"));
        wifiBox.addView(Ui.kvRow(act, "WiFi 强制绑定", act.wifi.isBound() ? "已绑定（应用流量走 WiFi）"
                : (act.prefs.isWifiBind() ? "等待 WiFi 连接" : "已关闭")));
        wifiBox.addView(Ui.kvRow(act, "平台地址", act.baseUrl));
        if (grantBtn != null) {
            boolean show = act.wifi.isWifiConnected() && !act.wifi.hasSsidPermission();
            grantBtn.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        if (wifiBindCheck != null) {
            wifiBindCheck.setChecked(act.prefs.isWifiBind());
        }
    }
}
