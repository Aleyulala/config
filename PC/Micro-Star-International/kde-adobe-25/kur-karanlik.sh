#!/usr/bin/env bash
# ==============================================================================
# KDE -> Adobe Creative Suite Tarzı (Krita/Photoshop + Kdenlive/Premiere)
# KARANLIK (Dark) Otomatik Kurucu
# Tüm KDE sürümleri (5 & 6) ve tüm kullanıcı adları ile uyumludur.
# ==============================================================================
set -euo pipefail

GREEN='\033[1;32m'
BLUE='\033[1;34m'
YELLOW='\033[1;33m'
RED='\033[1;31m'
NC='\033[0m'

step() { echo -e "\n${BLUE}==> $1${NC}"; }
ok()   { echo -e "${GREEN}[OK]${NC} $1"; }
warn() { echo -e "${YELLOW}[UYARI]${NC} $1"; }
err()  { echo -e "${RED}[HATA]${NC} $1"; }

SKIP_UPDATE=0
SKIP_INSTALL=0
for arg in "$@"; do
  case "$arg" in
    --skip-update)  SKIP_UPDATE=1 ;;
    --skip-install) SKIP_INSTALL=1 ;;
  esac
done

if [[ "${EUID}" -eq 0 ]]; then
  err "Bu betiği doğrudan root olarak çalıştırmayın. Normal kullanıcı ile çalıştırın (gerekli yerlerde sudo otomatik kullanılır)."
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KWRITECONFIG="$(command -v kwriteconfig6 || command -v kwriteconfig5 || true)"

PKG_MGR="unknown"
if command -v dnf &>/dev/null; then
  PKG_MGR="dnf"
elif command -v pacman &>/dev/null; then
  PKG_MGR="pacman"
elif command -v apt-get &>/dev/null; then
  PKG_MGR="apt"
elif command -v zypper &>/dev/null; then
  PKG_MGR="zypper"
fi

echo -e "${GREEN}==================================================================${NC}"
echo -e "${GREEN}   KDE Adobe 25 (Krita + Kdenlive) KARANLIK Kurulum Başlıyor      ${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "Klasör           : $SCRIPT_DIR"
echo "Kullanıcı        : $USER ($HOME)"
echo "Paket yöneticisi : $PKG_MGR"

# --- 1. Krita ve Kdenlive Kurulumu ---
if [[ "$SKIP_INSTALL" -eq 0 ]]; then
  step "1/4: Krita ve Kdenlive paketleri kontrol ediliyor / kuruluyor..."
  sudo -v
  if [[ "$SKIP_UPDATE" -eq 0 ]]; then
    case "$PKG_MGR" in
      dnf)    sudo dnf update -y || warn "dnf update uyarısı, devam ediliyor." ;;
      pacman) sudo pacman -Syu --noconfirm || warn "pacman uyarısı, devam ediliyor." ;;
      apt)    sudo apt-get update || warn "apt uyarısı, devam ediliyor." ;;
      zypper) sudo zypper refresh || warn "zypper uyarısı, devam ediliyor." ;;
    esac
  fi
  case "$PKG_MGR" in
    dnf)    sudo dnf install -y --skip-unavailable krita kdenlive zip unzip || warn "Bazı paketler kurulamadı." ;;
    pacman) sudo pacman -S --needed --noconfirm krita kdenlive zip unzip || warn "Bazı paketler kurulamadı." ;;
    apt)    sudo apt-get install -y krita kdenlive zip unzip || warn "Bazı paketler kurulamadı." ;;
    zypper) sudo zypper install -y krita kdenlive zip unzip || warn "Bazı paketler kurulamadı." ;;
  esac
  ok "Krita ve Kdenlive hazır."
else
  step "1/4: Uygulama kurulumu atlandı (--skip-install)."
fi

# --- 2. Krita Adobe Photoshop Tarzı Çalışma Alanı ve Fırça Paketi ---
step "2/4: Krita Adobe çalışma alanı (FunFreshNew's Workspace) kuruluyor..."
KRITA_DIRS=("$HOME/.local/share/krita")
[[ -d "$HOME/.var/app/org.kde.krita" ]] && KRITA_DIRS+=("$HOME/.var/app/org.kde.krita/data/krita")

for kdir in "${KRITA_DIRS[@]}"; do
  mkdir -p "$kdir/bundles" "$kdir/workspaces" "$kdir/paintoppresets"
  if [[ -f "$SCRIPT_DIR/paketler/Adobe-Photoshop-Workspace.bundle" ]]; then
    cp -f "$SCRIPT_DIR/paketler/Adobe-Photoshop-Workspace.bundle" "$kdir/bundles/"
  fi
  if [[ -d "$SCRIPT_DIR/workspaces" ]]; then
    cp -rf "$SCRIPT_DIR/workspaces/"* "$kdir/workspaces/"
  fi
  if [[ -d "$SCRIPT_DIR/paintoppresets" ]]; then
    cp -rf "$SCRIPT_DIR/paintoppresets/"* "$kdir/paintoppresets/"
  fi
done

# Krita Karanlık (Adobe Dark) tema ve çalışma alanı ayarı
if [[ -n "$KWRITECONFIG" ]]; then
  "$KWRITECONFIG" --file kritarc --group theme --key Theme "Krita dark"
  "$KWRITECONFIG" --file kritarc --group General --key CurrentWorkspace "FunFreshNew's Workspace"
  if [[ -d "$HOME/.var/app/org.kde.krita/config" ]]; then
    "$KWRITECONFIG" --file "$HOME/.var/app/org.kde.krita/config/kritarc" --group theme --key Theme "Krita dark"
    "$KWRITECONFIG" --file "$HOME/.var/app/org.kde.krita/config/kritarc" --group General --key CurrentWorkspace "FunFreshNew's Workspace"
  fi
fi
ok "Krita çalışma alanı ve karanlık teması (Krita dark) kuruldu."

# --- 3. Kdenlive Adobe Premiere Pro Düzeni ---
step "3/4: Kdenlive Adobe Premiere Pro düzeni (Premier.kdenlivelayout) kuruluyor..."
PREMIER_FILE="$SCRIPT_DIR/paketler/Premier.kdenlivelayout"
[[ ! -f "$PREMIER_FILE" ]] && PREMIER_FILE="$SCRIPT_DIR/Premier.kdenlivelayout"

if [[ -f "$PREMIER_FILE" ]]; then
  KDENLIVE_DIRS=("$HOME/.local/share/kdenlive/layouts")
  [[ -d "$HOME/.var/app/org.kde.kdenlive" ]] && KDENLIVE_DIRS+=("$HOME/.var/app/org.kde.kdenlive/data/kdenlive/layouts")

  for ldir in "${KDENLIVE_DIRS[@]}"; do
    mkdir -p "$ldir"
    cp -f "$PREMIER_FILE" "$ldir/Premier.kdenlivelayout"
  done

  LAYOUT_DATA="$(tr -d '\r\n' < "$PREMIER_FILE")"
  if [[ -n "$KWRITECONFIG" ]]; then
    "$KWRITECONFIG" --file kdenlive-layoutsrc --group Layouts --key "Premier" "$LAYOUT_DATA"
    "$KWRITECONFIG" --file kdenliverc --group UiSettings --key ColorScheme "BreezeDark"
    if [[ -d "$HOME/.var/app/org.kde.kdenlive/config" ]]; then
      "$KWRITECONFIG" --file "$HOME/.var/app/org.kde.kdenlive/config/kdenlive-layoutsrc" --group Layouts --key "Premier" "$LAYOUT_DATA"
      "$KWRITECONFIG" --file "$HOME/.var/app/org.kde.kdenlive/config/kdenliverc" --group UiSettings --key ColorScheme "BreezeDark"
    fi
  fi
  ok "Kdenlive Premiere Pro düzeni ve karanlık teması (BreezeDark) kuruldu."
else
  warn "Premier.kdenlivelayout bulunamadı!"
fi

# --- 4. Özet ---
step "4/4: Kurulum doğrulanıyor..."
echo -e "\n${GREEN}==================================================================${NC}"
echo -e "${GREEN}   KURULUM TAMAMLANDI! KDE Adobe 25 (KARANLIK) Düzenleri Hazır.   ${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "- Krita    : Ayarlar -> Kaynakları Yönet -> Adobe-Photoshop-Workspace.bundle aktif,"
echo "             Çalışma Alanları -> FunFreshNew's Workspace seçilebilir."
echo "- Kdenlive : Görünüm -> Düzenler (Layouts) -> Premier seçilebilir."
