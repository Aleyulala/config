# Zinure

Zinure, **Inure App Manager**'ın değiştirilmiş bir sürümüdür (çatal, "fork").

- Asıl uygulama: Inure App Manager, Copyright © 2023 Hamza Rizwan (Hamza417) — https://github.com/Hamza417/Inure
- Lisans: **GNU General Public License v3** (`LICENSE` dosyası). Zinure de aynı lisansla, hiçbir garanti olmadan dağıtılır.
- Inure'nin özgün README dosyası ve içindeki telif notları `README_INURE.md` dosyasında olduğu gibi duruyor.
- Hamza Rizwan uygulama içinde de anılıyor: Ayarlar → Hakkında → "Based on Inure by Hamza Rizwan".

> English: Zinure is a modified fork of Inure App Manager by Hamza Rizwan, licensed under GPL-3.0.
> This file lists the modifications and their date, as GPL-3.0 section 5(a) requires.

## Değişiklikler (Aralık 2026)

Taban: Inure `master`, commit `4775ea07d` (sürüm 107.3.4).

1. **Ücretli kısımların tamamı silindi.** Deneme süresi, satın alma ekranları, lisans anahtarı, Gumroad doğrulaması, "unlocker" uygulaması denetimi ve bunlara bağlı bütün kilitler kaldırıldı; özellikler yalnız gizlenmedi, denetimler koddan silindi. Ana ekrandan 10–25 saniye sonra uygulamayı kapatan gizli denetim de kaldırıldı.
2. **Play sürümü ve Play Billing kaldırıldı.** Yalnız tek bir derleme çeşidi (`github`) kaldı.
3. **Yeni ad, kimlik ve simge.** Ad "Zinure", uygulama kimliği `app.zinure`; bu sayede Inure ile yan yana kurulabilir. Simge mavi zemin üzerinde beyaz Z.
4. **Terminal yedekli çalışıyor.** Sıra: Shizuku (rish) → root (su) → normal kabuk. Hangi kipin çalıştığı pencere başlığında yazıyor. Shizuku kapalıysa ya da izin verilmediyse terminal bunu açıkça yazıyor ve izin istiyor.
5. **Asıl yazarın sürüm iş akışları kaldırıldı.** (Telegram, Crowdin, otomatik sürüm.) Yerine yalnız debug APK derleyen bir iş akışı var.
6. **Inure ile aynı telefona kurulabilmesi için izin adları değişti (1.0.1).** Terminalin tanımladığı izinlerin adı `inure.terminal.permission.*` yerine `app.zinure.terminal.permission.*` oldu. Eski adlarla, telefonda Inure kuruluyken Android bu durumda kurulumu reddeder (`INSTALL_FAILED_DUPLICATE_PERMISSION`). Düzeltme henüz bir telefonda denenmedi.
7. Uygulamada ayrı bir güncelleme denetleyicisi, analitik ya da otomatik çökme raporu gönderen bir uç bulunamadı. Çökme ekranı yalnız kullanıcı "Paylaş"a basarsa paylaşım yapıyor.

**Henüz yapılmadı:** verisiyle yedekleme/geri yükleme ve iş profilindeki ZIP dosyalarını düzenleme. Bunlar sonraki sürüme kalacak.

## Derleme

Gerekenler: JDK 17 ya da 21 ve Android SDK. SDK'da Platform 36, Build-Tools 36, NDK `29.0.13599879` ve CMake `3.22.1` bulunmalı. Gradle eksik parçaları kendisi de indirebilir.

```bash
echo "sdk.dir=/SDK/yolu" > local.properties
./gradlew assembleDebug
```

Debug APK: `app/build/outputs/apk/github/debug/app-github-debug.apk`

## Test durumu

- Derleme: `./gradlew assembleDebug` başarıyla tamamlandı. APK'nın paket adı `app.zinure`, görünen adı "Zinure" olarak denetlendi.
- **Cihazda test edilmedi.** Terminalin Shizuku → root → kabuk sırası, Shizuku izin isteği ve simge gerçek bir telefonda denenmedi.
