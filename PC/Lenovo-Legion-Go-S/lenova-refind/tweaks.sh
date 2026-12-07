#!/usr/bin/env bash
# ==============================================================================
# rEFInd Hızlı Tema & İkon Boyutu Değiştirici (tweaks.sh)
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

sudo -v

REFIND_DIR=""
for candidate in /boot/efi/EFI/refind /boot/EFI/refind /efi/EFI/refind /esp/EFI/refind; do
  if sudo test -d "$candidate/themes/refind-theme-regular"; then
    REFIND_DIR="$candidate"
    break
  fi
done

if [[ -z "$REFIND_DIR" ]]; then
  err "rEFInd teması bulunamadı. Önce ./kur.sh veya ./kur-karanlik.sh çalıştırın."
  exit 1
fi

THEME_CONF="$REFIND_DIR/themes/refind-theme-regular/theme.conf"

write_conf() {
  local mode="$1" big="$2" small="$3" font="$4"
  local suffix=""
  [[ "$mode" == "dark" ]] && suffix="_dark"
  sudo tee "$THEME_CONF" >/dev/null <<EOF
# rEFInd Theme Regular (${mode} - ${big}x${small})
icons_dir themes/refind-theme-regular/icons/${big}-${small}
big_icon_size ${big}
small_icon_size ${small}
banner themes/refind-theme-regular/icons/${big}-${small}/bg${suffix}.png
selection_big themes/refind-theme-regular/icons/${big}-${small}/selection${suffix}-big.png
selection_small themes/refind-theme-regular/icons/${big}-${small}/selection${suffix}-small.png
font themes/refind-theme-regular/fonts/${font}
EOF
  ok "rEFInd teması güncellendi: $mode (${big}x${small})"
}

while true; do
  echo ""
  echo -e "${GREEN}==================================================================${NC}"
  echo -e "${GREEN}   rEFInd Tema & İkon Boyutu Ayarları (tweaks.sh)                 ${NC}"
  echo -e "${GREEN}==================================================================${NC}"
  echo -e "  ${BLUE}1.${NC} Beyaz Tema - Küçük (128x48)"
  echo -e "  ${BLUE}2.${NC} Beyaz Tema - Orta / Legion Go S (256x96)"
  echo -e "  ${BLUE}3.${NC} Beyaz Tema - Büyük (384x144)"
  echo -e "  ${CYAN}4.${NC} Karanlık Tema - Küçük (128x48)"
  echo -e "  ${CYAN}5.${NC} Karanlık Tema - Orta / Legion Go S (256x96)"
  echo -e "  ${CYAN}6.${NC} Karanlık Tema - Büyük (384x144)"
  echo -e "  ${RED}0.${NC} Çıkış"
  echo ""
  read -r -p "Seçiminiz [0-6]: " choice
  case "$choice" in
    1) write_conf light 128 48  source-code-pro-extralight-14.png ;;
    2) write_conf light 256 96  source-code-pro-extralight-28.png ;;
    3) write_conf light 384 144 source-code-pro-extralight-32.png ;;
    4) write_conf dark  128 48  source-code-pro-extralight-14.png ;;
    5) write_conf dark  256 96  source-code-pro-extralight-28.png ;;
    6) write_conf dark  384 144 source-code-pro-extralight-32.png ;;
    0) echo "Çıkılıyor..."; exit 0 ;;
    *) warn "Geçersiz seçim." ;;
  esac
done
