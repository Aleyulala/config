#!/usr/bin/env bash
# ==============================================================================
# GNOME -> Windows 11 Hızlı Tema & Görev Çubuğu Değiştirici (tweaks.sh)
# Tüm GNOME sürümleri ve tüm kullanıcı adları ile uyumludur.
# ==============================================================================
set -euo pipefail

GREEN='\033[1;32m'
BLUE='\033[1;34m'
CYAN='\033[1;36m'
YELLOW='\033[1;33m'
RED='\033[1;31m'
NC='\033[0m'

ok()   { echo -e "${GREEN}[OK]${NC} $1"; }
warn() { echo -e "${YELLOW}[UYARI]${NC} $1"; }
err()  { echo -e "${RED}[HATA]${NC} $1"; }

if [[ "${EUID}" -eq 0 ]]; then
  err "Bu betiği root olarak çalıştırmayın. Normal kullanıcı ile çalıştırın."
  exit 1
fi

apply_theme() {
  local mode="$1"
  mkdir -p "$HOME/.config/gtk-4.0"
  rm -rf "$HOME/.config/gtk-4.0/assets" "$HOME/.config/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk-dark.css"
  if [[ "$mode" == "dark" ]]; then
    if [[ -d "$HOME/.local/share/themes/Fluent-round-Dark/gtk-4.0" ]]; then
      ln -sf "$HOME/.local/share/themes/Fluent-round-Dark/gtk-4.0/assets" "$HOME/.config/gtk-4.0/assets"
      ln -sf "$HOME/.local/share/themes/Fluent-round-Dark/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk.css"
      ln -sf "$HOME/.local/share/themes/Fluent-round-Dark/gtk-4.0/gtk-dark.css" "$HOME/.config/gtk-4.0/gtk-dark.css"
    fi
    gsettings set org.gnome.desktop.interface color-scheme 'prefer-dark' 2>/dev/null || true
    gsettings set org.gnome.desktop.interface gtk-theme 'Fluent-round-Dark' 2>/dev/null || true
    gsettings set org.gnome.desktop.interface icon-theme 'Win11-dark' 2>/dev/null || true
    dconf write /org/gnome/shell/extensions/user-theme/name "'Fluent-round-Dark'" 2>/dev/null || true
    ok "Windows 11 Karanlık Tema (Fluent-round-Dark + Win11-dark) uygulandı!"
  else
    if [[ -d "$HOME/.local/share/themes/Fluent-round-Light/gtk-4.0" ]]; then
      ln -sf "$HOME/.local/share/themes/Fluent-round-Light/gtk-4.0/assets" "$HOME/.config/gtk-4.0/assets"
      ln -sf "$HOME/.local/share/themes/Fluent-round-Light/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk.css"
      ln -sf "$HOME/.local/share/themes/Fluent-round-Light/gtk-4.0/gtk-dark.css" "$HOME/.config/gtk-4.0/gtk-dark.css"
    fi
    gsettings set org.gnome.desktop.interface color-scheme 'default' 2>/dev/null || true
    gsettings set org.gnome.desktop.interface gtk-theme 'Fluent-round-Light' 2>/dev/null || true
    gsettings set org.gnome.desktop.interface icon-theme 'Win11' 2>/dev/null || true
    dconf write /org/gnome/shell/extensions/user-theme/name "'Fluent-round-Light'" 2>/dev/null || true
    ok "Windows 11 Beyaz Tema (Fluent-round-Light + Win11) uygulandı!"
  fi
}

apply_taskbar() {
  local pos="$1"
  if [[ "$pos" == "center" ]]; then
    dconf write /org/gnome/shell/extensions/arcmenu/position-in-panel "'Center'" 2>/dev/null || true
    dconf write /org/gnome/shell/extensions/arcmenu/menu-layout "'Eleven'" 2>/dev/null || true
    ok "Görev çubuğu Windows 11 tarzı ortalanmış düzene alındı!"
  else
    dconf write /org/gnome/shell/extensions/arcmenu/position-in-panel "'Left'" 2>/dev/null || true
    dconf write /org/gnome/shell/extensions/arcmenu/menu-layout "'Windows'" 2>/dev/null || true
    ok "Görev çubuğu Windows 10 tarzı sola hizalı düzene alındı!"
  fi
}

toggle_conky() {
  if pgrep -x conky &>/dev/null; then
    killall conky 2>/dev/null || true
    ok "Conky durduruldu."
  elif [[ -f "$HOME/.config/conky/athubane/start.sh" ]]; then
    nohup bash "$HOME/.config/conky/athubane/start.sh" >/dev/null 2>&1 &
    ok "Conky (Athubane) başlatıldı."
  else
    warn "Conky yapılandırması bulunamadı."
  fi
}

if [[ $# -gt 0 ]]; then
  for arg in "$@"; do
    case "$arg" in
      --light)  apply_theme light ;;
      --dark)   apply_theme dark ;;
      --center) apply_taskbar center ;;
      --left)   apply_taskbar left ;;
      *) err "Bilinmeyen parametre: $arg (Kullanım: --light | --dark | --center | --left)"; exit 1 ;;
    esac
  done
  exit 0
fi

while true; do
  echo ""
  echo -e "${GREEN}==================================================================${NC}"
  echo -e "${GREEN}   GNOME -> Windows 11 Tema & Düzen Ayarları (tweaks.sh)          ${NC}"
  echo -e "${GREEN}==================================================================${NC}"
  echo -e "  ${BLUE}1.${NC} Beyaz Temaya Geç (Fluent-round-Light + Win11)"
  echo -e "  ${BLUE}2.${NC} Karanlık Temaya Geç (Fluent-round-Dark + Win11-dark)"
  echo -e "  ${CYAN}3.${NC} Görev Çubuğu Ortalanmış (Windows 11 Tarzı)"
  echo -e "  ${CYAN}4.${NC} Görev Çubuğu Sola Hizalı (Windows 10 Tarzı)"
  echo -e "  ${YELLOW}5.${NC} Conky Widget'ını Başlat / Durdur"
  echo -e "  ${RED}0.${NC} Çıkış"
  echo ""
  read -r -p "Seçiminiz [0-5]: " choice
  case "$choice" in
    1) apply_theme light ;;
    2) apply_theme dark ;;
    3) apply_taskbar center ;;
    4) apply_taskbar left ;;
    5) toggle_conky ;;
    0) echo "Çıkılıyor..."; exit 0 ;;
    *) warn "Geçersiz seçim, 0-5 arası bir rakam girin." ;;
  esac
done
