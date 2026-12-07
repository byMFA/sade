# v0.6.0 · Kademeli hatırlatma

Takvim etkinlikleri için 3 saat ve 1 saat önce bildirim gönderilir. Yalnız en yakın etkinlikte Farkındayım eylemi bulunur. Onay verilmemişse son 1 saatte widget kırmızı olur; görev adı tek başına, kartın tam ortasında görünür. Kırmızı karta dokunmak düzenleyici yerine uygulamadaki onay kartını açar. Son 30 dakikada onay yoksa telefonun alarm ses akışında döngülü ses başlar. Onay sesi durdurur ve normal 1–3 / 2–4 / 5–6 widget düzenini geri getirir.

Onay aynı etkinliğin 1 saat bildirimini kaldırmaz; yalnız kırmızı uyarıyı ve sesli alarmı bastırır. Onaylanan etkinlik sıradakini erkenden alarm durumuna geçirmez. Başlamış bir etkinlik süresi bitene kadar en yakın sayılır; bitişte, silmede veya düzenlemede eski uyarı temizlenir. Rutin maddeler sisteme dahil değildir.

Her onay ve bildirim makbuzu somut başlangıç zamanı ile etkinliğin sürümüne bağlıdır. Haftalık bir planın başka haftası yeni onay ister. Düzenleme, saat/süre/not değişimi eski onayı geçersiz kılar. Eski bildirim eylemleri güncel en yakın etkinlikle eşleşmeden başka bir alarmı susturamaz. Kayıt değişiklikleri, seçim ve onay aynı EventStore kilidi altında doğrulanır.

## Android zamanlaması

3 saat/1 saat bildirimleri tek koordinatörle `setExactAndAllowWhileIdle` üzerinden hesaplanır. 30 dakika sesli alarmı ayrıca `setAlarmClock` ile planlanır; başka bildirimlerin Doze kotası sesli son tarihi geciktirmez. Bu takvim uygulaması Android 13+ üzerinde otomatik verilen `USE_EXACT_ALARM` iznini kullanır; Android 12 için özel erişim ayarı korunur. [Android alarm belgesi](https://developer.android.com/develop/background-work/services/alarms).

Ses `USAGE_ALARM` ile telefonun alarm ses seviyesini kullanır. Medya oynatma türündeki foreground service ses ve durdurma eylemini taşır. Android 15 yeniden başlatma kısıtı nedeniyle boot alıcısı servisi doğrudan açmaz; önce gerçek alarm tetikleyicisi kurar. [Foreground service kısıtları](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start), [servis türleri](https://developer.android.com/develop/background-work/services/fgs/service-types#media).

Bildirim gösterimi Android iznine ve kanal ayarlarına bağlıdır. Normal bildirim zamanları Doze altında sistem tarafından geciktirilebilir. Alarm ses seviyesi sıfırsa ses duyulmaz. Gerçek S23 üzerindeki ses ve üretici güç yönetimi bu ortamda ölçülmedi.

## Doğrulama

- 155 test geçti: önceki 134 test ve yeni 21 zamanlama/onay testi. Eşiklerin 1 ms öncesi/sırası, haftalık tekrar, DST, örtüşen etkinlikler, yeni en yakın etkinlik, düzenleme anahtarları ve süre sonu kontrol edildi.
- Telefon ve saat release APK derlemeleri başarılı; lint telefon 0 hata / 59 uyarı, saat 0 hata / 5 uyarı.
- API 35 emülatöründe takvim için exact alarm yetkisi otomatik verildi.
- Aynı etkinlikle 3 saat bildirimi → 1 saat bildirimi ve tek başlıklı kırmızı widget → 30 dakika foreground alarmı doğrulandı.
- Ekran kapalıyken alarm servisi başladı. `dumpsys audio` içinde uygulamanın MediaPlayer kaydı `state:started` ve `usage=USAGE_ALARM` gösterdi. Emülatör `-no-audio` ile çalıştığından gerçek hoparlör sesi dinlenmedi.
- Kırmızı widget uygulamadaki Farkındayım kartını açtı. Onay kalıcı kaydedildi, servis durdu ve widget normale döndü; sıradaki yakın etkinlik erkenden kırmızıya geçmedi. Uygulama yeniden açıldığında onay korundu.
- 3 saat aşamasında erken onay verilen etkinlik, 1 saat bildirimini yine aldı; alarm ve kırmızı uyarı açılmadı.
- Önceki etkinliğe ait eski onay, yeni en yakın etkinliğin alarmını durduramadı.
- Test emülatörünün saati, otomatik saat ayarları ve özgün takvim/rutin/ayar verileri `finally` ile geri yüklendi; geri yükleme doğrulandı.

Tekrarlama: `python3 scripts/smoke_escalation.py --serial emulator-5554`. Bu test yalnız emülatör kimliği ve `ro.kernel.qemu=1` doğrulandıktan sonra çalışır; `su 0` destekleyen, sesi kapalı test emülatörü gerekir. Kurulu APK ve widget bekler, gerçek telefonda çalışmayı reddeder. Ham kayıtlar `/private/tmp/sade-tools/escalation-v060/` altında tutuldu.
