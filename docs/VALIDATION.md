# Doğrulama · 4 Aralık 2026

- `:core:test`: 50 test, 0 hata, 0 atlanan. Tarihler ve Türkçe saat ifadeleri, buçuk/çeyrek, süre taşması, saat dilimleri, eksik ve çelişkili komutlar kontrol edildi.
- `:app:assembleDebug`, `:wear:assembleDebug`: başarılı.
- `:app:lintDebug`: 0 hata, 22 öneri/uyarı.
- `:wear:lintDebug`: 0 hata, 5 öneri/uyarı.
- Lint uyarıları gözden geçirildi: daha yeni bağımlılıklar, KTX önerileri, widget boyut/yazı/yerleşim önerileri ve bilinçli senkron kayıt kullanımı. Derleme hatalarını gizleyen bir baseline veya lint kapatma yok.
- İki APK’nın imzası `apksigner verify` ile doğrulandı; paket adları ve imza sertifikaları aynı. Sürümler `0.1.0`.
- APK dosya özetleri `dist/SHA256SUMS` içinde.

Android 15 / API 35 emülatöründe, 1080×2340 ekranla telefon akışı doğrulandı:

- Boş takvim ve yaklaşan listesi.
- Elle etkinlik ekleme, uygulamayı zorla kapatıp açınca kaydın korunması ve silme.
- Komut kutusundan `06.12.2026 13.00 basket antrenmani takvime ekle` girilince doğru gün ve saatte etkinlik oluşması.
- Gece temasının uygulama yeniden açıldığında korunması.
- Widget’ın ana ekrana eklenmesi ve kalıcı etkinlik verisini göstermesi.
- Widget etkinliğine dokununca ilgili düzenleme ekranının açılması; mikrofon kısayolunun açık düzenleme ekranını kapatıp ses girişini açması.
- Komut kutusuna odaklanınca aktif dinleme durumunun kapanması.
- Kâğıt, yaklaşan, gece ve widget ekranları görsel olarak incelendi; görüntüler bu klasörde.

Emülatör testi mikrofondan Türkçe ses tanımayı taklit etmez; komutun yazılı girişinden başlayarak gerçek kayıt ve ekran akışını denetler. Tekrarlanabilir akış: `python3 scripts/smoke_android.py --serial emulator-5554` (yalnızca temiz ve uygulama kurulu bir emülatörü kabul eder).

Gerçek Samsung S23 / Galaxy Watch 6 üzerinde mikrofon, Türkçe dikte, fiziksel widget yerleşimi ve cihazlar arası Bluetooth eşitlemesi henüz doğrulanmadı. Ses hizmetinin dil modeli ve Android pil ayarları gerçek cihazdaki davranışı etkileyebilir. Hatırlatmalar kesin alarm kullanmaz.
