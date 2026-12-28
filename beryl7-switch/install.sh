#!/bin/sh
# Beryl 7 uplink switcher: installer / reinstaller (network sources + Wi-Fi relay).
# Safe to re-run after sysupgrade: only adds/overwrites its own files, never
# touches LuCI or existing network/wireless config. No passcode is used.
# Usage: sh /etc/beryl-switch/install.sh   (or from the unpacked package dir)

set -e
SRC_DIR=$(cd "$(dirname "$0")" && pwd)
CFG_DIR=/etc/beryl-switch
WEB_DIR=/www/beryl-switch
CGI_DST=/www/cgi-bin/beryl-switch-api
SWITCH_CFG=/etc/config/beryl_switch

if [ ! -f "$SRC_DIR/cgi/beryl-switch-api" ] || [ ! -f "$SRC_DIR/www/beryl-switch/index.html" ]; then
	echo "ERROR: package files missing under $SRC_DIR" >&2
	exit 1
fi
if [ ! -d /www/cgi-bin ]; then
	echo "ERROR: /www/cgi-bin not found (unexpected uhttpd layout)" >&2
	exit 1
fi

mkdir -p "$CFG_DIR/backup"
chmod 700 "$CFG_DIR" "$CFG_DIR/backup"
# no passcode in this version: remove the file left by older installs (ignored anyway)
rm -f "$CFG_DIR/passcode" 2>/dev/null || true

# --- backup every config we may touch (before any change) ---
TS=$(date +%Y%m%d-%H%M%S)
[ -f /etc/sysupgrade.conf ] && cp /etc/sysupgrade.conf "$CFG_DIR/backup/sysupgrade.conf.$TS"
for f in network wireless firewall; do
	[ -f "/etc/config/$f" ] && cp "/etc/config/$f" "$CFG_DIR/backup/$f.install-$TS"
done
# Baseline wireless config without any relay STA section: used by disconnect as a
# last-resort rollback if RA-5G ever fails to come back. Only created once.
if [ ! -f "$CFG_DIR/backup/wireless.orig" ] && [ -f /etc/config/wireless ]; then
	if grep -q "wwan_sta" /etc/config/wireless 2>/dev/null; then
		tmpd=$(mktemp -d)
		cp /etc/config/wireless "$tmpd/wireless"
		uci -q -c "$tmpd" delete wireless.wwan_sta 2>/dev/null || true
		cp "$tmpd/wireless" "$CFG_DIR/backup/wireless.orig" 2>/dev/null || true
		rm -rf "$tmpd"
	else
		cp /etc/config/wireless "$CFG_DIR/backup/wireless.orig"
	fi
	chmod 600 "$CFG_DIR/backup/wireless.orig" 2>/dev/null || true
fi

# --- dependencies (iwinfo / iw / jsonfilter are required for Wi-Fi relay) ---
need=""
for c in iwinfo iw jsonfilter; do
	command -v "$c" >/dev/null 2>&1 || need="$need $c"
done
if [ -n "$need" ]; then
	if command -v apk >/dev/null 2>&1; then
		echo "installing missing packages:$need"
		# shellcheck disable=SC2086
		apk add $need || echo "WARN: apk add failed for:$need (Wi-Fi relay may be limited)"
	else
		echo "WARN: missing commands:$need"
	fi
fi

# --- page + API ---
mkdir -p "$WEB_DIR"
cp "$SRC_DIR/www/beryl-switch/index.html" "$WEB_DIR/index.html"
chmod 644 "$WEB_DIR/index.html"
cp "$SRC_DIR/cgi/beryl-switch-api" "$CGI_DST"
chmod 755 "$CGI_DST"

# --- /etc/config/beryl_switch (mode / order / remembered upstreams, 0600) ---
if [ ! -f "$SWITCH_CFG" ]; then
	umask 077
	cat > "$SWITCH_CFG" <<'EOF'
config settings 'settings'
	option mode 'auto'
	option order 'wan,usb,wwan'
	option ap_radio_changed '0'
EOF
	chmod 600 "$SWITCH_CFG"
fi
uci -q get beryl_switch.settings >/dev/null 2>&1 || {
	uci -q set beryl_switch.settings=settings
	uci -q set beryl_switch.settings.mode=auto
	uci -q set beryl_switch.settings.order=wan,usb,wwan
	uci -q commit beryl_switch
}

# --- sources.conf (only created once; edit by hand if your interfaces differ) ---
if [ ! -f "$CFG_DIR/sources.conf" ]; then
	: > "$CFG_DIR/sources.conf"
	dev_wan=$(uci -q get network.wan.device 2>/dev/null); [ -z "$dev_wan" ] && dev_wan=$(uci -q get network.wan.ifname 2>/dev/null)
	met_wan=$(uci -q get network.wan.metric 2>/dev/null); [ -z "$met_wan" ] && met_wan=10
	if [ "$(uci -q get network.wan 2>/dev/null)" = "interface" ]; then
		echo "wan|网线 WAN|wan|${dev_wan:-eth0}|$met_wan" >> "$CFG_DIR/sources.conf"
	fi
	if [ "$(uci -q get network.usb 2>/dev/null)" = "interface" ]; then
		dev_usb=$(uci -q get network.usb.device 2>/dev/null); [ -z "$dev_usb" ] && dev_usb=usb0
		met_usb=$(uci -q get network.usb.metric 2>/dev/null); [ -z "$met_usb" ] && met_usb=20
		echo "usb|USB 共享（华为随行 WiFi）|usb|$dev_usb|$met_usb" >> "$CFG_DIR/sources.conf"
	fi
	# Wi-Fi relay is always listed as the third source; it stays offline until an
	# upstream is connected from the page / App (or LuCI).
	if [ "$(uci -q get network.wwan 2>/dev/null)" = "interface" ]; then
		met_w=$(uci -q get network.wwan.metric 2>/dev/null); [ -z "$met_w" ] && met_w=30
		echo "wwan|Wi-Fi 中转|wwan||$met_w" >> "$CFG_DIR/sources.conf"
	else
		echo "wwan|Wi-Fi 中转|wwan||30" >> "$CFG_DIR/sources.conf"
	fi
	chmod 644 "$CFG_DIR/sources.conf"
else
	# migrate old label "Wi-Fi 中继" -> "Wi-Fi 中转"
	sed -i 's/^\(wwan|\)Wi-Fi 中继|/\1Wi-Fi 中转|/' "$CFG_DIR/sources.conf" 2>/dev/null || true
fi

# --- keep our files across sysupgrade ---
touch /etc/sysupgrade.conf
for p in /etc/beryl-switch/ /www/beryl-switch/ /www/cgi-bin/beryl-switch-api /etc/config/beryl_switch; do
	grep -qxF "$p" /etc/sysupgrade.conf || echo "$p" >> /etc/sysupgrade.conf
done

# keep a copy of the installer for post-sysupgrade reinstall
mkdir -p "$CFG_DIR/pkg/cgi" "$CFG_DIR/pkg/www/beryl-switch"
cp "$SRC_DIR/install.sh" "$CFG_DIR/pkg/install.sh"
cp "$SRC_DIR/cgi/beryl-switch-api" "$CFG_DIR/pkg/cgi/beryl-switch-api"
cp "$SRC_DIR/www/beryl-switch/index.html" "$CFG_DIR/pkg/www/beryl-switch/index.html"
chmod 755 "$CFG_DIR/pkg/install.sh"

echo "INSTALL_OK"
echo "page: http://192.168.10.1/beryl-switch/"
echo "api:  http://192.168.10.1/cgi-bin/beryl-switch-api?action=status"
echo "sources:"; cat "$CFG_DIR/sources.conf"
echo "deps: iwinfo=$(command -v iwinfo >/dev/null 2>&1 && echo ok || echo missing) iw=$(command -v iw >/dev/null 2>&1 && echo ok || echo missing) jsonfilter=$(command -v jsonfilter >/dev/null 2>&1 && echo ok || echo missing)"
echo "backup: $CFG_DIR/backup/"
