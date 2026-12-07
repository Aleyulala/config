#!/usr/bin/env bash
# ==============================================================================
# Lenovo Legion Go S / Linux -> rEFInd Bootloader BEYAZ (Light) Tema Kurucu
# Tüm Linux dağıtımları ve UEFI sistemleri ile uyumludur.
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

# Legion Go S ve modern yüksek DPI ekranlar için varsayılan 256-96
SIZE_BIG="256"
SIZE_SMALL="96"
FONT_PNG="source-code-pro-extralight-28.png"
CUSTOM_REFIND_DIR=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --size)
      case "${2:-256}" in
        128) SIZE_BIG="128"; SIZE_SMALL="48";  FONT_PNG="source-code-pro-extralight-14.png" ;;
        256) SIZE_BIG="256"; SIZE_SMALL="96";  FONT_PNG="source-code-pro-extralight-28.png" ;;
        384) SIZE_BIG="384"; SIZE_SMALL="144"; FONT_PNG="source-code-pro-extralight-32.png" ;;
        512) SIZE_BIG="512"; SIZE_SMALL="192"; FONT_PNG="source-code-pro-extralight-42.png" ;;
        *) err "Geçersiz --size değeri (128 | 256 | 384 | 512)"; exit 1 ;;
      esac
      shift 2
      ;;
    --refind-dir)
      CUSTOM_REFIND_DIR="${2:-}"
      shift 2
      ;;
    *) shift ;;
  esac
done

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

echo -e "${GREEN}==================================================================${NC}"
echo -e "${GREEN}   rEFInd Bootloader -> BEYAZ (Light) Tema Kurulumu Başlıyor      ${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "İkon boyutu : ${SIZE_BIG}px / ${SIZE_SMALL}px"

step "1/4: Yönetici (sudo) yetkisi doğrulanıyor ve rEFInd kontrol ediliyor..."
sudo -v

# rEFInd EFI dizinini otomatik tespit et
find_refind_dir() {
  if [[ -n "$CUSTOM_REFIND_DIR" && -d "$CUSTOM_REFIND_DIR" ]]; then
    echo "$CUSTOM_REFIND_DIR"
    return 0
  fi
  for candidate in \
    /boot/efi/EFI/refind \
    /boot/EFI/refind \
    /efi/EFI/refind \
    /esp/EFI/refind
  do
    if sudo test -d "$candidate"; then
      echo "$candidate"
      return 0
    fi
  done
  return 1
}

REFIND_DIR="$(find_refind_dir || true)"
if [[ -z "$REFIND_DIR" ]]; then
  warn "rEFInd kurulu görünmüyor, paket yöneticisi ile rEFInd kuruluyor..."
  if command -v dnf &>/dev/null; then
    sudo dnf install -y rEFInd || sudo dnf install -y refind || true
  elif command -v pacman &>/dev/null; then
    sudo pacman -S --needed --noconfirm refind || true
  elif command -v apt-get &>/dev/null; then
    sudo apt-get update && sudo apt-get install -y refind || true
  elif command -v zypper &>/dev/null; then
    sudo zypper install -y refind || true
  fi
  if command -v refind-install &>/dev/null; then
    sudo refind-install --yes || sudo refind-install || true
  fi
  REFIND_DIR="$(find_refind_dir || true)"
fi

if [[ -z "$REFIND_DIR" ]]; then
  err "rEFInd EFI dizini bulunamadı (/boot/efi/EFI/refind vb.)."
  err "Lütfen önce rEFInd kurun veya '--refind-dir /yol' parametresi ile belirtin."
  exit 1
fi
ok "rEFInd dizini bulundu: $REFIND_DIR"

step "2/4: Tema dosyaları kopyalanıyor..."
TARGET_THEME_DIR="$REFIND_DIR/themes/refind-theme-regular"
sudo rm -rf "$REFIND_DIR/regular-theme" "$REFIND_DIR/refind-theme-regular" \
  "$REFIND_DIR/themes/regular-theme" "$TARGET_THEME_DIR"
sudo mkdir -p "$TARGET_THEME_DIR"
sudo cp -rf "$SCRIPT_DIR/icons" "$SCRIPT_DIR/fonts" "$TARGET_THEME_DIR/"
ok "İkonlar ve yazı tipleri kopyalandı."

step "3/4: Beyaz tema yapılandırması (theme.conf) oluşturuluyor..."
sudo tee "$TARGET_THEME_DIR/theme.conf" >/dev/null <<EOF
# rEFInd Theme Regular - Beyaz (Light) Tema
icons_dir themes/refind-theme-regular/icons/${SIZE_BIG}-${SIZE_SMALL}
big_icon_size ${SIZE_BIG}
small_icon_size ${SIZE_SMALL}
banner themes/refind-theme-regular/icons/${SIZE_BIG}-${SIZE_SMALL}/bg.png
selection_big themes/refind-theme-regular/icons/${SIZE_BIG}-${SIZE_SMALL}/selection-big.png
selection_small themes/refind-theme-regular/icons/${SIZE_BIG}-${SIZE_SMALL}/selection-small.png
font themes/refind-theme-regular/fonts/${FONT_PNG}
EOF
ok "theme.conf (Beyaz - ${SIZE_BIG}x${SIZE_SMALL}) oluşturuldu."

step "4/4: refind.conf güncelleniyor..."
if sudo test -f "$REFIND_DIR/refind.conf"; then
  sudo cp -f "$REFIND_DIR/refind.conf" "$REFIND_DIR/refind.conf.bak"
  # Eski tema include satırlarını yorum satırı yap
  sudo sed -i 's/^\s*include\s\+themes\//# (disabled) include themes\//g' "$REFIND_DIR/refind.conf"
fi
echo -e "\n# Load rEFInd theme Regular (Beyaz)\ninclude themes/refind-theme-regular/theme.conf" | sudo tee -a "$REFIND_DIR/refind.conf" >/dev/null
ok "refind.conf güncellendi (yedek: $REFIND_DIR/refind.conf.bak)."

echo -e "\n${GREEN}==================================================================${NC}"
echo -e "${GREEN}   KURULUM TAMAMLANDI! rEFInd BEYAZ Teması Hazır.                 ${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "Not: Tam çözünürlük için UEFI BIOS ayarlarında CSM'nin kapalı olduğundan emin olun."
