# Sade · Galaxy Watch6

Bu modül Galaxy Watch6 / Wear OS 4 ve üzeri için telefonun eşlikçi uygulamasıdır.

- Yaklaşan beş etkinliği gösterir; en son alınan liste çevrimdışı da açılır.
- **Sesle ekle** Türkçe konuşmayı saatin sistem ses tanıma ekranıyla alır.
- Komut telefona kalıcı Wear DataItem olarak aktarılır. Bağlantı yoksa kuyrukta kalır.
- Başarı yalnızca telefondaki etkinlik kaydı tamamlanıp onay saatte alındığında görünür.
- **Yenile**, telefon listesini ister ve bekleyen komutları yeniden iletir. Tekrarlı iletim ikinci etkinlik oluşturmaz.

Telefon ve saat, Galaxy Wearable üzerinden eşleşmiş ve her ikisinde Sade kurulu olmalı.
İki APK aynı `dev.sade.app` paket adına ve aynı imza anahtarına sahip olmalıdır.
Saatte Google Play hizmetleri ile Türkçe destekleyen bir ses tanıma hizmeti gerekir.
Ses tanıma, cihazın hizmetine göre internet isteyebilir.

Saatteki komutlar telefon tarafından işlenir; telefon bağlantısı gelmeden etkinlik eklenmiş sayılmaz.
Komuttaki “yarın” ifadesi gönderildiği gün esas alınarak çözülür. Çok geç ulaşıp saati geçmiş etkinlikler kaydedilmez.

Derleme: `./gradlew :wear:assembleDebug`

Kurulum: saat için kablosuz hata ayıklamayı açıp `adb -s SAAT_ADRESI install wear/build/outputs/apk/debug/wear-debug.apk` çalıştırın.
Telefon için `app` APK’sını kurun. Bu ilk sürüm gerçek Watch6 donanımında henüz doğrulanmamıştır.
