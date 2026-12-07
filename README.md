# sade.

Türkçe konuşarak plan ekleyebildiğim, telefonumdan ve saatimden takip edebildiğim minimalist bir takvim.

sade.’yi kendi günlük ihtiyacım için geliştirdim. Aklıma bir plan geldiğinde söyleyip takvime eklemek, yaklaşan işleri ana ekranda görmek ve vakti geldiğinde hatırlatılmak istiyordum. Uygulama da kullandıkça bu ihtiyaçların etrafında şekillendi.

**Kâr amacı gütmeyen, kişisel bir proje.** Burada kaynak kodunu, kurulum dosyalarını ve geliştirme sürecini paylaşıyorum. Hedef cihazlarım Samsung Galaxy S23 ve Galaxy Watch 6.

[**APK’yı indir**](https://github.com/byMFA/sade/releases/latest) · [Kullanım ve kurulum](docs/KULLANIM.md) · [Son değişiklikler](docs/V092.md)

## Günlük kullanımda

- **Söyle, takvime eklensin.** Türkçe tarih ve saat ifadeleriyle plan oluştur; istersen klavyeden yaz veya elle ekle.
- **Ayı gör, güne odaklan.** Aylık planda bir güne dokununca o gün büyür, maddeler saatleriyle görünür. Tekrar dokununca ay görünümüne dönersin.
- **Planların ana ekranda olsun.** Kompakt yaklaşanlar, haftalık ve aylık takvim widget’larını kullan. Mikrofondan plan ekle; hoparlörden günün planlarını dinle.
- **Önemine göre hatırlatsın.** Varsayılan, kırmızı, turuncu ve sarı öncelikler için bildirim ve alarm düzenini ayrı ayrı belirle. En yakın planı “Farkındayım” düğmesiyle onayla.
- **Saatinden de takip et.** Wear OS kartında günün planlarını gör, sesli komut gönder ve telefonla eşitlenen hatırlatmaları al.
- **Vakitlere göre plan yap.** İlini ve ilçeni seç; günlük namaz vakitlerini ve güneş doğuşunu gör. İstersen kilit ekranındaki sessiz vakit bildirimini aç.
- **Google Takvim’i isteğe bağlı bağla.** Telefonuna eşitlenmiş takvim kayıtlarını kendi planlarının yanında görüntüle.

Sıcak kâğıt tonları, koyu gece teması, Cormorant Garamond başlıklar ve Hanken Grotesk metinler sade.’nin görünümünü oluşturuyor.

## Birkaç cümle yeter

> “Yarın 13.00’te basket antrenmanı takvime ekle.”
>
> “Bugün akşam 6’da basket maçı kırmızı.”
>
> “İkindi namazından 30 dakika sonra yürüyüş ekle.”
>
> “Güneş vaktinde hatırlat.”

Güneş komutu, seçilen yerin resmî doğuş saatini kullanır. Namaz vakitleri Diyanet’ten alınır ve her gün otomatik yenilenir. Ayrı resmî tablosu olmayan ilçelerde il merkezi vakti kullanıldığı uygulamada belirtilir.

## Uygulamadan

<p>
  <img src="docs/simplified-v091.png" width="270" alt="sade ana ekranı ve takvim görünümü">
  <img src="docs/prayer-release-v092.png" width="270" alt="İlçe seçimi, güneş doğuşu ve kilit ekranı vakit ayarı">
  <img src="docs/reminder-profiles-v090.png" width="270" alt="Önceliğe göre bildirim ve alarm ayarları">
</p>

## Kurulum

[Sürümler sayfasından](https://github.com/byMFA/sade/releases/latest) telefon ve saat APK’larını indirebilirsin. Telefon sürümü ARM64 / Android 8 ve üzeri, saat sürümü Wear OS 3 ve üzeri içindir. Güncel telefon paketi yaklaşık **22 MB**.

Telefon APK’sını açıp yüklemen yeterli. Galaxy Watch için ana ekrandaki **Saate de kur** seçeneği bulunur; ilk kurulumda kablosuz hata ayıklama üzerinden eşleştirme gerekir. Bluetooth bağlantısı tek başına APK yükleme yetkisi vermez. Adımlar [kullanım rehberinde](docs/KULLANIM.md) ve [saat kurulum notlarında](docs/WATCH-INSTALL.md).

## Veriler ve bağlantılar

Oluşturduğun planlar cihazda saklanır; sade. için hesap açman gerekmez. İsteğe bağlı Google bağlantısı, Android’in takvim sağlayıcısı üzerinden telefona eşitlenmiş kayıtları okur. Uygulama e-postalarını okumaz ve yerel planlarını Google’a yüklemez.

Konuşma, cihazdaki Android ses tanıma hizmetiyle metne çevrilir; bu hizmet internet kullanabilir. Komutun tarih ve saatini çözümleme cihazda yapılır. Seslendirme, telefonun veya saatin yüklü Türkçe seslerini kullanır. Namaz vakitlerini yenilemek için Diyanet’e bağlantı kurulur. Bildirim ve alarm davranışı Android izinleriyle birlikte çalışır.

## Kaynak koduyla çalışmak

Kotlin, Jetpack Compose ve yerel Android / Wear OS API’leriyle geliştirildi. Java 17 ve Android SDK 35 kurulu olduğunda:

```sh
sh scripts/build.sh
```

Bu komut testleri, telefon ve saat derlemelerini ve lint kontrollerini çalıştırır; APK’ları `dist/` klasörüne hazırlar. İlk derlemede yerel bir imzalama anahtarı oluşturulur. İmzalama anahtarları depoya dahil edilmez. Ortam kurulumu ve imza bilgileri [ayrıntılı rehberde](docs/KULLANIM.md#geliştirme).

| Klasör | İçerik |
| --- | --- |
| `core/` | Türkçe komut çözümleme, tarih/saat ve hatırlatma mantığı |
| `app/` | Telefon uygulaması, widget’lar ve cihazlar arası eşitleme |
| `wear/` | Saat uygulaması ve günlük plan kartı |
| `docs/` | Kurulum, doğrulama notları ve kullanılan yazı tiplerinin lisansları |

Yazı tiplerinin lisansları: [Cormorant Garamond](docs/OFL-Cormorant.txt), [Hanken Grotesk](docs/OFL-Hanken.txt). Diğer üçüncü taraf bileşenlerin bildirimleri [uygulama kaynaklarında](app/src/main/assets/third-party) bulunur.
