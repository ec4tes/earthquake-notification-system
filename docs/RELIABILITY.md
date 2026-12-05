# Hata yönetimi ve gözlemlenebilirlik

Bu belge #29 ve #30 kapsamındaki uygulama davranışını anlatır. Kodun test edilmesi,
production'a dağıtıldığı veya alarm e-postasının ulaştığı anlamına gelmez.

## Retry sahibi ve zaman sınırları

| İşlem | Politika |
| --- | --- |
| AFAD GET | En fazla 3 toplam deneme; 250 ms taban, exponential backoff, %50 jitter, 1 s üst bekleme |
| Tek AFAD denemesi | Connect + read timeout toplamını aşınca kesilir; production 2 + 10 saniye |
| Retry edilen AFAD hataları | Bağlantı, timeout, HTTP 408/500/502/503/504 |
| AFAD 400/401/403/404, diğer kalıcı cevaplar, bozuk JSON | Aynı çağrıda tekrar edilmez |
| AFAD 429 | Hızlı retry yapılmaz; bir sonraki planlı kontrol beklenir |
| Telegram POST | Otomatik HTTP retry yok; başarı belirsizse UNKNOWN, otomatik yeniden gönderim yok |
| Firestore | SDK'nın sınırlı transaction retry davranışı; repository'de 5 s bekleme sınırı. Ek uygulama retry döngüsü yok |
| Scheduler | Bu sürümün hedef ayarı retry-count=0; bir sonraki dakika yeni kontrol. Önceki canlı ayar 1 idi; operatör güncellemesi gerekir |

Scheduler tüm non-2xx cevapları aynı şekilde ele aldığı için kalıcı hataları tekrar
üretmemesi ve uygulama retry'ını çoğaltmaması amacıyla ek retry kapatılır:

```bash
gcloud scheduler jobs update http earthquake-check \
  --project=earthquake-notification-516615 --location=europe-west1 \
  --max-retry-attempts=0 --max-retry-duration=0s
```

Bir sonraki dakika yeniden AFAD sorgulamak, başarısız aynı mesajı körlemesine tekrar
göndermek değildir: notification claim ve UNKNOWN/SENT kayıtları gönderimi korur.
Telegram API exactly-once teslim/idempotency anahtarı sağlamadığından hem sıfır kayıp
hem sıfır tekrar garantisi verilemez. Bu uygulama belirsiz teslimi operatöre bırakır.

## Güvenli hata yanıtları

| Durum | HTTP | Kod |
| --- | --- | --- |
| Geçersiz request/header | 400 | VALIDATION_ERROR |
| Yanlış HTTP metodu | 405 | METHOD_NOT_ALLOWED |
| Aynı instance'ta çalışan job | 409 | EARTHQUAKE_CHECK_ALREADY_RUNNING |
| AFAD istemci/bağlantı/parse hatası | 502 | AFAD_SERVICE_ERROR |
| AFAD timeout | 504 | UPSTREAM_TIMEOUT |
| AFAD rate limit | 503, Retry-After: 60 | UPSTREAM_RATE_LIMIT |
| Firestore hatası | 503 | PERSISTENCE_ERROR |
| Beklenmeyen hata | 500 | INTERNAL_ERROR |

Yanıtlar sabit mesaj, kod ve timestamp içerir. Exception mesajı, stack trace,
authorization header, bot URL'si ve upstream cevap gövdesi döndürülmez.
Telegram adaylarından biri başarısızsa job PARTIAL dönebilir; HTTP 200 tek başına
tüm bildirimlerin başarılı olduğu anlamına gelmez. Alarm filtresi PARTIAL'i de yakalar.
Job execution kaydı yazılamazsa başarılı cevap verilmez. Önceden oluşmuş asıl hata
ikinci persistence hatasıyla maskelenmez. Her hata yolunda instance kilidi açılır.

## JSON log ve correlation

Production Spring Boot Logstash JSON kullanır. MDC `jobId` iş parçacığında tüm job
boyunca bulunur ve finally içinde önceki bağlama geri yüklenir. Reactor retry içinde
MDC varsayılmaz; HTTP client logları kapalıdır. `X-CloudScheduler: true` yalnızca
trigger=SCHEDULED etiketi üretir, kimlik doğrulama yapmaz; güvenlik Cloud Run IAM'dedir.

Alanlar: `event`, `jobId`, `trigger`, `outcome`, `durationMs`, `found`, `eligible`,
`sent`, `skipped`, `failed`, `errorCode`; notification olaylarında `documentId` ve
`reason`. Sonuçlar SUCCESS, NO_CANDIDATES, PARTIAL, FAILED olarak ayrılır.
`job_finished` süresi job kaydının yazılmasını da kapsar; Firestore started/finished
alanları ise işleme süresini temsil eder.

Secret değerleri loglanmaz. JSON customizer ayrıca Cloud Run environment'taki token
ve Chat ID değerlerini, Bearer değerlerini ve bot URL parçalarını maskeler. Stack
trace JSON'dan çıkarılır. Maskeyi bir loglama izni olarak değerlendirmeyin.

Micrometer sayaçları: `earthquake.jobs`, `earthquake.notifications`;
timer: `earthquake.job.duration`. Label'lar sabit outcome değerleridir, jobId label
değildir. Bunlar instance belleğindedir, restart'ta sıfırlanır. Ücretli custom metric
exporter kurulmaz. Kalıcı operasyon kaydı Cloud Logging ve Firestore'dur.

## Health

Production sadece `/actuator/health` açar; detaylar ve bileşenler gösterilmez. Endpoint
servis IAM korumasındadır. Probe her seferinde AFAD, Telegram veya Firestore'a istek
atmaz: sağlayıcı kesintisinin instance restart döngüsü ve ek maliyet üretmesi önlenir.
Dependency durumu son job sonucuyla izlenir. Health UP, dış servislerin sağlıklı veya
son depremin bildirildiği anlamına gelmez.

## Cloud Logging sorguları

Tek job:

```text
resource.type="cloud_run_revision"
resource.labels.service_name="earthquake-notification"
jsonPayload.jobId="JOB_UUID"
```

Son başarılı kontrol (boş aday da başarılı kontroldür):

```bash
gcloud logging read \
  'resource.type="cloud_run_revision" AND resource.labels.service_name="earthquake-notification" AND jsonPayload.event="job_finished" AND (jsonPayload.outcome="SUCCESS" OR jsonPayload.outcome="NO_CANDIDATES")' \
  --project=earthquake-notification-516615 --freshness=1h --order=desc --limit=1 \
  --format='table(timestamp,jsonPayload.jobId,jsonPayload.outcome,jsonPayload.durationMs)'
```

Hata/PARTIAL/Scheduler filtresi: [operations-error.filter](../deploy/operations-error.filter).
Kaynaklar: [Spring Boot logging](https://docs.spring.io/spring-boot/reference/features/logging.html),
[Reactor retry](https://projectreactor.io/docs/core/release/api/reactor/util/retry/RetryBackoffSpec.html).
