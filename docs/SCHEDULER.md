# Cloud Scheduler (Issue 24–25)

**Yeni sürüm notu — 2026-12-05:** Aşağıdaki kayıt ilk deployment'ın kanıtıdır.
Dayanıklılık sürümü AFAD retry'ını uygulamaya alır; Scheduler retry=0 geçiş komutu
[RELIABILITY.md](RELIABILITY.md) içindedir. Yeni controller, Scheduler header'ıyla
trigger=SCHEDULED yazar. Bu değişikliklerin canlı deployment teyidi ayrıca gerekir.

2026-12-04: Scheduler service account ve hedef Cloud Run servisindeki Invoker
binding'i kullanıcı çıktısıyla doğrulandı. Job oluşturuldu ve OIDC ile bir çağrı
başarıyla tamamlandı. Çalışan revision: `earthquake-notification-00002-ppm`.

## Kullanıcı çıktısıyla doğrulanan yapılandırma

- Proje `earthquake-notification-516615`, bölge `europe-west1`.
- Job adı `earthquake-check`; varsa otomatik üzerine yazma, önce incele.
- Cron `* * * * *`, saat dilimi `Europe/Istanbul`.
- POST: Cloud Run `status.url` + `/internal/jobs/earthquake-check`.
- OIDC audience: yalnızca Cloud Run `status.url` (endpoint yolu eklenmez).
  Doğrulanan değer `https://earthquake-notification-jpfxcljsnq-ew.a.run.app`.
- OIDC hesabı: `earthquake-scheduler@earthquake-notification-516615.iam.gserviceaccount.com`.
- Attempt deadline `150s` (Cloud Run request timeout `120s`).
- Retry count `1`, retry duration `0s` (ek süre sınırı yok; deneme sayısı sınırlı),
  min backoff `30s`, max backoff `60s`, max doublings `1`.
- Oluşturma çıktısı `state=ENABLED`, `userUpdateTime=2026-12-04T17:39:59.302675Z`,
  `scheduleTime=2026-12-04T17:40:00Z`. Bu çıktıda `status.code=-1` görülüyor;
  tamamlanan execution sonucu olarak yorumlanmamalı, AttemptFinished logu okunmalı.

Bu job oluşturulduğu anda periyodik çağrılar etkinleşir. Manuel Run now yalnızca
tetiklemeyi başlatır; başarı Cloud Scheduler AttemptFinished ve Cloud Run
request/job loglarından doğrulanmalıdır. İstekler gerçek uygulama akışını
çalıştırır; güncel uygun aday varsa Telegram bildirimi gönderilir.

Dakikada bir sıklık 30 günde yaklaşık 43.200 planlı çağrı demektir; retry ve manuel
çağrılar buna eklenir. Bu sıklık maliyetin sıfır olacağını garanti etmez; gerçek
Cloud Run/Firestore kullanımı ve billing hesabının kotaları izlenmelidir.

## Gerçek çağrı doğrulaması

- Kullanıcının 2026-12-04T17:42:39Z kontrolünde job `ENABLED`, `status={}`,
  `lastAttemptTime=2026-12-04T17:42:14.062031Z` olarak görüldü.
- `AttemptFinished` logu `2026-12-04T17:42:19.211494869Z`, severity `INFO`,
  `URL_CRAWLED. Original HTTP response code number = 200` içeriyor.
  Hedef doğru Cloud Run job URL'si; OIDC Scheduler çağrısı başarılı.
- Job endpoint'ine anonim POST `403` ile reddedildi (kullanıcı çıktısıyla doğrulandı).
- İlk log kontrolünde Scheduler sorgusu boş döndü; Cloud Run'da yalnızca önceki
  curl çağrıları görüldü. Sonraki sorguda yukarıdaki başarı görüldü; job veya IAM
  ayarları değiştirilmedi. İlk kaynak hazırlığı veya log gecikmesiyle uyumludur,
  kesin neden ayrıca ölçülmedi.

## Açık doğrulamalar

- Scheduler tarafından oluşturulan job belgelerinin Firestore'da ayrıca okunması
  (manuel başarılı job'ın ADC yazması daha önce doğrulandı).
- Gerçek notification claim/idempotency ve tekrar denemede çift mesaj olmaması.
- Mevcut controller `runCheck()` çağırdığı için Scheduler çağrısının kayıtlı
  trigger alanı da `MANUAL` olur. Scheduler kaynağını şimdilik Scheduler loglarıyla
  doğrula; uygulama trigger ayrımını sonraki observability çalışmasında düzelt.
- `PARTIAL` sonucu şu an HTTP 200 döner; Scheduler bunu başarılı kabul eder.
  Reliability çalışmasında uygulama ve Scheduler retry politikası birlikte ele
  alınmalıdır. Belirsiz Telegram başarısı otomatik tekrar gönderilmemelidir.

Kaynaklar: [OIDC](https://docs.cloud.google.com/scheduler/docs/http-target-auth),
[job oluşturma](https://docs.cloud.google.com/sdk/gcloud/reference/scheduler/jobs/create/http),
[retry davranışı](https://docs.cloud.google.com/scheduler/docs/configuring/retry-jobs).

İlk job gecikmesi: [Scheduler genel bakış](https://docs.cloud.google.com/scheduler/docs/overview).

## Ardışık periyodik çalışma — 2026-12-04

Kullanıcının `Google-Cloud-Scheduler` user-agent filtreli Cloud Run request
çıktısı ve eşleşen uygulama completion logları:

| UTC istek zamanı | HTTP | Request latency | jobId |
| --- | --- | --- | --- |
| 17:42:14.103069 | 200 | 0.343884720 s | ad55a88d-6046-440d-b9af-3f94fc67e956 |
| 17:43:05.127478 | 200 | 0.309389427 s | be890090-4e91-4689-be1f-5169d6354840 |
| 17:44:04.027508 | 200 | 0.391768026 s | 6fbc03bb-af97-45bc-8f86-23e7728846c3 |

Her üç completion kaydında found/eligible/sent/skipped/failed sayaçları `0`.
Ardışık periyodik çalışma ve boş aday akışı doğrulandı. Latency değerleri bu
isteklerin süresidir; cold-start ölçümü veya sonraki istekler için garanti değildir.
Aynı çıktıda bulunan 17:31:44 hata kaydı eski AFAD adresiyle yapılan manuel
testten kalmıştır; yeni Scheduler çağrılarının hatası değildir.

Bu gözlem gerçek Telegram teslimini, aday olay üzerinde idempotency davranışını,
retry sırasında çift mesaj olmamasını veya 24 saatlik production gözlemini
kanıtlamaz. Bu kabul kontrolleri açık tutulmalıdır.
