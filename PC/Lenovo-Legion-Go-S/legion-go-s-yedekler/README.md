# Lenovo Legion Go S — Kontrolcü, Touchpad ve KDE Bigscreen Y1/Y2 Kurulumu

Fedora / Ultramarine Linux üzerinde Lenovo Legion Go S (`1a86:e310`) için gamepad (`xpad`), touchpad (`hid-multitouch`), Handheld Daemon (`hhd`) ve **KDE Plasma / KDE Bigscreen Y1–Y2 arka tuş** kurulum aracı.

## Arka Tuş Görevleri (KDE Plasma & KDE Bigscreen)
| Tuş | Kısa Basış | Uzun Basış (0.65 sn) |
|---|---|---|
| **Y1 (Sol Arka Tuş)** | **Son Görevler Gösterici / Genel Bakış** (`Overview` — açık uygulamalar arası hızlı geçiş) | **Uygulama Başlatıcı / Bigscreen Ana Ekran** |
| **Y2 (Sağ Arka Tuş)** | **Aktif Programı / Pencereyi Kapat** (`Window Close` / `Alt+F4`) | **Donmuş Programı Zorla Kapat** (`Kill Window`) |

## Kurulum
```bash
chmod +x kur.sh legion-go-s-kontrolcu-cozum.sh
./kur.sh
```

### Diğer Komutlar
- **Sadece Y1/Y2 KDE Bigscreen arka tuş servisini kur/güncelle:**
  ```bash
  ./legion-go-s-kontrolcu-cozum.sh bigscreen-tuslar
  ```
- **Y1/Y2 tuş kodlarını canlı test et:**
  ```bash
  ./legion-go-s-kontrolcu-cozum.sh tus-test
  ```
- **Teşhis / Yedekle / Geri Al:**
  ```bash
  ./legion-go-s-kontrolcu-cozum.sh teshis
  ./legion-go-s-kontrolcu-cozum.sh yedekle
  ./legion-go-s-kontrolcu-cozum.sh geri-al
  ```

> **Not:** İlk kurulumda kullanıcınız `input` grubuna eklendiği için Y1/Y2 servisinin evdev aygıtlarını okuyabilmesi adına bir kez oturumu kapatıp açmanız (veya cihazı yeniden başlatmanız) önerilir.
