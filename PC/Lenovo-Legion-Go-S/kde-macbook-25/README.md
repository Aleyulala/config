# KDE Plasma 6 — MacBook 25 (macOS Tahoe Liquid Glass) Tema ve Arayüz Kurucu

Tüm KDE Plasma 6 sürümleri ve tüm kullanıcı adları ile uyumlu macOS Tahoe / MacBook 25 tarzı (**Liquid Glass / Molten Glass**: üst menü çubuğu, alt yüzen dock, sol masaüstü widget'ları, SumacDayMoltenGlass / SumacNightMoltenGlass, MacTahoe GTK/ikonlar, WhiteSur imleçleri, SF Pro fontları, KWin efektleri, Plymouth, SDDM/Plasma Login, Zsh + Starship + Konsole, Cava, Fastfetch) otomatik kurulum betikleri.

> **Not:** Nautilus kurulmaz; varsayılan dosya yöneticisi olarak **Dolphin** kullanılır.

## Kurulum

### Beyaz (Light) Tema — `SumacDayMoltenGlass`
```bash
chmod +x kur.sh
./kur.sh
```

### Karanlık (Dark) Tema — `SumacNightMoltenGlass`
```bash
chmod +x kur-karanlik.sh
./kur-karanlik.sh
```

## Hızlı Tema & Giriş Ekranı Değiştirici (`tweaks.sh`)
```bash
chmod +x tweaks.sh
./tweaks.sh
```
Menü seçenekleri:
1. **Karanlık Temaya Geç** (KDE, Qt/Kvantum, GNOME/GTK & LibAdwaita Dark)
2. **Beyaz Temaya Geç** (KDE, Qt/Kvantum, GNOME/GTK & LibAdwaita Light)
3. **Giriş Ekranını Karanlık Yap** (SDDM `tahoe-sddm-dark` & Plasma Login Manager)
4. **Giriş Ekranını Beyaz Yap** (SDDM `tahoe-sddm` & Plasma Login Manager)

Komut satırından: `./tweaks.sh --dark`, `./tweaks.sh --light`, `./tweaks.sh --sddm-dark`, `./tweaks.sh --sddm-light`

### İsteğe Bağlı Parametreler (`kur.sh` / `kur-karanlik.sh`)
- `--skip-update`: Sistem paket güncellemesini atlar.
- `--no-logout`: Kurulum sonunda oturum kapatma sorusunu atlar.
