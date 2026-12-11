# Malatya Deprem Bildirim Sistemi

Malatya ve çevresindeki depremleri Telegram üzerinden takip etmek için geliştirdiğim bir Java uygulaması. Her dakika AFAD kataloğuna bakıyor, olayın büyüklüğünü ve Malatya'ya uzaklığını değerlendiriyor, koşulları sağlayan olaylar için bildirim gönderiyor.

Uygulama Cloud Run üzerinde çalışıyor. Kontrolleri Cloud Scheduler başlattığı için bilgisayarın açık kalması gerekmiyor. İlk kurulumdaki hedef, sistemi ücretsiz kotalar içinde çalıştırmaktı. Avrupa bölgesinde ölçülen küçük ağ çıkış ücretiyle birlikte maliyet, [maliyet bölümünde](#0-tl-maliyet-hedefi) belgeleniyor.

> Bildirimler AFAD olayı yayımladıktan sonra hazırlanır. Deprem erken uyarısı, hissedilme veya hasar tahmini için resmî kaynakları takip edin.

## Mimari ve çalışma akışı

```mermaid
flowchart LR
    Scheduler["Cloud Scheduler"] -->|OIDC ile POST| Run["Cloud Run · Spring Boot"]
    Run -->|Son 10 dakika| AFAD["AFAD kataloğu"]
    Run -->|Sahiplik ve sonuç kaydı| DB[("Firestore")]
    Run -->|Uygun olay| Telegram["Telegram Bot API"]
    Secrets["Secret Manager"] -->|Bot token ve sohbet kimliği| Run
    Run -->|Job ve istek logları| Logs["Cloud Logging"]
```

1. Scheduler, `POST /internal/jobs/earthquake-check` isteği gönderir. Cloud Run, OIDC token'ını ve çağıran hesabın Invoker yetkisini denetler.
2. `EarthquakeCheckService` bir `jobId` üretir ve son 10 dakikanın olaylarını AFAD'dan UTC zaman aralığıyla ister. AFAD istemcisi yanıtı iç veri modeline çevirir, geçersiz kayıtları atlar ve aynı kaynak kimliğinin tekrarlanmasını önler.
3. Uygulama Haversine formülüyle Malatya merkezine yüzey mesafesini hesaplar. Büyüklük, mesafe ve zaman filtrelerini geçen olayları en yeniden eskiye işler.
4. Her aday için Firestore transaction'ıyla bildirim sahipliği alınır. Sahipliği alan çalışma Telegram mesajını gönderir ve sonucu kaydeder.
5. Çalışma özeti Firestore'a yazılır. Cloud Logging'de aynı `jobId` ile başlangıç, bitiş, süre ve sayaçlar görülebilir. Aday yoksa iş başarıyla tamamlanır ve Telegram çağrısı yapılmaz.

| Bileşen | Projedeki görevi |
| --- | --- |
| Java 21, Spring Boot, Spring MVC | Job endpoint'i, yapılandırma ve iş akışı |
| WebClient, Reactor Netty, Jackson | AFAD ve Telegram HTTP istemcileri, zaman sınırları ve JSON dönüşümü |
| Maven Wrapper, Spotless, JaCoCo | Tekrarlanabilir build, biçim kontrolü ve kapsama eşikleri |
| Docker, Eclipse Temurin, Artifact Registry | Çok aşamalı build, root olmayan JRE çalışma ortamı ve digest ile image dağıtımı |
| Cloud Run, Cloud Scheduler | İstek geldiğinde çalışan container ve OIDC kimlikli dakikalık tetikleyici |
| Firestore, Secret Manager | Bildirim durumunun transaction ile saklanması ve bot bilgilerinin çalışma anında yüklenmesi |
| Cloud Logging, Cloud Monitoring, Actuator | Yapılandırılmış loglar, hata e-postası ve sağlık kontrolü |
| GitHub Actions, Workload Identity Federation | Test, image yayınlama ve anahtarsız production dağıtımı |

Java kaynaklarında `client` dış servisleri, `earthquake` olay modelini ve filtreleri, `notification` bildirim kararını ve mesajı, `job` orkestrasyonu, `persistence/firestore` ise kalıcılığı içerir. Runtime ayarları ve kullanılan bağımlılıklar için ilgili dosyalar. [pom.xml](pom.xml) · [Dockerfile](Dockerfile) · [Production ayarları](deploy/cloud-run.env.yaml)

## Bildirim kuralları

Referans nokta Malatya şehir merkezi (`38.35, 38.31`). Çevre illerdeki olaylar da koordinatlarına göre değerlendirilir.

| AFAD büyüklüğü | En fazla mesafe |
| --- | ---: |
| 4,5 altı | Bildirim gönderilmez |
| 4,5 ≤ M < 6,0 | 150 km |
| 6,0 ≤ M < 7,0 | 300 km |
| 7,0 ve üzeri | 400 km |

Büyüklük alt sınırı ve mesafe üst sınırı dahildir. Örneğin 275 km uzaktaki 7,7 büyüklüğünde bir olay mesafe koşulunu geçer, aynı mesafede 5,9 büyüklüğündeki olay elenir. 10 dakikadan eski veya gelecekte görünen kayıtlar elenir. Derinlik mesajda yer alır. Eşikler `deploy/cloud-run.env.yaml` içinden değiştirilebilir.

### Aynı olayın tekrar işlenmesi

Dakikalık sorguların 10 dakikalık aralıkları örtüşür. Aynı olay birden fazla AFAD yanıtında gelebilir. Uygulama AFAD olay kimliğinden deterministik bir belge ID'si üretir ve sahipliği Firestore transaction'ıyla alır. Aynı instance içindeki ikinci job ayrıca `409` ile reddedilir.

| Kayıt | İçerik |
| --- | --- |
| `notified_earthquakes/{eventId}` | Bildirim durumu, sahiplik token'ı, lease, deneme sayısı ve teslim sonucu |
| `job_executions/{jobId}` | Başlangıç ve bitiş zamanı, tetikleyici, sonuç, olay ve bildirim sayaçları, hata kodu |

Claim 2 dakikalık lease ile başlar. Gönderimden önce kayıt `SENDING`, Telegram onayıyla `SENT` olur. Gönderilmediği kesin olan bir kayıt için repository 1 dakika beklemeyle en fazla 3 claim denemesine izin verir. `SENDING` ve sonucu `UNKNOWN` olan kayıtlar otomatik yeniden gönderilmez. Bağlantı koptuğunda Telegram mesajı kabul etmiş olabilir. Belirsiz kayıtlar sohbet ve loglar üzerinden incelenir.

Job ve bildirim belgelerinde sırasıyla 7 ve 30 günlük `expiresAt` hesaplanır. Otomatik TTL kapalı olduğundan silme ayrı bir işlemdir. Bildirim kayıtları, yeniden işlenebilecek olaylar için tekrar gönderim korumasını taşır.

### Hatalar ve servis sözleşmesi

AFAD GET isteği bağlantı hatası, timeout veya `408/500/502/503/504` için en fazla üç toplam deneme yapar. Denemeler kısa ve değişken aralıklarla ayrılır. Kalıcı 4xx, `429` ve bozuk JSON için hızlı tekrar yapılmaz. Telegram POST otomatik tekrar edilmez. Scheduler ayarı da ilave retry kapalı olacak şekilde tutulur.

| Endpoint / sonuç | Davranış |
| --- | --- |
| `GET /actuator/health` | Uygulama sağlık durumu. Prod'da IAM korumalı ve ayrıntılar kapalı |
| `POST /internal/jobs/earthquake-check` | `200` ve `jobId`, `status`, `foundCount`, `eligibleCount`, `sentCount`, `skippedCount`, `failedCount` |
| Aynı instance'ta çalışan job | `409 EARTHQUAKE_CHECK_ALREADY_RUNNING` |
| AFAD erişim veya yanıt hatası | `502 AFAD_SERVICE_ERROR` |
| AFAD zaman aşımı / rate limit | `504 UPSTREAM_TIMEOUT` / `503 UPSTREAM_RATE_LIMIT` |
| Firestore hatası veya özet yazılamaması | `503 PERSISTENCE_ERROR` |

`PARTIAL` sonuç HTTP 200 dönebilir. Teslim durumu için sonuç ve sayaçlar birlikte okunur. Health probe harici servislere çağrı yapmaz. AFAD, Firestore ve bildirim akışını değerlendirmek için son job sonucu kullanılır.

## Yerelde çalıştırma

JDK 21 ile repo kökünden Maven Wrapper'ı çalıştırın. Container testi için Docker, bulut işlemleri için Cloud Shell veya `gcloud`, operatör scriptleri için Python 3 gerekir.

```bash
./mvnw clean verify
./mvnw spring-boot:run -Dspring-boot.run.profiles=test
```

Windows PowerShell'de karşılıkları:

```powershell
.\mvnw.cmd clean verify
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=test"
```

İkinci terminalden `curl http://localhost:8080/actuator/health` ile kontrol edin. `test` profili örnek Telegram bilgileri, yerel AFAD adresi ve kapalı Firestore kullanır. Uçtan uca testleri fixture sunucuları ve Firestore Emulator ile çalıştırmak için Linux ortamında `bash scripts/ci-verify.sh` komutunu kullanın. Bu komut biçim, birim, HTTP, emulator ve orkestrasyon testlerini çalıştırır, test ve JaCoCo raporlarını `target/` altında üretir. Aynı olayın art arda işlenmesinde tek mesaj ve belirsiz teslimin tekrar edilmemesi emulator testlerinde kapsanır.

| Profil / ayar | Kullanım |
| --- | --- |
| `test` | Yerel başlangıç ve fixture testleri |
| `local` | Geliştirme. Firestore kapalıyken gerçek aday için gönderim sahipliği alınamaz |
| `prod` | Firestore, Cloud Run runtime hesabının Application Default Credentials kimliğini kullanır |
| `AFAD_BASE_URL` | `https://servisnet.afad.gov.tr/apigateway/deprem`. İstemci `/apiv2/event/filter` ekler |
| `TELEGRAM_BOT_TOKEN`, `TELEGRAM_CHAT_ID` | Bot kimliği ve hedef sohbet. Production'da Secret Manager referanslarından gelir |
| `HTTP_CONNECTION_TIMEOUT`, `HTTP_READ_TIMEOUT` | Production'da sırasıyla `2s` ve `10s` |

`.env.example` ayar listesidir. Yerelde değerleri terminal ortamına veya IDE çalıştırma yapılandırmasına verin. AFAD sorguları UTC, Telegram mesajlarındaki gösterim `Europe/Istanbul` kullanır.

## Google Cloud kurulumu ve dağıtım

Mevcut kurulum `earthquake-notification-516615` projesinde, `europe-west1` bölgesinde. Cloud Run servisi ve Docker repository adı `earthquake-notification`, Scheduler görevi `earthquake-check`.

### Kaynaklar ve izinler

1. Billing bağlı projede Cloud Run, Artifact Registry, Cloud Scheduler, Firestore, Secret Manager ve IAM API'lerini etkinleştirin. Aynı bölgede Docker repository ile Standard / Native `(default)` Firestore oluşturun.
2. `earthquake-runtime` hesabına `roles/datastore.user`, iki Telegram secret'ı üzerinde ayrı ayrı `roles/secretmanager.secretAccessor` verin. İlk secret kurulumu için `bash scripts/create-telegram-secrets.sh` değerleri terminalde görünmeden alır.
3. İlk private Cloud Run servisini aşağıdaki ayarlarla oluşturun. Container'ı Docker ile `linux/amd64` için build edin, Artifact Registry'ye yükleyin ve image digest'ini kullanın. Yeni bir projede önce scriptlerdeki proje/bölge değerlerini ve secret sürümlerini o ortama uyarlayın.
4. `earthquake-scheduler` hesabına yalnızca ilgili serviste `roles/run.invoker` verin. Scheduler görevini dakikada bir, `Europe/Istanbul`, `POST`, 150 saniye deadline ve 0 retry ile oluşturun. URL servis kökü + `/internal/jobs/earthquake-check`; token audience değeri servis köküdür.
5. `earthquake-deployer` hesabına repository üzerinde Artifact Registry Writer, runtime hesabında Service Account User, ilgili Cloud Run servisinde Run Developer ve health kontrolü için Run Invoker verin. `scripts/setup-github-wif.sh` GitHub üretim kimliğini deployer hesabına bağlar. WIF koşulu repo ve owner ID, `main`, `production` environment ve workflow yoluyla sınırlıdır. Başka bir repo için bu kimlik bilgilerini ve immutable subject'i uyarlayın.

| Cloud Run ayarı | Değer |
| --- | --- |
| Profil ve port | `prod`, `8080` |
| Kaynaklar | 1 CPU, 512 MiB, request-based billing, min 0 / max 1, eşzamanlılık 1 |
| Zaman sınırı ve probe | 120 s istek timeout'u, HTTP başlangıç kontrolü `/actuator/health` |
| Kimlik | Runtime service account, zorunlu Cloud Run Invoker IAM kontrolü |
| Secret bağlantısı | `telegram-bot-token:2` ve `telegram-chat-id:2` sayısal sürümleri |

İlk private servis için aşağıdaki örnek Cloud Shell'de repo kökünden çalıştırılır. `IMAGE` değerine Artifact Registry'deki tam `@sha256:…` referansını yazın. İlk secret kurulumunda oluşan sürüm `1` ise iki referansı da ona göre ayarlayın.

```bash
PROJECT_ID=earthquake-notification-516615
REGION=europe-west1
IMAGE='ARTIFACT_REGISTRY_IMAGE_DIGEST'

gcloud run deploy earthquake-notification \
  --project="$PROJECT_ID" --region="$REGION" --image="$IMAGE" \
  --no-allow-unauthenticated --invoker-iam-check \
  --service-account="earthquake-runtime@$PROJECT_ID.iam.gserviceaccount.com" \
  --env-vars-file=deploy/cloud-run.env.yaml \
  --set-secrets=TELEGRAM_BOT_TOKEN=telegram-bot-token:2,TELEGRAM_CHAT_ID=telegram-chat-id:2 \
  --min=0 --max=1 --min-instances=0 --max-instances=1 \
  --cpu=1 --memory=512Mi --concurrency=1 --timeout=120s --cpu-throttling \
  --no-cpu-boost --execution-environment=gen2 --port=8080 \
  --startup-probe=httpGet.path=/actuator/health,httpGet.port=8080,periodSeconds=5,timeoutSeconds=3,failureThreshold=24
```

### CI/CD

[Workflow](.github/workflows/ci-cd.yml), PR ve `main` için test ve build çalıştırır. Başarılı `main` koşusunda image yayınlanır. Deploy job için GitHub `production` environment'ında `GCP_PROJECT_ID`, `GCP_REGION`, `GCP_DEPLOYER_SERVICE_ACCOUNT` ve `GCP_WORKLOAD_IDENTITY_PROVIDER` tanımlanır. Telegram değerleri Secret Manager'da kalır.

[Deployment scripti](scripts/deploy_cloud_run.py) mevcut private servise önce trafik almayan bir aday revision çıkarır. CI ayrı bir kısa ömürlü ID token ile adayın health endpoint'ini çağırır. Health `UP` olduktan sonra trafik %100 adaya taşınır ve servis tekrar okunarak sonuç doğrulanır. Trafik geçişi başarısız olursa önceki revision'a dönüş denenir ve sonucu kontrol edilir.

## İzleme ve operasyon

Cloud Logging'de `job_started` ve `job_finished` olaylarını `jobId` ile ilişkilendirin. Sonuçlar `SUCCESS`, `NO_CANDIDATES`, `PARTIAL` ve `FAILED` olarak ayrılır. Son başarılı kontrol için:

```bash
gcloud logging read \
  'resource.type="cloud_run_revision"
   AND resource.labels.service_name="earthquake-notification"
   AND jsonPayload.event="job_finished"
   AND (jsonPayload.outcome="SUCCESS" OR jsonPayload.outcome="NO_CANDIDATES")' \
  --project=earthquake-notification-516615 --freshness=1h --limit=1 \
  --format='table(timestamp,jsonPayload.jobId,jsonPayload.outcome,jsonPayload.durationMs)'
```

Sonuç yoksa önce Scheduler'ın son denemesine, ardından Cloud Run istek hatalarına bakın. Job özetini Firestore'da `job_executions/{jobId}` üzerinden kontrol edin. [Hata filtresi](deploy/operations-error.filter) Cloud Run ve Scheduler hatalarıyla kısmi veya belirsiz teslimleri izler. Micrometer sayaçları ve süre ölçümü instance belleğindedir. Kalıcı kayıt için Cloud Logging ve Firestore kullanılır.

```bash
gcloud scheduler jobs describe earthquake-check \
  --project=earthquake-notification-516615 --location=europe-west1 \
  --format='yaml(state,lastAttemptTime,status,schedule,timeZone,retryConfig)'
```

- **Durdurma ve devam.** Aynı proje ve konumla `gcloud scheduler jobs pause earthquake-check` ve `gcloud scheduler jobs resume earthquake-check` komutlarını kullanın. Pause yeni planlı çağrıları durdurur. Sürmekte olan istek tamamlanabilir.
- **Rollback.** Önceki sağlıklı revision'ın image, config ve secret sürümlerini kontrol edin. `gcloud run services update-traffic earthquake-notification --project=earthquake-notification-516615 --region=europe-west1 --to-revisions=REVISION=100` ile trafiği taşıyın. Ardından health, Scheduler, job logu ve Firestore kaydını kontrol edin.
- **Secret rotasyonu.** Scheduler'ı durdurun, token'ı BotFather'da yenileyin ve Secret Manager'a yeni sürüm ekleyin. Deployment scriptinde ilgili sayısal sürümü güncelleyin. Dağıtım, health ve Telegram teslimi doğrulandıktan sonra Scheduler'ı başlatın. Eski sürümü rollback planını kontrol ettikten sonra devre dışı bırakın.
- **Temizlik.** Süresi dolmuş job kayıtlarını ve artık hiçbir revision'ın kullanmadığı image digest'lerini seçerek temizleyin. Sağlıklı rollback image'ını, yeniden sorgulanabilecek olayların bildirim kayıtlarını ve incelemesi süren `UNKNOWN` kayıtlarını koruyun.

### Telegram teslim testi

Telegram'da botla sohbeti `/start` ile açın. Cloud Shell'de, iki secret sürümüne erişebilen hesapla aşağıdaki komut tek bir TEST mesajı gönderir. `--send` kaldırılırsa komut önizleme yapar.

```bash
python3 scripts/test_telegram.py --project earthquake-notification-516615 \
  --secret-version 2 --send
```

Telegram sohbetinde TEST mesajını ve terminalde mesaj ID'sini kontrol edin. Timeout olursa yeni denemeden önce sohbeti kontrol edin. Bu kontrol bot ve sohbet yapılandırmasını sınar. Olay işleme ve aynı olayın tekrarında gönderim kontrolü emulator testlerinde ayrı çalışır.

## 0 TL maliyet hedefi

Hedef, temel servisleri ücretsiz kotalar içinde tutmak. Mevcut mimaride küçük bir Cloud Run internet çıkış maliyeti kabul ediliyor. **1–9 Aralık 2026 Billing raporunda net 0,02 TL** görüldü. Ücret kalemi `Cloud Run Network Internet Data Transfer Out Europe to Europe`. Aynı kullanım sürerse aylık ağ maliyeti için ilk tahmin **0,10–0,20 TL**. Tahmin kısa bir gözleme dayanıyor. [Maliyet kaydı](https://github.com/ec4tes/earthquake-notification-system/issues/37) · [Cloud Run fiyatlandırması](https://cloud.google.com/run/pricing)

| Kalem | Maliyeti yönetme şekli |
| --- | --- |
| Cloud Run | Request-based çalışma ve sıfıra ölçeklenme. İnternete çıkan trafik ayrıca ölçülür |
| Scheduler | Bir dakikalık tek görev. 30 günde yaklaşık 43.200 planlı çağrı |
| Firestore | Günde yaklaşık 1.440 job özeti ve aday başına gerekli işlemler. Saklama ve toplam okuma/yazma izlenir |
| Artifact Registry | Kullanılan ve rollback için ayrılan digest'ler tutulur. Storage raporu takip edilir |
| Secret Manager ve Logging | Secret sürüm sayısı, erişim sayısı ve log hacmi izlenir |

Aylık **1 TL bütçe** projeye özel ve **%10, %50, %100** eşiklerine bağlı. Hata alarmı e-posta kanalını kullanır. Bütçe uyarısı harcamayı otomatik kesmez. Gerçek net maliyet ve tasarruflar Billing → Reports ekranında proje ve SKU filtresiyle kontrol edilir. Bütçe ve alarm kurulumunu önizlemek için `python3 scripts/configure_monitoring.py --email EPOSTA_ADRESI --budget-amount 1TRY` çalıştırın. Kurulumu uygulamak için `--apply` ekleyin. [Monitoring scripti](scripts/configure_monitoring.py)

## Doğrulama durumu

`main` pipeline'ı WIF ile Cloud Run'a başarıyla dağıtım yaptı. Canlı dakikalık Scheduler çağrıları, yapılandırılmış job logları, e-posta hata alarmı ve Telegram TEST teslimi doğrulandı. Aynı olayın canlı ortamda tekrar bildirilmemesi ile 24 saatlik işletim gözlemi ayrı takip ediliyor. [Production dağıtımı](https://github.com/ec4tes/earthquake-notification-system/actions/runs/48280798870) · [Operasyon takibi](https://github.com/ec4tes/earthquake-notification-system/issues/37)
