# KDE Plasma 6 — Deepin 25 Tema ve Arayüz Kurucu

Tüm KDE Plasma 6 sürümleri ve tüm kullanıcı adları ile uyumlu Deepin 25 tarzı (3 parçalı yüzen alt dock, Colloid/Hexabee tema, Kvantum, ikonlar, fontlar, Zsh + Starship + Konsole, Flatpak uygulamaları) otomatik kurulum betikleri.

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

### İsteğe Bağlı Parametreler
- `--skip-update`: Sistem paket güncellemesini atlar.
- `--skip-flatpak`: Flatpak uygulama kurulumunu atlar.
- `--no-logout`: Kurulum sonunda oturum kapatma sorusunu atlar.
- `--layout-single`: 3 parçalı yüzen dock yerine tek alt panel düzenini kullanır.
