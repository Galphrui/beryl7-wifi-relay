package com.ralprong.mmtportal;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 软路由管理页：列出预置 + 自加设备，显示在线状态 / 延迟 / 当前模式；
 * 点击进入对应后台（应用内 WebView），并提供「用浏览器打开」。
 */
class RoutersPage implements TabPage {
    private final MainActivity act;
    private final DeviceStore store;

    private ScrollView scroll;
    private LinearLayout content;
    private LinearLayout listBox;
    private TextView summary;

    private final Map<String, NetProbe.Result> probeCache = new HashMap<String, NetProbe.Result>();
    private final Map<String, String> modeCache = new HashMap<String, String>();
    private boolean probing = false;
    private boolean built = false;

    RoutersPage(MainActivity act) {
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

        summary = Ui.text(act, "", 12f, Ui.MUTED, false);
        content.addView(summary, Ui.lpWithTop(0, act));

        // 工具条：刷新 / 添加 / 恢复预置
        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = Ui.lpMatch();
        blp.topMargin = Ui.dp(act, 10);
        bar.setLayoutParams(blp);

        TextView refresh = Ui.smallButton(act, "刷新", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                probeAll(true);
            }
        });
        bar.addView(refresh, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView add = Ui.smallButton(act, "添加设备", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        alp.leftMargin = Ui.dp(act, 8);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showEditDialog(null);
            }
        });
        bar.addView(add, alp);

        TextView restore = Ui.smallButton(act, "恢复预置", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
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

        listBox = new LinearLayout(act);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox, Ui.lpWithTop(10, act));

        built = true;
        renderList();
        return scroll;
    }

    @Override
    public void onConfig(JSONObject config) {
    }

    @Override
    public void onStatus(JSONObject status) {
        // 门户当前模式可用于标注「NAS 主软路由」的当前模式
        if (status != null) {
            String mode = status.optString("mode", "");
            if (!mode.isEmpty()) {
                modeCache.put("p:nas-main", mode);
                if (built) {
                    renderList();
                }
            }
        }
    }

    @Override
    public void onShown() {
        if (!built) {
            return;
        }
        renderList();
        probeAll(false);
    }

    @Override
    public void onHidden() {
    }

    // ---------------- rendering ----------------

    private void renderList() {
        if (listBox == null) {
            return;
        }
        listBox.removeAllViews();
        List<Device> list = store.all(false);
        int online = 0;
        for (Device d : list) {
            NetProbe.Result r = probeCache.get(d.key);
            if (r != null && r.online()) {
                online++;
            }
        }
        summary.setText(list.size() + " 台设备 · " + online + " 台在线"
                + (store.hasPresetOverrides() ? " · 预置已修改" : ""));

        if (list.isEmpty()) {
            TextView empty = Ui.text(act, "暂无设备，点「添加设备」新增。", 12.5f, Ui.MUTED, false);
            LinearLayout.LayoutParams elp = Ui.lpWithTop(16, act);
            empty.setLayoutParams(elp);
            listBox.addView(empty);
            return;
        }

        for (Device d : list) {
            listBox.addView(buildCard(d), Ui.lpWithTop(10, act));
        }
    }

    private LinearLayout buildCard(final Device d) {
        LinearLayout card = Ui.card(act);

        // 第一行：状态点 + 名称 + 类型徽标
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        NetProbe.Result r = probeCache.get(d.key);
        int dotColor = Ui.DIM;
        String statusText = "未探测";
        if (r != null) {
            switch (r.state) {
                case NetProbe.STATE_ONLINE:
                    dotColor = Ui.GREEN;
                    statusText = r.pingMs >= 0 ? ("在线 · " + r.pingMs + " ms") : "在线";
                    break;
                case NetProbe.STATE_OFFLINE:
                    dotColor = Ui.DANGER;
                    statusText = "离线";
                    break;
                case NetProbe.STATE_UNREACHABLE:
                    dotColor = Ui.WARN;
                    statusText = "未连接（不在同一网段）";
                    break;
                case NetProbe.STATE_SKIPPED:
                    dotColor = Ui.DIM;
                    statusText = "未探测";
                    break;
                default:
                    break;
            }
        } else if (probing) {
            statusText = "探测中…";
        }
        head.addView(Ui.dot(act, dotColor, 8));

        TextView name = Ui.text(act, d.name, 15f, Ui.TEXT, true);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = Ui.dp(act, 8);
        head.addView(name, nlp);
        head.addView(Ui.badge(act, typeLabel(d.type), Ui.ACCENT));
        card.addView(head);

        TextView role = Ui.text(act, d.role, 11.5f, Ui.MUTED, false);
        LinearLayout.LayoutParams rlp = Ui.lpWithTop(4, act);
        card.addView(role, rlp);

        // 地址
        card.addView(Ui.kvRow(act, "地址", d.displayAddress()), Ui.lpWithTop(6, act));
        card.addView(Ui.kvRow(act, "状态", statusText));
        String mode = modeCache.get(d.key);
        if (mode != null && !mode.isEmpty()) {
            card.addView(Ui.kvRow(act, "当前模式", mode));
        } else if (d.isPreset() && "p:maomao-test".equals(d.key)) {
            card.addView(Ui.kvRow(act, "当前模式", "未知（测试机，仅向主软路由供节点）"));
        }
        if (r != null && r.detail != null && !r.detail.isEmpty()
                && r.state == NetProbe.STATE_OFFLINE) {
            card.addView(Ui.kvRow(act, "详情", r.detail));
        }
        if (d.note != null && !d.note.isEmpty()) {
            TextView note = Ui.text(act, d.note, 10.5f, Ui.DIM, false);
            LinearLayout.LayoutParams nlp2 = Ui.lpWithTop(6, act);
            card.addView(note, nlp2);
        }

        // 操作按钮
        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = Ui.lpMatch();
        blp.topMargin = Ui.dp(act, 10);
        btns.setLayoutParams(blp);

        TextView open = Ui.smallButton(act, "打开后台", Ui.BTN_PRIMARY, Ui.BTN_PRIMARY_LINE, Ui.TEXT);
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.openViewer(d.name, d.adminUrl);
            }
        });
        btns.addView(open, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView more = Ui.smallButton(act, "更多", Ui.BTN_NEUTRAL, Ui.LINE, Ui.TEXT);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        mlp.leftMargin = Ui.dp(act, 8);
        more.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMore(d);
            }
        });
        btns.addView(more, mlp);
        card.addView(btns);

        return card;
    }

    private String typeLabel(String type) {
        if (Device.TYPE_ROUTER.equals(type)) {
            return "软路由";
        }
        if (Device.TYPE_BLOG.equals(type)) {
            return "博客";
        }
        return "服务";
    }

    private void showMore(final Device d) {
        List<String> items = new java.util.ArrayList<String>();
        items.add("用浏览器打开");
        items.add("编辑");
        if (d.isPreset()) {
            items.add(d.hidden ? "取消隐藏" : "隐藏");
        } else {
            items.add("删除");
        }
        if ("p:beryl7".equals(d.key)) {
            items.add("网络来源设置");
        }
        new AlertDialog.Builder(act)
                .setTitle(d.name)
                .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String picked = items.get(which);
                        if ("用浏览器打开".equals(picked)) {
                            act.openInBrowser(d.adminUrl);
                        } else if ("编辑".equals(picked)) {
                            showEditDialog(d);
                        } else if ("隐藏".equals(picked) || "取消隐藏".equals(picked)) {
                            d.hidden = !d.hidden;
                            d.modified = true;
                            store.save(d);
                            renderList();
                        } else if ("删除".equals(picked)) {
                            confirmDelete(d);
                        } else if ("网络来源设置".equals(picked)) {
                            act.showBerylNetwork();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmDelete(final Device d) {
        new AlertDialog.Builder(act)
                .setTitle("删除设备")
                .setMessage("确定删除「" + d.name + "」？此操作不可撤销。")
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        store.delete(d.key);
                        renderList();
                        Ui.toast(act, "已删除");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmRestore() {
        new AlertDialog.Builder(act)
                .setTitle("恢复预置")
                .setMessage("将丢弃对预置设备的所有修改（名称 / 地址 / 隐藏状态），自加设备不受影响。")
                .setPositiveButton("恢复", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        store.restorePresets();
                        probeCache.clear();
                        renderList();
                        Ui.toast(act, "已恢复预置");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------------- edit dialog ----------------

    private void showEditDialog(final Device d) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(act, 20);
        box.setPadding(pad, Ui.dp(act, 8), pad, 0);

        final EditText nameIn = input(box, "名称", d == null ? "" : d.name);
        final EditText hostIn = input(box, "地址（IP 或域名）", d == null ? "" : d.host);
        final EditText portIn = input(box, "端口", d == null ? "80" : String.valueOf(d.port));
        final EditText roleIn = input(box, "角色备注", d == null ? "" : d.role);
        final EditText urlIn = input(box, "管理后台 URL（可空，默认用地址）",
                d == null ? "" : d.adminUrl);

        final boolean[] https = {d != null && "https".equals(d.scheme)};
        final android.widget.CheckBox httpsCb = new android.widget.CheckBox(act);
        httpsCb.setText("使用 HTTPS");
        httpsCb.setTextColor(Ui.TEXT);
        httpsCb.setChecked(https[0]);
        httpsCb.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                https[0] = checked;
            }
        });
        box.addView(httpsCb);

        String title = d == null ? "添加设备" : "编辑设备";
        new AlertDialog.Builder(act)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String host = hostIn.getText().toString().trim();
                        if (host.isEmpty()) {
                            Ui.toast(act, "地址不能为空");
                            return;
                        }
                        int port = 80;
                        try {
                            port = Integer.parseInt(portIn.getText().toString().trim());
                        } catch (Exception e) {
                            port = 80;
                        }
                        Device target = d;
                        if (target == null) {
                            target = new Device();
                            target.type = Device.TYPE_ROUTER;
                            target.probe = "http";
                            target.tags = "";
                        }
                        target.name = nameIn.getText().toString().trim();
                        if (target.name.isEmpty()) {
                            target.name = host;
                        }
                        target.host = host;
                        target.port = port;
                        target.scheme = https[0] ? "https" : "http";
                        target.role = roleIn.getText().toString().trim();
                        String url = urlIn.getText().toString().trim();
                        target.adminUrl = url.isEmpty() ? (target.scheme + "://" + host + ":" + port + "/") : url;
                        target.modified = true;
                        store.save(target);
                        probeCache.remove(target.key);
                        renderList();
                        Ui.toast(act, "已保存");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private EditText input(LinearLayout box, String hint, String value) {
        EditText et = new EditText(act);
        et.setHint(hint);
        et.setTextColor(Ui.TEXT);
        et.setHintTextColor(Ui.DIM);
        et.setTextSize(14f);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        if (value != null && !value.isEmpty()) {
            et.setText(value);
        }
        box.addView(et, Ui.lpWithTop(8, act));
        return et;
    }

    // ---------------- probing ----------------

    private void probeAll(final boolean manual) {
        if (probing) {
            return;
        }
        probing = true;
        if (manual) {
            renderList();
        }
        final List<Device> list = store.all(false);
        final String wifiSubnet = act.currentWifiSubnet();
        act.io.execute(new Runnable() {
            @Override
            public void run() {
                for (Device d : list) {
                    NetProbe.Result r = NetProbe.probe(d, wifiSubnet, 2000, 4000);
                    synchronized (probeCache) {
                        probeCache.put(d.key, r);
                    }
                }
                act.main.post(new Runnable() {
                    @Override
                    public void run() {
                        probing = false;
                        if (built) {
                            renderList();
                        }
                    }
                });
            }
        });
    }
}
