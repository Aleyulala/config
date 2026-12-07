# KDE Plasma 6 — MacBook 25 (macOS Tahoe) Tema ve Arayüz Kurucu

Tüm KDE Plasma 6 sürümleri ve tüm kullanıcı adları ile uyumlu macOS Tahoe / MacBook 25 tarzı (üst menü çubuğu + alt yüzen dock, MacTahoe/MacSequoia/Sumac tema, Kvantum, Darkly, ikonlar, WhiteSur imleçleri, SF Pro fontları, KWin efektleri, Plymouth açılış ekranı, SDDM/Plasma Login, Zsh + Starship + Konsole, Cava, Fastfetch) otomatik kurulum betikleri.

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

## Hızlı Tema Değiştirici (`tweaks.sh`)
Kurulumdan sonra Beyaz ve Karanlık tema arasında anında geçiş yapmak için:
```bash
chmod +x tweaks.sh
./tweaks.sh
```
Komut satırından hızlı kullanım: `./tweaks.sh --light` veya `./tweaks.sh --dark`

### İsteğe Bağlı Parametreler (`kur.sh` / `kur-karanlik.sh`)
- `--skip-update`: Sistem paket güncellemesini atlar.
- `--no-logout`: Kurulum sonunda oturum kapatma sorusunu atlar.
