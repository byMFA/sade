# sade.

Türkçe konuşarak plan ekleyebildiğim, telefonumdan ve saatimden takip edebildiğim minimalist bir takvim.

sade.’yi kendi günlük ihtiyacım için geliştirdim. Aklıma bir plan geldiğinde söyleyip takvime eklemek, yaklaşan işleri ana ekranda görmek ve vakti geldiğinde hatırlatılmak istiyordum. Uygulama da kullandıkça bu ihtiyaçların etrafında şekillendi.

**Kâr amacı gütmeyen, kişisel bir proje.** Burada kaynak kodunu, kurulum dosyalarını ve geliştirme sürecini paylaşıyorum. Öncelikli cihazlarım Samsung Galaxy S23 ve Galaxy Watch 6; telefon uygulaması diğer uyumlu Android cihazlarda da kullanılabilir. Kilit ekranı ve izinlerin davranışı markaya ve sistem sürümüne göre değişebilir.

[**APK’yı indir**](https://github.com/byMFA/sade/releases/latest) · [Kullanım ve kurulum](docs/KULLANIM.md) · [Son değişiklikler](docs/V096.md)

## Günlük kullanımda

- **Söyle, takvime eklensin.** Türkçe tarih ve saat ifadeleriyle plan oluştur; istersen klavyeden yaz veya elle ekle.
- **Ayı gör, güne odaklan.** Aylık planda bir güne dokununca o gün büyür, maddeler saatleriyle görünür. Tekrar dokununca ay görünümüne dönersin.
- **Kendi etkinlik renklerini seç.** Yeni planın renk seçicisinde hazır bir ton kullan, kendi tonunu ayarla veya HEX kodu gir. Paletinde 10 renge kadar biriktirip tekrar kullanabilirsin.
- **Planların ana ekranda olsun.** Kompakt yaklaşanlar, haftalık ve aylık takvim widget’larını kullan. Haftalık widget büyüdükçe günlerin içinde daha fazla madde görünür; bir güne dokununca o günün tüm planlarını widget içinde kaydırarak görebilirsin. Gün başlığına veya **‹ Haftaya dön** düğmesine dokunarak geri dön. Mikrofondan plan ekle; hoparlörden günün planlarını dinle.
- **Rengine göre hatırlatsın.** Hatırlatma ayarlarında, planlarını kaydederken biriktirdiğin her renk için bildirim ve alarm düzenini ayarla. Renksiz planlar Varsayılan düzeni kullanır. En yakın planı “Farkındayım” düğmesiyle onayla.
- **Saatinden de takip et.** Wear OS kartında günün planlarını gör, sesli komut gönder ve telefonla eşitlenen hatırlatmaları al.
- **Sıradaki namaza ne kadar kaldığını gör.** Kompakt **sade · Vakit** widget’ı beş namaz vaktinden sıradakine canlı geri sayar. İlini ve ilçeni seç; güneş doğuşu dahil günlük vakitlere göre plan ekle.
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
  <img src="docs/prayer-release-v093.png" width="270" alt="İlçe seçimi ve kilit ekranı widget kurulum yardımı">
  <img src="docs/reminder-profiles-v090.png" width="270" alt="Önceliğe göre bildirim ve alarm ayarları">
  <img src="docs/prayer-widget-v093.png" width="270" alt="Ana ekranda namaza canlı geri sayan küçük Vakit widget’ı">
</p>

## Kurulum

[Sürümler sayfasından](https://github.com/byMFA/sade/releases/latest) telefon ve saat APK’larını indirebilirsin. Telefon sürümü **Android 8 ve üzeri**, saat sürümü **Wear OS 3 ve üzeri** içindir. **sade-telefon** küçük ARM64 paketidir; S23 ve güncel telefonlar için önerilir. **sade-telefon-genel**, eski ve farklı işlemcili telefonlar için ARM64, ARMv7, x86 ve x86_64 desteğini birlikte içerir.

Telefon APK’sını açıp yüklemen yeterli. Galaxy Watch için ana ekrandaki **Saate de kur** seçeneği bulunur; ilk kurulumda kablosuz hata ayıklama üzerinden eşleştirme gerekir. Bluetooth bağlantısı tek başına APK yükleme yetkisi vermez. Adımlar [kullanım rehberinde](docs/KULLANIM.md) ve [saat kurulum notlarında](docs/WATCH-INSTALL.md).

## Vakit widget’ını kilit ekranına ekleme

Önce uygulamada ilini ve ilçeni seç. Destekleyen Samsung sürümlerinde **Good Lock → LockStar → Uygulama widget’ları (App Widgets) → sade · Vakit** yoluyla geri sayımı kilit ekranına yerleştirebilirsin. Bu yol [Samsung’un widget rehberinde](https://www.samsung.com/uk/mobile-phone-buying-guide/what-are-widgets/) açıklanan üçüncü taraf widget desteğini kullanır; One UI ve LockStar sürümüne bağlıdır. Hava durumu yanındaki standart küçük widget listesinde görünmeyebilir.

Diğer markalarda kilit ekranına ekleme, telefonun Android widget’larını orada desteklemesine bağlıdır. Uygulamadaki yardım, Samsung’a özel adımları yalnız Samsung telefonlarda gösterir.

Ana ekranda eklemek için boş bir alana basılı tut → **Widget’lar → sade → sade · Vakit**. Destekleyen ana ekranlarda uygulamadaki **Ana ekrana widget ekle** düğmesi de ekleme onayını açar. Geri sayım, sıradaki namazın başlamasına kalan süredir; güneş doğuşu bu sayacın hedefi değildir. İstersen **Namaz vakitleri → Kilit ekranı bildirimi** ile ayrı bir sessiz geri sayım bildirimi de açabilirsin. [Adım adım kurulum](docs/KULLANIM.md#namaz-geri-sayım-widgetı).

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
