# Malatya Deprem Bildirim Sistemi

AFAD'ın yayımladığı deprem kayıtlarını düzenli aralıklarla kontrol eden, **Malatya merkezine uzaklık, büyüklük ve olay zamanı** koşullarına uyan olayları Telegram üzerinden bildirmek için geliştirilen Java / Spring Boot uygulaması.

Uygulama Google Cloud Run üzerinde çalışır. Cloud Scheduler, kimliği doğrulanmış HTTP istekleriyle kontrolü başlatır; Firestore bildirim durumlarını ve çalışma özetlerini saklar. Bilgisayarın açık kalması gerekmez.

> Bu proje kişisel bir bilgilendirme aracıdır; deprem tahmini veya erken uyarı sistemi değildir. AFAD kaydı yayımlandıktan sonra işlem yapar. Mesafe/büyüklük eşikleri bilimsel hasar tahmini değildir; bildirim gecikebilir veya hiç ulaşmayabilir. Resmî duyuruların yerine kullanılmamalıdır.

## İçindekiler

- [Amaç ve mevcut durum](#amaç-ve-mevcut-durum)
- [Sistem mimarisi](#sistem-mimarisi)
- [Bir kontrol nasıl çalışır?](#bir-kontrol-nasıl-çalışır)
- [Teknolojiler ve tercih nedenleri](#teknolojiler-ve-tercih-nedenleri)
- [Malatya bildirim kuralları](#malatya-bildirim-kuralları)
- [Tekrarlı bildirimleri engelleme](#tekrarlı-bildirimleri-engelleme)
- [Firestore veri modeli](#firestore-veri-modeli)
- [Kod ve dosya düzeni](#kod-ve-dosya-düzeni)
- [Yerel kurulum](#yerel-kurulum)
- [Yapılandırma ve profiller](#yapılandırma-ve-profiller)
- [HTTP endpointleri ve sonuçlar](#http-endpointleri-ve-sonuçlar)
- [Testler ve kalite kontrolü](#testler-ve-kalite-kontrolü)
- [Docker ve deployment](#docker-ve-deployment)
- [IAM, secret ve OIDC güvenliği](#iam-secret-ve-oidc-güvenliği)
- [Telegram mesaj testi](#telegram-mesaj-testi)
- [İzleme ve operasyon](#izleme-ve-operasyon)
- [0 TL maliyet hedefi](#0-tl-maliyet-hedefi)
- [Bilinen sınırlar ve kalan işler](#bilinen-sınırlar-ve-kalan-işler)
- [GitHub'a gönderme](#githuba-gönderme)
- [Ayrıntılı belgeler](#ayrıntılı-belgeler)

## Amaç ve mevcut durum

Her küçük deprem için mesaj göndermek yerine, seçilen bölge ve eşiklere uygun olayları bildirmek amaçlanır. İl adına göre bir liste kullanılmaz; çevre illerdeki olaylar koordinat ve büyüklük koşullarıyla değerlendirilir.

**4 Aralık 2026 itibarıyla gözlemlenen durum:**

| Bileşen / davranış | Durum |
| --- | --- |
| Docker image → Artifact Registry → Cloud Run | Gerçek ortamda deploy edildi |
| Prod profili, runtime hesabı, secret sürüm `2` | Servis yapılandırmasında doğrulandı |
| Minimum `0`, maksimum `1`, request-based billing | Yapılandırıldı ve doğrulandı |
| Yetkisiz health/job çağrısı | HTTP `403` ile reddedildi |
| Yetkili health çağrısı | HTTP `200`, `status: UP` |
| AFAD erişimi | Yeni resmî endpoint üzerinden başarılı |
| Firestore ADC | Uygulamanın yazdığı job belgesi okunarak doğrulandı |
| Scheduler OIDC ve periyodik çalışma | Üç ardışık HTTP `200` ve uygulama completion logları doğrulandı |
| Uygun olay bulunmayan kontrol | Başarılı; mesaj gönderilmiyor |
| Gerçek Telegram teslimi ve canlı idempotency testi | Henüz tamamlanmadı |
| CI/CD, bütçe ve alarmlar | Workflow/scriptler ve GitHub production environment hazır; canlı WIF, alarm teslimi ve deployment kabulü bekliyor |

Bu tablo bir kontrol tarihinin kaydıdır; sürekli erişilebilirlik garantisi değildir. Kanıtlar [ilk deployment](docs/FIRST_DEPLOYMENT.md) ve [Scheduler](docs/SCHEDULER.md) belgelerindedir.

## Sistem mimarisi

```mermaid
flowchart TD
    Scheduler[Cloud Scheduler: dakikada bir POST]
    IAM[Cloud Run IAM: OIDC doğrulama]
    Controller[EarthquakeCheckController]
    Job[EarthquakeCheckService]
    AFAD[AFAD Event Web Service]
    Decision[Mesafe hesabı ve filtreler]
    Firestore[(Firestore)]
    Telegram[Telegram Bot API]
    Chat[Telegram sohbeti]
    Secrets[Secret Manager]
    Logs[Cloud Logging]

    Scheduler -->|OIDC token| IAM
    IAM --> Controller
    Controller --> Job
    Job -->|Son 10 dakikayı sorgula| AFAD
    AFAD -->|JSON deprem kayıtları| Job
    Job --> Decision
    Decision -->|Uygun adaylar| Job
    Job -->|Atomik claim ve durum güncellemeleri: ADC| Firestore
    Job -->|Claim kazanıldıysa mesaj| Telegram
    Telegram --> Chat
    Job -->|Çalışma özeti| Firestore
    Secrets -->|Başlangıçta secret env değerleri| Job
    Job -->|jobId ve sayaçlar| Logs
```

**Çalışma modeli:** Cloud Run bir HTTP servisi barındırır. Scheduler bir istekte bulunur; uygulama o isteğin içinde veri alır, karar verir ve gerekirse mesaj gönderir. Production kontrolünü çalıştıran bir `@Scheduled` döngüsü yoktur. Bu akış request-based CPU tahsisine uygundur.

**Kod mimarisi:** Özellik bazlı paketler içinde controller, servis, istemci ve repository sorumlulukları ayrılmıştır. Domain modeli dış servis DTO'larından ayrıdır. Kalıcılık arabirimlerinin production implementasyonu Firestore'dur. Projede JPA/Hibernate veya SQL veritabanı kullanılmaz.

## Bir kontrol nasıl çalışır?

1. Scheduler, `/internal/jobs/earthquake-check` adresine OIDC token taşıyan `POST` gönderir. Cloud Run token'ı ve Invoker yetkisini kontrol eder.
2. Controller `EarthquakeCheckService` servisini çağırır. Servis bir `jobId` üretir. Aynı JVM'de devam eden job varsa ikinci çağrı `409` alır.
3. Zaman aralığı UTC olarak hesaplanır. Mevcut ayarda son **10 dakika** sorgulanır.
4. `AfadApiClient` JSON yanıtını alır. `AfadEarthquakeProvider` DTO'ları domain nesnelerine dönüştürür, kaynak event ID'sine göre yanıt içi tekrarları ayıklar. Geçersiz olay kayıtları mapper tarafından atlanır.
5. `HaversineDistanceCalculator`, merkez üssü ile referans koordinat arasındaki yaklaşık yüzey mesafesini hesaplar.
6. Filtre zinciri büyüklük, mesafe ve olay yaşını değerlendirir. Adaylar en yeni olay önce olacak şekilde; eşitlikte büyüklük, mesafe ve event ID ile deterministik sıralanır.
7. Her aday için deterministik Firestore belge ID'si üretilir. Transaction ile **atomik claim**, yani o bildirimi gönderme sahipliği alınır. Daha önce gönderilmiş veya başka denemenin sahip olduğu olay atlanır.
8. Mesaj hazırlanır. Gönderimden önce kayıt `SENDING` yapılır; Telegram olumlu yanıt verirse `SENT` yapılır.
9. Telegram sonucunun belirsiz olduğu hatalarda otomatik tekrar gönderimden kaçınılır. Bağlantı koptuğunda ulaşmış bir mesajın yeniden gönderilmesi riski böyle azaltılır.
10. `finally` bloğunda sayaçlar, zamanlar ve sonuç `job_executions` koleksiyonuna yazılmaya çalışılır; JVM içi çalışma kilidi bırakılır.

**Uygun aday yoksa** Telegram çağrısı yapılmaz. Kontrol `SUCCESS` olabilir; `sentCount: 0` tek başına hata değildir.

## Teknolojiler ve tercih nedenleri

| Teknoloji | Nerede ve neden kullanılıyor? |
| --- | --- |
| Java 21 | Tip güvenliği, record veri modelleri ve Java ekosistemi |
| Spring Boot 4.1.0 | Uygulama yaşam döngüsü, dependency injection, yapılandırma ve profiller |
| Spring Web MVC | Scheduler'ın çağırdığı dahili HTTP endpoint |
| WebClient / Reactor Netty | AFAD ve Telegram HTTP iletişimi, bağlantı/yanıt timeout'ları ve hata eşlemesi. Orkestrasyon `.block()` kullanır; tüm sistem reaktif değildir |
| Jackson | Dış servis JSON'larını DTO/domain modellerine dönüştürme |
| Jakarta Bean Validation | Eksik veya geçersiz yapılandırmada erken hata verme |
| Spring Boot Actuator | Health endpoint'i ve container başlangıç kontrolü |
| Maven Wrapper 3.9.16 | Ayrı Maven kurmadan tekrarlanabilir build/test komutları |
| JUnit / Spring Boot Test / yerel mock HTTP sunucuları | Gerçek dış hesaplara bağlanmadan otomatik test |
| Spotless / Google Java Format | `verify` aşamasında tutarlı Java formatı ve LF satır sonları |
| Docker / Eclipse Temurin | JDK ile build, yalnızca JRE ve JAR ile runtime paketleme |
| Artifact Registry | Digest ile sürümlenen Docker image deposu |
| Cloud Run | Yönetilen container, sıfıra ölçeklenme, request-based billing |
| Cloud Scheduler | Lokal bilgisayardan bağımsız periyodik çalışma ve OIDC kimliği |
| Firestore Standard / Native | Atomik transaction, belge bazlı kalıcılık ve bildirim sahipliği |
| Secret Manager | Bot token ve Chat ID'yi kod/image dışında saklama |
| IAM / ADC / OIDC | Uzun ömürlü JSON service account key taşımadan yetkilendirme |
| Cloud Logging | Merkezi request ve uygulama logları |
| Python 3 standart kütüphanesi | İsteğe bağlı operatör Telegram testi; Java uygulamasının runtime bağımlılığı değildir |

Sürümler için [pom.xml](pom.xml), [Maven Wrapper](.mvn/wrapper/maven-wrapper.properties) ve [Dockerfile](Dockerfile) esas alınır. GitHub Actions/WIF akışı ve canlı kurulum gereksinimleri [CI/CD rehberindedir](docs/CI_CD.md).

## Malatya bildirim kuralları

Referans yaklaşık **Malatya şehir merkezi: `38.35, 38.31`**. Kişinin ev koordinatı değildir.

| Büyüklük | Bildirim için en fazla mesafe |
| --- | --- |
| `M < 4.5` | Bildirim yok |
| `4.5 ≤ M < 6.0` | 150 km |
| `6.0 ≤ M < 7.0` | 300 km |
| `M ≥ 7.0` | 400 km |

- Büyüklük ve mesafe sınırlarında eşitlik kabul edilir.
- Diğer filtreleri geçse bile **10 dakikadan eski** veya gelecekte görünen kayıt elenir.
- 275 km uzaktaki `M 7.7` olayı mesafe filtresini geçer; aynı uzaklıktaki `M 5.9` geçmez.
- Derinlik mesajda gösterilir; mevcut filtrede hasar/hissedilme hesabına katılmaz. Zemin ve yapı özellikleri modellenmez.
- 400 km dışındaki büyük olaylar da elenir. Bu tercih, olayın Malatya'yı etkileyemeyeceği anlamına gelmez.
- `distanceBands` tanımlanmazsa sabit `maxDistanceKm` kullanılır. Tanımlanırsa koşulu sağlayan bantların ve taban mesafenin en genişi seçilir.

Runtime ayarları [deploy/cloud-run.env.yaml](deploy/cloud-run.env.yaml), sınır testleri [MagnitudeDistancePolicyTest](src/test/java/com/ec4tes/earthquake/earthquake/filter/MagnitudeDistancePolicyTest.java) içindedir.

## Tekrarlı bildirimleri engelleme

| Koruma | Kapsam |
| --- | --- |
| `AtomicBoolean` job kilidi | Aynı instance'da eşzamanlı kontrolü önler; dağıtık kilit değildir |
| Firestore transaction + deterministik ID | Farklı instance/çağrılar aynı olayı işlese de bildirim sahipliğini atomik seçer |

```mermaid
stateDiagram-v2
    [*] --> PENDING: Atomik claim
    PENDING --> SENDING: claimToken ile gönderimi başlat
    SENDING --> SENT: Telegram başarıyı onayladı
    SENDING --> FAILED: Gönderim sonucu belirsiz
    PENDING --> PENDING: Lease doldu ve gönderim denenmedi
    FAILED --> PENDING: Yalnızca gönderilmediği kesin ve retry zamanı geldi
```

Claim politikası: **2 dakika lease**, **1 dakika retry delay**, **en fazla 3 claim denemesi**. Bu, her HTTP hatasında üç kez mesaj gönderildiği anlamına gelmez. `SENT` tekrar alınmaz; `SENDING` veya `UNKNOWN` sonucu otomatik yeniden gönderilmez. Repository'de `CONFIRMED_NOT_SENT` recovery desteği vardır; mevcut orkestrasyon Telegram exception'larını ihtiyatlı biçimde `UNKNOWN` kaydeder.

Firestore ve Telegram tek ortak transaction içinde değildir. Telegram mesajı kabul edip yanıt kaybolursa veya `SENT` güncellemesi başarısız olursa kesin teslim durumu bilinmeyebilir. **Uçtan uca exactly-once garantisi yoktur.** Bazı belirsiz durumlarda tekrar göndermemek bilinçli bir tercihtir; operatör incelemesi gerekebilir.

## Firestore veri modeli

`prod` profilinde `GoogleCredentials.getApplicationDefault()` kullanılır. Cloud Run'da kimlik, runtime service account'tan gelir; JSON key dosyası kullanılmaz.

| Koleksiyon | Belge ID'si | İçerik |
| --- | --- | --- |
| `notified_earthquakes` | Kaynak event ID'sinden `afad-…`; gerektiğinde SHA-256 | Olay kimliği, büyüklük, durum, claim token, lease, deneme sayısı, delivery outcome ve retry/retention zamanları |
| `job_executions` | Uygulamanın ürettiği UUID `jobId` | Zamanlar, trigger, sonuç, sayaçlar, hata kodu, `expiresAt` |

Duplicate kontrolünde tüm koleksiyon taranmaz; aday başına doğrudan belge/transaction erişimi yapılır. Bot token, Chat ID ve tam mesaj metni bu belgelere yazılmaz.

Job alanları: `startedAt`, `finishedAt`, `trigger`, `status`, `fetchedCount`, `candidateCount`, `notifiedCount`, `skippedCount`, `errorCount`, `errorCode`, `expiresAt`.

Bildirimde 30 günlük, job kaydında 7 günlük `expiresAt` hesaplanır. **Bu alan tek başına belge silmez.** Firestore TTL etkinleştirilmiş değildir; ücretli TTL silmeleri ücretsiz hedef açısından ayrıca değerlendirilmelidir.

Job özeti yazılamazsa `PERSISTENCE_ERROR` ile HTTP `503` döner; önceki asıl işleme hatası varsa korunur. Kilit her durumda açılır. Production smoke testte Firestore belgesi ayrıca kontrol edilmelidir.

[Firestore tasarım belgesi](docs/FIRESTORE_DATA_MODEL.md) ilk tasarımı içerir. Güncel davranış için bu bölüm ve [implementasyon](src/main/java/com/ec4tes/earthquake/persistence/firestore) esas alınmalıdır; eski belgedeki her plan uygulanmış değildir.

## Kod ve dosya düzeni

```text
src/main/java/com/ec4tes/earthquake/
├── config/                    # Properties, HTTP client ve zaman bean'leri
├── client/
│   ├── afad/                  # API, DTO, mapper ve exception'lar
│   └── telegram/              # API, HTML kaçış, DTO ve exception'lar
├── earthquake/
│   ├── domain/                # Earthquake ve kaynak modeli
│   ├── filter/                # Büyüklük, mesafe, zaman filtreleri
│   └── service/               # Provider arabirimi ve Haversine
├── notification/
│   ├── domain/                # Aday ve karar sonucu
│   ├── formatter/             # Türkçe mesaj hazırlama
│   ├── repository/            # Arabirim, claim ve durum modelleri
│   └── service/               # Karar motoru ve belge ID üretimi
├── job/
│   ├── web/                   # POST endpoint ve hata yanıtları
│   ├── service/               # Uçtan uca orkestrasyon
│   ├── domain/                # API sonuç modeli
│   └── repository/            # Job execution arabirimi ve modelleri
└── persistence/
    ├── firestore/             # Repository implementasyonları
    │   └── config/            # ADC client ve Firestore properties
    └── NoOpJobExecutionRepository.java

src/test/                      # Unit, mock HTTP ve emulator testleri
deploy/cloud-run.env.yaml       # Secret içermeyen production ayarları
scripts/                       # Build/push, container ve Telegram araçları
docs/                          # Tasarım, deployment ve operasyon belgeleri
Dockerfile                     # Çok aşamalı build
.dockerignore                  # Build context için izinli dosya listesi
.github/                       # Issue/PR şablonları ve test/deployment workflow'u
```

`scheduler`, `monitoring`, `common` ve bazı eski persistence paketleri yalnızca `package-info.java` içerir. Bu klasörler bağımsız çalışan scheduler/monitoring servisi veya JPA katmanı olduğu anlamına gelmez.

## Yerel kurulum

### Gereksinimler

- JDK 21; `java -version` ve `JAVA_HOME` doğru JDK'yı göstermeli.
- Git; ayrı Maven kurulumuna gerek yok.
- Container işlemleri için Docker, bulut işlemleri için yetkili `gcloud` veya Cloud Shell.
- Telegram operatör scripti için Python 3.10+; ek `pip` paketi gerekmez.

```bash
git clone https://github.com/ec4tes/earthquake-notification-system.git
cd earthquake-notification-system
```

### Build ve test

Windows PowerShell:

```powershell
.\mvnw.cmd clean verify
```

Linux / macOS:

```bash
chmod +x mvnw
./mvnw clean verify
```

`verify`, Java testlerini ve Spotless kontrolünü çalıştırır. JAR `target/` altında oluşur.

### Secret gerektirmeyen health kontrolü

PowerShell:

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=test"
```

Bash:

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=test
```

İkinci terminal:

```bash
curl http://localhost:8080/actuator/health
```

Test profili varsayılan olarak dummy Telegram bilgileri, lokal AFAD adresi ve kapalı Firestore kullanır. Bu bir **health/startup kontrolüdür**. Mock AFAD sunucusu yokken job endpoint'inin başarılı olması beklenmez; bu profil gerçek bildirim denemek için kullanılmamalıdır.

### Environment ve local profil

`.env.example` değişken listesidir. `.env` oluşturmak Spring Boot'un dosyayı kendiliğinden okumasını sağlamaz; ayarları IDE Run Configuration veya terminal environment üzerinden vermek gerekir. `.env` Git tarafından dışlanır.

`local` profilinde Firestore kapalıdır. Gerçek aday oluşursa kalıcı duplicate koruması olmadan gönderim yapılmaz; servis hata verir. Tam akış için ayrı geliştirme ortamı ve açıkça yapılandırılmış persistence kullanılmalıdır. Production Firestore'a erişim otomatik test kurulumunun parçası değildir.

## Yapılandırma ve profiller

| Değişken | Prod değeri / kaynak | Görevi |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | `prod` | Production Firestore bean'lerini açar |
| `PORT` | Cloud Run: `8080` | HTTP portu; yerelde varsayılan 8080 |
| `GOOGLE_CLOUD_PROJECT` | `earthquake-notification-516615` | Firestore proje ID'si |
| `AFAD_BASE_URL` | `https://servisnet.afad.gov.tr/apigateway/deprem` | İstemci buna `/apiv2/event/filter` ekler |
| `TELEGRAM_BOT_TOKEN` | `telegram-bot-token:2` secret'ı | Bot kimliği |
| `TELEGRAM_CHAT_ID` | `telegram-chat-id:2` secret'ı | Hedef sohbet |
| `EARTHQUAKE_FILTER_LATITUDE` | `38.35` | Referans enlem |
| `EARTHQUAKE_FILTER_LONGITUDE` | `38.31` | Referans boylam |
| `EARTHQUAKE_FILTER_MIN_MAGNITUDE` | `4.5` | Minimum büyüklük |
| `EARTHQUAKE_FILTER_MAX_DISTANCE_KM` | `150` | Taban mesafe |
| `EARTHQUAKE_FILTER_MAX_EVENT_AGE_MINUTES` | `10` | AFAD sorgu aralığı ve olay yaşı |
| `APP_EARTHQUAKE_FILTER_DISTANCEBANDS_0_MINMAGNITUDE` | `6.0` | İlk genişletilmiş bant başlangıcı |
| `APP_EARTHQUAKE_FILTER_DISTANCEBANDS_0_MAXDISTANCEKM` | `300` | İlk bant mesafesi |
| `APP_EARTHQUAKE_FILTER_DISTANCEBANDS_1_MINMAGNITUDE` | `7.0` | İkinci bant başlangıcı |
| `APP_EARTHQUAKE_FILTER_DISTANCEBANDS_1_MAXDISTANCEKM` | `400` | İkinci bant mesafesi |
| `HTTP_CONNECTION_TIMEOUT` | `2s` | Bağlantı kurulma sınırı |
| `HTTP_READ_TIMEOUT` | `10s` | Dış HTTP yanıt timeout'u; tüm job için mutlak sınır değildir |
| `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE` | `health` | Prod Actuator kapsamı |
| `MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS` | `never` | Health ayrıntılarını gizler |

`app.firestore.operation-timeout` prod profilinde `5s`; HTTP ayarlarından ayrıdır. Properties ve Bean Validation, ayarları uygulama başlarken doğrular. Mesafe bandı environment adlarının liste binding'i test edilmiştir.

| Profil | Firestore | Kullanım |
| --- | --- | --- |
| Varsayılan | Kapalı | Gerekli env değerleri yine sağlanmalı |
| `local` | Kapalı | Yerel geliştirme |
| `test` | Kapalı | Test varsayılanları / kontrollü fixture'lar |
| `prod` | Açık, ADC | Cloud Run runtime kimliğiyle gerçek kalıcılık |

**AFAD adres değişikliği:** Eski `deprem.afad.gov.tr/apiv2/event/filter` adresi `302` döndürüyor. İstemci redirect izlemiyor; yeni base URL doğrudan kullanılmalı. AFAD zamanları UTC; Telegram'da gösterim `Europe/Istanbul` saatidir. [AFAD resmî servis belgesi](https://deprem.afad.gov.tr/event-service)

## HTTP endpointleri ve sonuçlar

| Method / yol | Davranış |
| --- | --- |
| `GET /actuator/health` | Health durumu; production'da Cloud Run IAM korumasında |
| `POST /internal/jobs/earthquake-check` | Body gerektirmeyen tek kontrol; uygun aday varsa gerçek mesaj gönderebilir |

Başarılı yanıt örneği:

```json
{
  "jobId": "e2f0ca91-b01a-415e-b9d2-6b19b79ac0c8",
  "status": "SUCCESS",
  "foundCount": 0,
  "eligibleCount": 0,
  "sentCount": 0,
  "skippedCount": 0,
  "failedCount": 0
}
```

`foundCount` işlenebilir AFAD kayıtlarını, `eligibleCount` filtreleri geçenleri, `sentCount` gönderimi onaylanıp kalıcı durumu güncellenenleri, `skippedCount` claim alınamayanları, `failedCount` Telegram gönderim hatası sayılan adayları gösterir. `foundCount` ham HTTP dizisinin uzunluğuyla aynı olmayabilir; geçersiz/tekrarlı olaylar ayıklanır.

| Sonuç | Anlamı |
| --- | --- |
| HTTP `200`, `SUCCESS` | Kontrol tamamlandı; sıfır aday normaldir |
| HTTP `200`, `PARTIAL` | Bazı Telegram gönderimleri başarısız/belirsiz; Scheduler HTTP 200 nedeniyle başarılı sayar |
| HTTP `409` | Aynı instance'da başka kontrol sürüyor |
| HTTP `502`, `AFAD_SERVICE_ERROR` | AFAD istemci hatası; tek başına timeout/HTTP/parse ayrımını göstermez |
| HTTP `403` | Cloud Run IAM isteği uygulamaya ulaşmadan reddedebilir |

Health `UP`, AFAD/Telegram'a gerçek çağrı veya Firestore'a yazma yapıldığını kanıtlamaz. Bu entegrasyonlar ayrı test edilir.

## Testler ve kalite kontrolü

Testler domain doğrulaması, Haversine, filtre sınırları, DTO mapping, mesaj formatı, HTTP hata/timeout davranışı, orkestrasyon ve Firestore claim/durum geçişlerini kapsar. AFAD/Telegram entegrasyon testleri lokal mock HTTP kullanır; gerçek Telegram mesajı göndermez.

```powershell
.\mvnw.cmd clean verify
python -m unittest discover -s scripts/tests -v
```

Biçim düzeltmek gerekiyorsa `.\mvnw.cmd spotless:apply` çalıştırıp `verify` tekrar edilir. Bash'te Maven karşılığı `./mvnw`'dır.

**5 Aralık 2026 doğrulaması:** Firestore Emulator dahil genişletilmiş Java test paketi ve kritik sınıf kapsama eşikleri çalıştırıldı. Raporlar `target/surefire-reports/` ve `target/site/jacoco/` altındadır. Python testleri Telegram aracı, deployment trafik koruması ve monitoring planını dış servis çağrısı yapmadan doğrular. Güncel kesin test sayısı ilgili CI raporundan okunur.

Firestore eşzamanlılık testleri yalnızca `FIRESTORE_EMULATOR_HOST=127.0.0.1:8080` olduğunda çalışır; `demo-earthquake-notification` kullanır. Emulator'ü bu adreste ayrı başlattıktan sonra:

```powershell
$env:FIRESTORE_EMULATOR_HOST = '127.0.0.1:8080'
.\mvnw.cmd "-Dtest=FirestoreClaimConcurrencyIntegrationTest" test
Remove-Item Env:FIRESTORE_EMULATOR_HOST
```

Emulator portu uygulamanın varsayılan portuyla çakışır; birlikte çalışacaksa uygulama portunu değiştirin. CI emulator testlerinin atlanmadığını kontrol eder. Filtre/Haversine/karar motoru için sınıf başına %90 line / %80 branch, orkestrasyon için %85 line / %70 branch alt sınırı uygulanır. Ayrıntılar [CI/CD rehberindedir](docs/CI_CD.md).

## Docker ve deployment

### Container yapısı

[Dockerfile](Dockerfile), digest'i sabit Temurin 21 JDK ile `clean verify` çalıştırır. İkinci aşamada JRE ve uygulama JAR'ı bulunur. Runtime UID/GID `10001`; kaynak kod ve Maven cache runtime katmanına taşınmaz.

JVM heap üst sınırı RAM'in `%60`'ıdır; native bellek ve thread'lere alan bırakılır. `.dockerignore` izinli girdiler yaklaşımıyla credential dosyalarını build context dışında tutar. Token hiçbir `ARG`, `ENV` veya build komutuna yazılmaz.

```powershell
docker build --platform linux/amd64 -t earthquake-notification:local .
.\scripts\Test-Container.ps1 -Image earthquake-notification:local
```

Smoke scripti test profiliyle 1 CPU / 512 MiB container açar, özel port/health/UID kontrollerini yapar, sonunda kendi oluşturduğu container'ı kaldırır. [Container rehberi](docs/CONTAINER.md)

### Mevcut GCP kaynakları

| Kaynak | Değer |
| --- | --- |
| Proje / bölge | `earthquake-notification-516615` / `europe-west1` |
| Cloud Run servisi | `earthquake-notification` |
| Son doğrulanan revision | `earthquake-notification-00002-ppm` |
| Artifact Registry repository | `earthquake-notification` |
| Firestore | `(default)`, Standard / Native |
| Scheduler job | `earthquake-check` |
| Secret adları | `telegram-bot-token`, `telegram-chat-id` |

Kaynak adları ve image digest'leri credential değildir; gerçek secret değerleri repoya yazılmaz. Farklı projeye kurarken bu isimler, IAM kimlikleri ve `deploy/cloud-run.env.yaml` içindeki proje değeri uyarlanır.

### Build → push → deploy

1. Testleri geçir. Kaynakları [GCP rehberine](docs/GOOGLE_CLOUD_SETUP.md) göre hazırla; mevcut kaynakları tekrar oluşturma.
2. Runtime/deployer hesaplarını ve secret erişimini [IAM rehberine](docs/SECRETS_AND_IAM.md) göre kur.
3. Image build/push yap. `scripts/cloud-shell-build-push.sh`, test içeren Docker build'i çalıştırır ve registry digest'ini `image-reference.txt` dosyasına kaydeder.
4. Tag yerine **digest** ile deploy et; secret'ları sayısal sürüme bağla.
5. Health, anonim erişim, job sonucu ve Firestore belgesini kontrol et.
6. Scheduler'ı ayrı kimlik ve OIDC ile bağla; sonucu iki servisin loglarından doğrula.

Cloud Shell'e ZIP gerekiyorsa `scripts/New-CloudShellBundle.ps1`, `target/earthquake-cloud-run-malatya.zip` ve içinde SHA-256 manifesti üretir. Eski ZIP kendiliğinden güncellenmez; kaynak/env değiştiğinde yeniden üretin. Eski AFAD adresini içeren önceki paketten tekrar deploy etmeyin.

Docker daemon push bağlantısı başarısız olup terminal erişimi çalışıyorsa `scripts/cloud-shell-push-crane.sh` mevcut image'ı checksum doğrulamalı `crane` ile yükleyen alternatiftir. Her deployment'ta çalıştırılması gerekmez.

### Deployment örneği — Cloud Shell / Bash

Aşağıdaki komut mevcut projeye göredir. Güncel environment dosyası ve başarılı push'ın `image-reference.txt` çıktısı kullanılmalıdır. GitHub'a push etmek şu an production'ı otomatik güncellemez.

```bash
PROJECT_ID=earthquake-notification-516615
IMAGE=$(tr -d '\r\n' < image-reference.txt)

gcloud run deploy earthquake-notification \
  --project="$PROJECT_ID" --region=europe-west1 \
  --image="$IMAGE" \
  --service-account="earthquake-runtime@${PROJECT_ID}.iam.gserviceaccount.com" \
  --env-vars-file=deploy/cloud-run.env.yaml \
  --set-secrets='TELEGRAM_BOT_TOKEN=telegram-bot-token:2,TELEGRAM_CHAT_ID=telegram-chat-id:2' \
  --min=0 --max=1 --min-instances=0 --max-instances=1 \
  --cpu=1 --memory=512Mi --cpu-throttling --no-cpu-boost \
  --concurrency=1 --timeout=120s --execution-environment=gen2 --port=8080 \
  --no-allow-unauthenticated --invoker-iam-check \
  --startup-probe='httpGet.path=/actuator/health,httpGet.port=8080,periodSeconds=5,timeoutSeconds=3,failureThreshold=24'
```

Minimum 0 sürekli sıcak instance zorunluluğunu kaldırır. Maksimum 1 maliyet/eşzamanlılık korumasıdır; parasal harcama sınırı veya tek başına duplicate garantisi değildir. Gen2, 1 CPU / 512 MiB ilk doğrulanan başlangıç ayarlarıdır.

İlk deployment'ta instance başlangıcından başarılı probe'a yaklaşık **20,55 saniye**, Spring Boot başlangıcında **15,188 saniye** gözlemlendi. Sonraki Scheduler istekleri **0,31–0,39 saniye** sürdü. Bunlar farklı ölçümlerdir; sürekli performans garantisi değildir.

## IAM, secret ve OIDC güvenliği

| Kimlik | Rol | Kapsam |
| --- | --- | --- |
| `earthquake-runtime` | `roles/datastore.user` | Uygulama projesi |
| `earthquake-runtime` | `roles/secretmanager.secretAccessor` | Yalnızca iki Telegram secret'ı |
| `earthquake-deployer` | `roles/artifactregistry.writer` | İlgili repository |
| `earthquake-deployer` | `roles/iam.serviceAccountUser` | Yalnızca runtime hesabı |
| `earthquake-deployer` | `roles/run.developer` | Yalnızca ilgili Cloud Run servisi |
| `earthquake-scheduler` | `roles/run.invoker` | Yalnızca ilgili Cloud Run servisi |

Scheduler hesabı, Google'ın yönettiği Cloud Scheduler **service agent** hesabından ayrıdır. İlk deployment operatör hesabıyla yapıldı; GitHub WIF bağlantısı [kurulum scriptiyle](scripts/setup-github-wif.sh) hazırlanır. Deployer'ın aday health kontrolü için yalnızca hedef serviste Invoker izni gerekir.

Hedef `SERVICE_URL/internal/jobs/earthquake-check`; OIDC audience **yalnızca `SERVICE_URL`** olur. Statik token query parametresinde taşınmaz. Cloud Run IAM bütün servisi korur; uygulama içinde ayrıca JWT doğrulayan Spring Security katmanı yoktur. Başka barındırma ortamında eşdeğer erişim koruması ayrıca kurulmalıdır.

Secret'lar sayısal sürüm `2`'ye sabittir. Eski sürüm `1`'ler disabled; disabled olmak silinmek veya maliyet hesabından düşmek değildir. Sızan bot token BotFather'dan iptal edilir, yeni değer Secret Manager'a yeni sürüm olarak eklenir ve servis o sürüme geçirilir.

## Telegram mesaj testi

Önce Telegram'da botla sohbeti başlatın (`/start`). Hedefin `telegram-chat-id` ile eşleştiğinden emin olun. Token/Chat ID'yi komut argümanlarına, README'ye veya ekran görüntülerine yazmayın.

[scripts/test_telegram.py](scripts/test_telegram.py), **tek ve açıkça TEST olarak işaretli mesaj** gönderir. Varsayılan önizleme secret okumaz ve ağ isteği yapmaz.

Cloud Shell'de güncel repo kökünde:

```bash
# Önizleme; mesaj göndermez.
python3 scripts/test_telegram.py --project earthquake-notification-516615

# Yalnızca testi yapmak istediğinde: tek gerçek TEST mesajı.
python3 scripts/test_telegram.py --project earthquake-notification-516615 --secret-version 2 --send
```

Script değerleri Secret Manager'dan belleğe alır, HTTPS POST yapar ve yalnızca test ID / mesaj ID yazdırır. Otomatik retry veya redirect takibi yapmaz. Timeout'ta mesaj ulaşmış olabilir; yeniden çalıştırmadan önce sohbeti kontrol edin. Her çalıştırma ayrı test mesajıdır.

Bu test bot token, Chat ID ve Telegram teslimini **operatörün Cloud Shell ortamından** kontrol eder. Cloud Run'ın Telegram'a erişimini, Java formatter/client'ı veya Firestore idempotency akışını tek başına kanıtlamaz. Production AFAD akışına sahte deprem ekleyen test endpoint'i yoktur.

Dosya yükleme, hata açıklamaları ve test kapsamı: [Telegram test rehberi](docs/TELEGRAM_TEST.md).

## İzleme ve operasyon

Scheduler dakikada bir (`* * * * *`), `Europe/Istanbul` saat diliminde çalışır; attempt deadline 150 saniyedir. İlk kurulumda 1 retry vardı. Bu sürüm sınırlı AFAD retry kullandığından hedef Scheduler retry sayısı 0'dır; [güncelleme komutu](docs/RELIABILITY.md) uygulanıp doğrulanmalıdır. Tam 60 saniye arayla kesin teslim garantisi yoktur.

Salt okunur durum kontrolü:

```bash
gcloud scheduler jobs describe earthquake-check \
  --project=earthquake-notification-516615 --location=europe-west1 \
  --format='yaml(state,status,lastAttemptTime,scheduleTime)'

gcloud logging read \
  'resource.type="cloud_run_revision" AND resource.labels.service_name="earthquake-notification" AND httpRequest.userAgent:"Google-Cloud-Scheduler"' \
  --project=earthquake-notification-516615 --freshness=1h --limit=10 \
  --format='table(timestamp,httpRequest.status,httpRequest.latency)'
```

Production JSON loglarında `jobId`, `event`, `outcome`, `durationMs` ve sayaçlar bulunur. Job iş parçacığında MDC correlation kullanılır; secret değerleri maskelenir. Scheduler header'ı trigger=SCHEDULED etiketi üretir; yetkilendirme Cloud Run IAM tarafından yapılır. [Log/health politikası](docs/RELIABILITY.md) ve [runbook](docs/OPERATIONS.md) ayrı belgelerdedir.

Periyodik çağrıları durdurma / devam ettirme:

```bash
gcloud scheduler jobs pause earthquake-check \
  --project=earthquake-notification-516615 --location=europe-west1

# Yalnızca tekrar çalışmasını istediğinde:
gcloud scheduler jobs resume earthquake-check \
  --project=earthquake-notification-516615 --location=europe-west1
```

Pause, sürmekte olan isteği veya manuel çağrıları iptal etmez; verileri silmez ve tüm maliyetleri kesen anahtar değildir.

Rollback öncesi revision'ın image, environment ve secret sürümleri incelenmelidir. İlk `00001-mvw` eski AFAD adresini içerir; ona dönmeyin. [Rollback/rotasyon runbook'u](docs/OPERATIONS.md) hazırdır; 24 saat gözlem ayrıca yapılmalıdır.

## 0 TL maliyet hedefi

Hedef ücretsiz kotalarda kalmaktır; **billing açık GCP projesinde sınırsız ücretsiz kullanım garantisi yoktur**. Min 0 / max 1 yeterli değildir; ağ çıkışı, depolama, secret erişimi ve diğer projelerin kota tüketimi hesaba katılır.

| Kalem | Kontrol noktası |
| --- | --- |
| Cloud Run | Request-based, 1 CPU / 512 MiB, min 0 / max 1; ücretsiz compute/request kotası billing hesabında paylaşılır |
| Scheduler | Bir job; 30 günde yaklaşık 43.200 planlı çağrı. Ücretsiz 3 job kotası billing hesabı bazındadır |
| Firestore | Günde yaklaşık 1.440 job özeti + aday işlemleri. `expiresAt` silme yapmadığından saklama büyür |
| Artifact Registry | 0,5 GiB-ay ücretsiz storage; biriken image'lar ve diğer projeler kontrol edilmeli |
| Secret Manager | 6 aktif sürüm / 10.000 aylık erişim ücretsiz; disabled sürümler de aktif hesabına girer |
| İnternet çıkışı | Cloud Run ücretsiz ağ kotasının Kuzey Amerika koşulu vardır; Avrupa'dan AFAD/Telegram trafiği kesin ücretsiz sayılmaz |
| TTL, yedekleme, tarama | Ücret doğurabilen ek özellikler otomatik etkinleştirilmez |

Alert-only bütçe uyarıları harcamayı kendiliğinden durdurmaz. Maliyet raporu, image boyutu, cleanup politikası ve bütçe uyarıları henüz sonlandırılmadı. Ekranda 0 TL görünmesi tüm kullanımın rapora yansıdığı anlamına gelmeyebilir.

Güncel koşullar: [Cloud Run](https://cloud.google.com/run/pricing), [Scheduler](https://cloud.google.com/scheduler/pricing), [Firestore](https://cloud.google.com/firestore/pricing), [Artifact Registry](https://cloud.google.com/artifact-registry/pricing), [Secret Manager](https://cloud.google.com/secret-manager/pricing). Projeye özel değerlendirme [GCP rehberinde](docs/GOOGLE_CLOUD_SETUP.md).

## Bilinen sınırlar ve kalan işler

- AFAD/Telegram ve ağın erişilebilirliği kontrolümüz dışındadır. Son 10 dakikalık pencere, daha uzun kesintilerin ardından eski olayların otomatik telafisi anlamına gelmez.
- Gerçek Telegram teslimi ve canlı aday üzerinde tekrar/claim testi henüz tamamlanmadı. Boş sonuçlu job bunları kanıtlamaz.
- AFAD en fazla üç toplam denemeyle retry yapar; kalıcı hatalar ve 429 hızlı tekrar edilmez. Scheduler retry=0 geçişi canlı ortamda doğrulanmalıdır.
- Belirsiz Telegram sonucunda otomatik tekrar yapılmaması bazı olaylarda operatör incelemesi gerektirir.
- `PARTIAL` HTTP 200 döner; alarm PARTIAL/UNKNOWN loglarını da izler. Job özeti yazılamazsa 503 döner.
- JSON loglar, yerel metrikler ve sınırlı health hazırdır; canlı alarm/e-posta teslimi doğrulanmalıdır.
- Gerçek Firestore Emulator ile tek gönderim ve belirsiz teslimin tekrar edilmemesi test edilir; canlı production kabulü ayrı adımdır.
- Workflow main'e merge edilip WIF kurulunca başarılı main koşusu deployment başlatır. Environment yalnızca main'e açıktır.
- Bütçe/alarm kurulumu, gerçek maliyet/storage incelemesi ve 24 saat çift bildirim gözlemi bekliyor.

İş takibi: [deployment #26](https://github.com/ec4tes/earthquake-notification-system/issues/26), [OIDC #27](https://github.com/ec4tes/earthquake-notification-system/issues/27), [Scheduler #28](https://github.com/ec4tes/earthquake-notification-system/issues/28), [dayanıklılık #29](https://github.com/ec4tes/earthquake-notification-system/issues/29), [izleme #30](https://github.com/ec4tes/earthquake-notification-system/issues/30), [test #31](https://github.com/ec4tes/earthquake-notification-system/issues/31), [CI/CD #35](https://github.com/ec4tes/earthquake-notification-system/issues/35), [operasyon #37](https://github.com/ec4tes/earthquake-notification-system/issues/37).

## GitHub'a gönderme

İşler ayrı branch'te geliştirilir, test edilir ve `main`e Pull Request ile alınır. Mevcut değişiklikleri koruyarak yeni branch/commit/push komutları [GitHub rehberinde](docs/GITHUB_PUBLISH.md).

Commit biçimi: `feat: ...`, `fix: ...`, `docs: ...`, `test: ...`, `chore: ...`. Bu değişiklik seti yalnızca README değildir; container/deployment, Malatya mesafe bantları, testler ve operatör araçlarını da içerir.

PR öncesi `clean verify`, staged diff ve secret kontrolü yapılır. `.env`, gerçek bot token/Chat ID, JSON service account key, build çıktıları ve ZIP dosyaları commit edilmez. `.gitignore` daha önce takip edilmiş bir secret'ı korumaz; staged içerik ayrıca incelenmelidir.

## Ayrıntılı belgeler

| Belge | İçerik |
| --- | --- |
| [AFAD API](docs/AFAD_API_CONTRACT.md) | Güncel adres ve geçiş notu |
| [Domain](docs/EARTHQUAKE_DOMAIN.md) | Olay modeli ve validation kararları |
| [Kod standartları](docs/CODE_STANDARDS.md) | Kodlama ilkeleri |
| [Firestore tasarımı](docs/FIRESTORE_DATA_MODEL.md) | İlk tasarım; güncel kodla birlikte okunmalı |
| [Container](docs/CONTAINER.md) | Docker, JVM bellek, smoke test |
| [GCP temeli](docs/GOOGLE_CLOUD_SETUP.md) | Proje, API, Firestore, registry, maliyet |
| [Secret / IAM](docs/SECRETS_AND_IAM.md) | Kimlikler, yetkiler ve secret sürümleri |
| [İlk deployment](docs/FIRST_DEPLOYMENT.md) | Digest, revision, startup, Firestore kanıtları |
| [Scheduler](docs/SCHEDULER.md) | OIDC, sıklık, retry, gerçek çağrılar |
| [Telegram testi](docs/TELEGRAM_TEST.md) | Tek TEST mesajı ve test kapsamı |
| [GitHub gönderimi](docs/GITHUB_PUBLISH.md) | Branch, commit, main ile birleştirme, PR |
| [Dayanıklılık ve loglama](docs/RELIABILITY.md) | Retry, güvenli hatalar, JSON log, metrik ve health |
| [CI/CD](docs/CI_CD.md) | WIF, workflow, raporlar ve trafik koruması |
| [Operasyon](docs/OPERATIONS.md) | Bütçe/alarm, rollback, rotasyon ve 24 saat kabul |
