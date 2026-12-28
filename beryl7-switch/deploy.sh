#!/bin/sh
# 在电脑上运行：把当前 beryl7-switch 包推到 Beryl 7 并执行 install.sh（会先自动备份配置）。
# 前提：电脑已连 RA-5G（192.168.10.x）或网线接 Beryl 7 的 LAN 口。
# 用法：sh beryl7-switch/deploy.sh        （会提示输入 Beryl 7 root 密码）
# 若已用 ~/beryl7-openwrt/beryl-ssh-up.sh 建好复用连接（/tmp/beryl-ssh.sock），会自动复用，无需再输密码。
set -e
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(dirname "$HERE")
HOST=${BERYL_HOST:-192.168.10.1}
TGZ=/tmp/beryl7-switch-pkg.tgz

tar czf "$TGZ" -C "$ROOT" --exclude 'test' --exclude '.DS_Store' beryl7-switch

SSH_OPTS="-o ConnectTimeout=8 -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null"
if ssh -S /tmp/beryl-ssh.sock -O check "root@$HOST" >/dev/null 2>&1; then
  echo "==> 复用已有 SSH 连接"
  SCP="scp -o ControlPath=/tmp/beryl-ssh.sock"
  SSH="ssh -S /tmp/beryl-ssh.sock root@$HOST"
else
  SCP="scp $SSH_OPTS"
  SSH="ssh $SSH_OPTS root@$HOST"
fi

echo "==> 上传安装包到 $HOST ..."
$SCP "$TGZ" "root@$HOST:/tmp/beryl7-switch-pkg.tgz"

echo "==> 在 Beryl 7 上安装（先备份 /etc/config/network wireless firewall 等）..."
$SSH "cd /tmp && rm -rf beryl7-switch && tar xzf beryl7-switch-pkg.tgz && sh beryl7-switch/install.sh"

echo "==> 验证新接口（应返回 ok:true 且无口令要求）"
curl -s --noproxy '*' -m 8 -X POST -H 'Content-Type: application/json' \
  -d '{"action":"status"}' "http://$HOST/cgi-bin/beryl-switch-api" | head -c 160; echo
echo "完成。回到 App 的「Beryl 7 · 网络来源」页点「刷新状态」。"
