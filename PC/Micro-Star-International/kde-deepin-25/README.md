# KDE Plasma 6 — Deepin 25 Tema ve Arayüz Kurucu

Tüm KDE Plasma 6 sürümleri ve tüm kullanıcı adları ile uyumlu Deepin 25 tarzı (Colloid/Hexabee tema, Kvantum, ikonlar, fontlar, masaüstü widget'ları, Zsh + Starship + Konsole, Flatpak uygulamaları) otomatik kurulum betikleri.

> **Not:** Nautilus kurulmaz; varsayılan dosya yöneticisi olarak **Dolphin** kullanılır.

## Kurulum

### Beyaz (Light) Tema
```bash
chmod +x kur.sh
./kur.sh
```

### Karanlık (Dark) Tema
```bash
chmod +x kur-karanlik.sh
./kur-karanlik.sh
```

## Hızlı Layout & Tema Değiştirici (`tweaks.sh`)
Kurulumdan sonra panel düzenini veya temayı anında değiştirmek için:
```bash
chmod +x tweaks.sh
./tweaks.sh
```
Menü seçenekleri:
1. **Layout 01** — Tek Panel, Ortalanmış Başlatıcı *(Wayland & X11 uyumlu — Wayland'da varsayılan)*
2. **Layout 02** — Tek Panel, Sol Başlatıcı *(Wayland & X11 uyumlu)*
3. **Layout 03** — 3 Parçalı Yüzen Panel *(X11 / Deepin Dock)*
4. **Karanlık Temaya Geç** (Dark Theme)
5. **Beyaz Temaya Geç** (Light Theme)

### Komut Satırı Parametreleri
- `kur.sh` / `kur-karanlik.sh`: `--layout-1`, `--layout-2`, `--layout-3`, `--skip-update`, `--skip-flatpak`, `--no-logout`
- `tweaks.sh`: `--layout-1`, `--layout-2`, `--layout-3`, `--dark`, `--light`
