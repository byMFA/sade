# v0.5.2 animasyon optimizasyonu

Gün büyütmenin son geometrisi ve 260 ms geçiş süresi korundu. Hücre başına dört animasyon yerine bütün takvimi yöneten tek animasyon kullanılıyor. Değişen koordinatlar artık Compose'un ölçüm/yerleştirme aşamasında okunuyor; her karede hücre içerikleri yeniden compose edilmiyor. Tarih biçimleyicileri ve gün etiketleri önbelleğe alındı. Yeni hareket, önceki hareketin görünür ara geometrisinden başlıyor.

## Karşılaştırma

Aynı Android 15 emülatöründe, aynı debug APK türü, kayıtlar ve ekran ayarları kullanıldı. İki ısınma aç/kapa çifti sonrası sekiz ölçülen çift, toplam 16 dokunuş çalıştırıldı. Dokunuşlar arasındaki bekleme 0,5 saniye. Ölçüm sırasında UIAutomator kullanılmadı. `gfxinfo framestats` kısa tamponunun kareleri kaybetmemesi için her çift sonrasında alındı; zaman damgalarıyla tekilleştirme yapıldı. Yalnız `Flags == 0` olan geçerli kareler karşılaştırıldı.

| Ölçüm | v0.5.1 önce | v0.5.2 sonra |
| --- | ---: | ---: |
| Geçerli tekil kare | 301 | 319 |
| Animasyon + UI ortalama | 3,457 ms | 2,071 ms |
| Animasyon + UI medyan | 3,753 ms | 1,957 ms |
| Animasyon + UI p95 | 7,149 ms | 6,836 ms |
| Ölçüm öncesi aşama ortalama | 1,649 ms | 0,327 ms |
| Ölçüm öncesi aşama p95 | 2,540 ms | 0,317 ms |
| Ölçüm/çizim ortalama | 1,808 ms | 1,744 ms |
| Toplam kare süresi medyan | 16,964 ms | 16,925 ms |
| Android'in takılan kare oranı | %1,89 | %1,89 |

“Animasyon + UI”, `SyncQueued - AnimationStart`; “ölçüm öncesi aşama”, `PerformTraversalsStart - AnimationStart`; “ölçüm/çizim”, `SyncQueued - PerformTraversalsStart` zaman aralıklarıdır. Bunlar UI iş parçacığındaki duvar saati süreleridir; yalnız recomposition süresi veya CPU kullanım yüzdesi değildir. Toplam kare süresi `FrameCompleted - IntendedVsync` olarak hesaplanır.

Android'in takılma oranı, reset sonrasındaki kendi toplu özetidir; aşama dağılımlarının tekilleştirilmiş `Flags == 0` örneklemiyle aynı kare sayısını kullanmaz.

Bu çalıştırmada animasyon + UI ortalaması yaklaşık %40 azaldı. Toplam kare süreleri emülatörün yaklaşık 60 Hz çizim ritmiyle sınırlı kaldı; Android'in takılma oranı değişmedi. Bu sonuç, gerçek Samsung S23 üzerinde takılmaların tamamen giderildiği veya aynı yüzdelik hızlanmanın elde edileceği garantisi değildir. Fiziksel S23 performansı henüz ölçülmedi.

## Dağıtım ve doğrulama

Dağıtılan telefon ve saat APK'ları artık release olarak, hata ayıklama kapalı derleniyor. Önceki özel imza korundu; kullanıcı güncellemeyi mevcut uygulamanın üzerine kurabilir. Küçültme/R8 açılmadı; saat kurulumundaki yerel kütüphanelerin davranışı değişmedi. Telefon paketindeki saat APK'sının dağıtılan saat APK'sıyla aynı olduğu ve telefon APK imzası doğrulandı.

134 çekirdek/uygulama testi geçti. Release lint: telefon 0 hata / 54 uyarı, saat 0 hata / 5 uyarı. Emülatörde dört kat alan ve eski sınırlarına dönüş, 12 hızlı ters yönlü dokunuş, altı haftalık aya geçiş, uzun basmayla gün ayrıntıları kontrol edildi. Bu işlev kontrollerinin ardından takvim ve rutin XML kayıtları aynıydı. Yukarıdaki önce/sonra performans tablosu iki debug paketini karşılaştırır; release paketinin ek farkı bu %40'a dahil değildir.

Dağıtılan release APK aynı emülatörde aynı protokolle ayrıca ölçüldü: animasyon + UI ortalaması 1,001 ms, medyan 0,789 ms; ölçüm/çizim ortalaması 0,826 ms. Önceki dağıtılan debug v0.5.1'in 3,457 ms ortalamasıyla karşılaştırıldığında toplam değişim yaklaşık %71'dir; bu fark hem animasyon yamasını hem release paketine geçişi içerir. Android'in takılan kare oranı bu koşuda da %1,89; toplam kare medyanı 17,064 ms. Bu, FPS veya S23'te aynı oranda takılma azalması iddiası değildir. Ayrı kayıt: `/private/tmp/sade-tools/focus-release.json` ve `focus-release-raw`.

Son release APK mevcut test kurulumunun üzerine başarıyla güncellendi. Eski etkinlikler ve ayrı rutin maddeleri arayüzde korundu; dört kat büyüme ve tam eski sınırlara dönüş release pakette de doğrulandı. Saat kurulum formu ve sesli giriş açıldı. Son ekran `docs/month-focus-v052.png` ile görsel olarak kontrol edildi. Fiziksel saat veya gerçek ses tanıma bu testin kapsamına alınmadı.

## Tekrarlama ve kaynaklar

`scripts/benchmark_focus.py` her sürüm zaten emülatöre kurulduktan sonra aynı seçeneklerle çalıştırılabilir. Önce/sonra ham kayıtları ve JSON sonuçları `/private/tmp/sade-tools/focus-before-raw`, `focus-after-raw`, `focus-before.json` ve `focus-after.json` altında tutuldu. Yeni aşama dağılımları bu aynı ham kayıtlardan türetildi; ek cihaz ölçümü yapılmadı.

Yerleşim aşamasına ertelenen durum okumalarının gereksiz composition çalışmasını atlaması [Android'in Compose performans rehberinde](https://developer.android.com/develop/ui/compose/performance/bestpractices#defer-reads) açıklanıyor. Toplam kare zamanlamasının tanımı için [AOSP gfxinfo doğrulaması](https://android.googlesource.com/platform/cts/+/master/hostsidetests/dumpsys/src/android/dumpsys/cts/GfxInfoDumpsysTest.java) esas alındı.
