#!/usr/bin/env bash
# ==============================================================================
# KDE Plasma 6 -> Deepin 25 Hızlı Layout & Tema Değiştirici (tweaks.sh)
# Tüm KDE Plasma 6 sürümleri ve tüm kullanıcı adları ile uyumludur.
# ==============================================================================
set -euo pipefail

GREEN='\033[1;32m'
BLUE='\033[1;34m'
YELLOW='\033[1;33m'
CYAN='\033[1;36m'
RED='\033[1;31m'
NC='\033[0m'

ok()   { echo -e "${GREEN}[OK]${NC} $1"; }
warn() { echo -e "${YELLOW}[UYARI]${NC} $1"; }
err()  { echo -e "${RED}[HATA]${NC} $1"; }

if [[ "${EUID}" -eq 0 ]]; then
  err "Bu betiği root olarak çalıştırmayın. Normal kullanıcı ile çalıştırın."
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

ZIP_DIR=""
for candidate in \
  "$SCRIPT_DIR/paketler" \
  "$SCRIPT_DIR" \
  "$HOME/İndirilenler" \
  "$HOME/Downloads"
do
  if [[ -f "$candidate/plasma6hex-plasma-config-1pllwx.zip" ]]; then
    ZIP_DIR="$candidate"
    break
  fi
done

if [[ -z "$ZIP_DIR" ]]; then
  err "plasma6hex-plasma-config-*.zip paketleri bulunamadı!"
  exit 1
fi

KWRITECONFIG="$(command -v kwriteconfig6 || command -v kwriteconfig5 || true)"
KQUITAPP="$(command -v kquitapp6 || command -v kquitapp5 || true)"
KSTART="$(command -v kstart || command -v kstart6 || command -v kstart5 || true)"
QDBUS_BIN="$(command -v qdbus-qt6 || command -v qdbus6 || command -v qdbus || true)"

AURORAE_LIB="org.kde.kwin.aurorae"
if [[ -n "$(find /usr/lib64 /usr/lib -name 'org.kde.kwin.aurorae.v2.so' -print -quit 2>/dev/null || true)" ]]; then
  AURORAE_LIB="org.kde.kwin.aurorae.v2"
fi

TMP_WORK="$(mktemp -d)"
trap 'rm -rf "$TMP_WORK"' EXIT

restart_plasma_with_appletsrc() {
  local src_applets="$1"
  local src_shellrc="$2"
  if pgrep -x plasmashell &>/dev/null; then
    if [[ -n "$KQUITAPP" ]]; then
      "$KQUITAPP" plasmashell 2>/dev/null || killall plasmashell 2>/dev/null || true
    else
      killall plasmashell 2>/dev/null || true
    fi
    sleep 2
  fi
  [[ -f "$src_applets" ]] && cp -f "$src_applets" "$HOME/.config/plasma-org.kde.plasma.desktop-appletsrc"
  [[ -f "$src_shellrc" ]] && cp -f "$src_shellrc" "$HOME/.config/plasmashellrc"
  if [[ -n "$KSTART" ]]; then
    nohup "$KSTART" plasmashell >/dev/null 2>&1 &
  else
    nohup plasmashell >/dev/null 2>&1 &
  fi
  sleep 2
  [[ -n "$QDBUS_BIN" ]] && "$QDBUS_BIN" org.kde.KWin /KWin reconfigure 2>/dev/null || true
}

apply_layout() {
  local mode="$1"
  local zip_file=""
  case "$mode" in
    1|2) zip_file="$ZIP_DIR/plasma6hex-plasma-config-1pllwx.zip" ;;
    3)   zip_file="$ZIP_DIR/plasma6hex-plasma-config-3plcx.zip" ;;
    *)   err "Geçersiz layout: $mode"; return 1 ;;
  esac

  rm -rf "$TMP_WORK/layout"
  mkdir -p "$TMP_WORK/layout"
  unzip -oq "$zip_file" ".config/plasma-org.kde.plasma.desktop-appletsrc" ".config/plasmashellrc" -d "$TMP_WORK/layout"

  if [[ "$mode" == "1" ]]; then
    sed -i 's/^AppletOrder=245;249;212;213;221;211;247;244;248;191;210;261$/AppletOrder=212;213;221;211;247;245;244;248;191;210;261/' \
      "$TMP_WORK/layout/.config/plasma-org.kde.plasma.desktop-appletsrc"
    ok "Layout 01 (Tek Panel, Ortalanmış Başlatıcı - Wayland & X11) uygulanıyor..."
  elif [[ "$mode" == "2" ]]; then
    ok "Layout 02 (Tek Panel, Sol Başlatıcı - Wayland & X11) uygulanıyor..."
  else
    ok "Layout 03 (3 Parçalı Yüzen Panel) uygulanıyor..."
  fi

  restart_plasma_with_appletsrc \
    "$TMP_WORK/layout/.config/plasma-org.kde.plasma.desktop-appletsrc" \
    "$TMP_WORK/layout/.config/plasmashellrc"
  ok "Panel düzeni başarıyla güncellendi!"
}

apply_theme() {
  local mode="$1"
  if [[ "$mode" == "dark" ]]; then
    mkdir -p "$HOME/.config/Kvantum" "$HOME/.config/gtk-3.0" "$HOME/.config/gtk-4.0"
    cat > "$HOME/.config/Kvantum/kvantum.kvconfig" <<'EOF'
[General]
theme=ColloidDark
EOF
    [[ -f "$HOME/.gtkrc-2.0" ]] && sed -i 's/Colloid-Light/Colloid-Dark/g' "$HOME/.gtkrc-2.0"
    [[ -f "$HOME/.config/xsettingsd/xsettingsd.conf" ]] && sed -i 's/Colloid-Light/Colloid-Dark/g' "$HOME/.config/xsettingsd/xsettingsd.conf"
    for gtkdir in "$HOME/.config/gtk-3.0" "$HOME/.config/gtk-4.0"; do
      if [[ -f "$gtkdir/settings.ini" ]]; then
        sed -i \
          -e 's/^gtk-application-prefer-dark-theme=.*/gtk-application-prefer-dark-theme=true/' \
          -e 's/^gtk-theme-name=.*/gtk-theme-name=Colloid-Dark/' \
          -e 's/^gtk-icon-theme-name=.*/gtk-icon-theme-name=Colloid-Dark/' \
          "$gtkdir/settings.ini"
      fi
    done
    rm -rf "$HOME/.config/gtk-4.0/assets" "$HOME/.config/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk-dark.css"
    ln -sf "$HOME/.themes/Colloid-Dark/gtk-4.0/assets" "$HOME/.config/gtk-4.0/assets"
    ln -sf "$HOME/.themes/Colloid-Dark/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk.css"
    ln -sf "$HOME/.themes/Colloid-Dark/gtk-4.0/gtk-dark.css" "$HOME/.config/gtk-4.0/gtk-dark.css"

    dconf write /org/gnome/desktop/interface/color-scheme "'prefer-dark'" 2>/dev/null || true
    dconf write /org/gnome/desktop/interface/gtk-theme "'Colloid-Dark'" 2>/dev/null || true
    dconf write /org/gnome/desktop/interface/icon-theme "'Colloid-Dark'" 2>/dev/null || true

    if [[ -n "$KWRITECONFIG" ]]; then
      "$KWRITECONFIG" --file kdeglobals --group KDE --key LookAndFeelPackage "com.github.vinceliuice.Colloid-dark"
      "$KWRITECONFIG" --file kdeglobals --group KDE --key widgetStyle "kvantum-dark"
      "$KWRITECONFIG" --file kdeglobals --group Icons --key Theme "Colloid-Dark"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key library "$AURORAE_LIB"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key theme "__aurorae__svg__Colloid-dark-round"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key ButtonsOnLeft ""
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key ButtonsOnRight "IAX"
      "$KWRITECONFIG" --file kscreenlockerrc --group Greeter --group Wallpaper --group org.kde.image --group General --key Image "/usr/share/wallpapers/Colloid-dark/"
      "$KWRITECONFIG" --file kscreenlockerrc --group Greeter --group Wallpaper --group org.kde.image --group General --key PreviewImage "/usr/share/wallpapers/Colloid-dark/"
    fi
    plasma-apply-colorscheme ColloidDark 2>/dev/null || true
    plasma-apply-desktoptheme Colloid-dark 2>/dev/null || true
    if command -v plasma-apply-wallpaperimage &>/dev/null && [[ -f /usr/share/wallpapers/Colloid-dark/contents/images/3840x2160.png ]]; then
      plasma-apply-wallpaperimage /usr/share/wallpapers/Colloid-dark/contents/images/3840x2160.png 2>/dev/null || true
    fi
    [[ -n "$QDBUS_BIN" ]] && "$QDBUS_BIN" org.kde.KWin /KWin reconfigure 2>/dev/null || true
    ok "Karanlık Tema (ColloidDark) uygulandı!"
  else
    mkdir -p "$HOME/.config/Kvantum" "$HOME/.config/gtk-3.0" "$HOME/.config/gtk-4.0"
    cat > "$HOME/.config/Kvantum/kvantum.kvconfig" <<'EOF'
[General]
theme=Colloid
EOF
    [[ -f "$HOME/.gtkrc-2.0" ]] && sed -i 's/Colloid-Dark/Colloid-Light/g' "$HOME/.gtkrc-2.0"
    [[ -f "$HOME/.config/xsettingsd/xsettingsd.conf" ]] && sed -i 's/Colloid-Dark/Colloid-Light/g' "$HOME/.config/xsettingsd/xsettingsd.conf"
    for gtkdir in "$HOME/.config/gtk-3.0" "$HOME/.config/gtk-4.0"; do
      if [[ -f "$gtkdir/settings.ini" ]]; then
        sed -i \
          -e 's/^gtk-application-prefer-dark-theme=.*/gtk-application-prefer-dark-theme=false/' \
          -e 's/^gtk-theme-name=.*/gtk-theme-name=Colloid-Light/' \
          -e 's/^gtk-icon-theme-name=.*/gtk-icon-theme-name=Colloid-Light/' \
          "$gtkdir/settings.ini"
      fi
    done
    rm -rf "$HOME/.config/gtk-4.0/assets" "$HOME/.config/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk-dark.css"
    ln -sf "$HOME/.themes/Colloid-Light/gtk-4.0/assets" "$HOME/.config/gtk-4.0/assets"
    ln -sf "$HOME/.themes/Colloid-Light/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk.css"
    ln -sf "$HOME/.themes/Colloid-Light/gtk-4.0/gtk-dark.css" "$HOME/.config/gtk-4.0/gtk-dark.css"

    dconf write /org/gnome/desktop/interface/color-scheme "'default'" 2>/dev/null || true
    dconf write /org/gnome/desktop/interface/gtk-theme "'Colloid-Light'" 2>/dev/null || true
    dconf write /org/gnome/desktop/interface/icon-theme "'Colloid-Light'" 2>/dev/null || true

    if [[ -n "$KWRITECONFIG" ]]; then
      "$KWRITECONFIG" --file kdeglobals --group KDE --key LookAndFeelPackage "com.github.vinceliuice.Colloid-light"
      "$KWRITECONFIG" --file kdeglobals --group KDE --key widgetStyle "kvantum"
      "$KWRITECONFIG" --file kdeglobals --group Icons --key Theme "Colloid-Light"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key library "$AURORAE_LIB"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key theme "__aurorae__svg__Colloid-light-round"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key ButtonsOnLeft ""
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key ButtonsOnRight "IAX"
      "$KWRITECONFIG" --file kscreenlockerrc --group Greeter --group Wallpaper --group org.kde.image --group General --key Image "/usr/share/wallpapers/hexabee/"
      "$KWRITECONFIG" --file kscreenlockerrc --group Greeter --group Wallpaper --group org.kde.image --group General --key PreviewImage "/usr/share/wallpapers/hexabee/"
    fi
    plasma-apply-colorscheme ColloidLight 2>/dev/null || true
    plasma-apply-desktoptheme Colloid-light 2>/dev/null || true
    if command -v plasma-apply-wallpaperimage &>/dev/null && [[ -f /usr/share/wallpapers/hexabee/contents/images/3840x2160.png ]]; then
      plasma-apply-wallpaperimage /usr/share/wallpapers/hexabee/contents/images/3840x2160.png 2>/dev/null || true
    fi
    [[ -n "$QDBUS_BIN" ]] && "$QDBUS_BIN" org.kde.KWin /KWin reconfigure 2>/dev/null || true
    ok "Beyaz Tema (ColloidLight) uygulandı!"
  fi
}

# Komut satırı argümanları ile doğrudan çalıştırma desteği
if [[ $# -gt 0 ]]; then
  for arg in "$@"; do
    case "$arg" in
      --layout-1) apply_layout 1 ;;
      --layout-2) apply_layout 2 ;;
      --layout-3) apply_layout 3 ;;
      --dark)     apply_theme dark ;;
      --light)    apply_theme light ;;
      *) err "Bilinmeyen parametre: $arg (Kullanım: --layout-1 | --layout-2 | --layout-3 | --dark | --light)"; exit 1 ;;
    esac
  done
  exit 0
fi

# Etkileşimli menü (videodaki ./tweaks.sh menüsü)
while true; do
  echo ""
  echo -e "${GREEN}==================================================================${NC}"
  echo -e "${GREEN}   KDE Plasma 6 -> Deepin 25 Layout & Tema Ayarları (tweaks.sh)   ${NC}"
  echo -e "${GREEN}==================================================================${NC}"
  echo -e "${YELLOW}Lütfen bir seçenek belirleyin:${NC}"
  echo ""
  echo -e "  ${CYAN}1.${NC} Layout 01 [Tek Panel, Ortalanmış Başlatıcı - Wayland & X11]"
  echo -e "  ${CYAN}2.${NC} Layout 02 [Tek Panel, Sol Başlatıcı        - Wayland & X11]"
  echo -e "  ${CYAN}3.${NC} Layout 03 [3 Parçalı Yüzen Panel           - X11 / Deepin]"
  echo -e "  ${BLUE}4.${NC} Karanlık Temaya Geç (Dark Theme)"
  echo -e "  ${BLUE}5.${NC} Beyaz Temaya Geç (Light Theme)"
  echo -e "  ${RED}0.${NC} Çıkış"
  echo ""
  read -r -p "Seçiminiz [0-5]: " choice
  case "$choice" in
    1) apply_layout 1 ;;
    2) apply_layout 2 ;;
    3) apply_layout 3 ;;
    4) apply_theme dark ;;
    5) apply_theme light ;;
    0) echo "Çıkılıyor..."; exit 0 ;;
    *) warn "Geçersiz seçim, 0-5 arası bir rakam girin." ;;
  esac
done
