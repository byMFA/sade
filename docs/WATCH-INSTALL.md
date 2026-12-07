# Telefonda “Saate kur” · Galaxy Watch 6

Telefon uygulaması kendi içindeki imzalı saat APK’sını, kullanıcı tarafından eşleştirilmiş kablosuz ADB bağlantısıyla doğrudan saate kurar. Bilgisayardan APK aktarmak gerekmez. İlk bağlantıda saatteki eşleştirme kodu girilir; Bluetooth bağlantısı tek başına özel APK kurma yetkisi vermez.

## İlk bağlantı

1. S23 ve Watch 6 aynı Wi-Fi ağına bağlı olsun.
2. Saatte Ayarlar → Saat hakkında → Yazılım bilgileri → Yazılım sürümü’ne 5 kez dokunarak geliştirici seçeneklerini aç.
3. Geliştirici seçeneklerinde ADB hata ayıklama ve Kablosuz hata ayıklamayı aç.
4. Kablosuz hata ayıklamanın ana ekranındaki **IP adresi** ve **bağlantı portu**nu telefon uygulamasına gir.
5. Saatte **Yeni cihaz eşleştir** seç. Bu ekrandaki ayrı **eşleştirme portu** ve **6 haneli kod**u gir.
6. Telefonda **Eşleştir ve saate kur** düğmesine bas.

Eşleştirme portu ile bağlantı portu farklıdır. Eşleştirme kodu saklanmaz. Telefon kendi bağlantı kimliğini uygulamaya özel, yedeklenmeyen alanda saklar.

## Sonraki kurulumlar

Ana ekrandaki **Saate de kur** düğmesi, eşleştirme kaydı varsa kurulumu doğrudan başlatır. İlk kullanımda bir kez eşleştirme ekranını açar. Aynı ağda ve kablosuz hata ayıklama açıkken **Saate kur / güncelle** düğmesi de kayıtlı eşleştirmeyi kullanır. Saatin bağlantı portu değiştiyse uygulama aynı IP’deki güncel ADB hizmetini ağdan bulmayı dener. Saatin IP’si değiştiyse **Bağlantı ayarlarını değiştir** ile yeni adresi gir. Telefon uygulamasının verileri temizlenirse tekrar eşleştirme gerekir.

Kurulum tamamlanınca saatteki kablosuz hata ayıklama kapatılabilir. Sonraki kurulum için yeniden açık olmalıdır.

## Doğrulama ve kapsam

- Hedefin Samsung üreticisine ait bir saat olduğu kurulumdan önce doğrulanır. Telefonlara veya başka hedeflere APK yüklenmez.
- Yalnızca uygulamanın içindeki `sade-watch6.apk` aktarılır; kullanıcıdan shell komutu veya keyfi dosya alınmaz.
- Başarı mesajı, `pm install -r` başarılı olduğunda **ve** kurulan paketin sürümü gömülü APK ile eşleştiğinde gösterilir.
- Aynı imzalı eski sürüm güncellenir. Farklı imza, yetersiz alan veya daha yeni sürüm hataları kullanıcıya açıklanır; var olan uygulama kendiliğinden kaldırılmaz.
- İşlem kullanıcı başlatınca çalışır. Kurulum penceresinden çıkıldığında veya Durdur’a basılınca o deneme iptal edilir. Önceki bağlantı işçisi kapanmadan yeni bir kurulum başlatılmaz; her deneme yalnızca kendi bağlantısını ve geçici APK’sını temizler.
- Gerçek Watch 6 donanımında uçtan uca kurulum henüz denenmedi. Bluetooth bağlantısı, Wi-Fi ADB eşleştirmesi ve fiziksel saat davranışı ayrı doğrulamalar gerektirir.

Uygulama Google Play’de yayımlanmadığı için olmayan bir mağaza sayfasına yönlendirme yapılmaz. [Android’in resmî eşlikçi uygulama kurulumu](https://developer.android.com/training/wearables/apps/standalone-apps) mağaza bağlantısını yayımlanmış uygulamalar için tanımlar. İlk kablosuz eşleştirme adımları [Samsung’un resmî bağlantı rehberine](https://developer.samsung.com/health/sensor/guide/connect-watch.html) dayanır.

Bağlantı için [LibADB Android](https://github.com/MuntashirAkon/libadb-android) 3.1.1 (Apache-2.0 seçeneği; bazı dosyalar BSD-3-Clause), Conscrypt 2.5.3 ve Bouncy Castle 1.81 kullanılır. APK kimliği telefon içinde oluşturulur; bir sunucuya veya üçüncü taraf hesaba gönderilmez.
