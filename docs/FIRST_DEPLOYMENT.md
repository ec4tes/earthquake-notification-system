# İlk Cloud Run deployment (Issue 23 / #26)

Durum: yerel image doğrulandı. Docker push bağlantı hatasından sonra aynı image
Cloud Shell üzerinden crane ile başarıyla yüklendi; kullanıcının paylaştığı
push çıktısında son image index digest'i aşağıdadır. Cloud Shell'deki
`image-reference.txt` ve registry metadata eşleşmesi doğrulandı; ardından ilk
Cloud Run deployment başarıyla tamamlandı. Tamamlanan build, push ve kaynak
oluşturma adımları tekrarlanmamalıdır.

```text
europe-west1-docker.pkg.dev/earthquake-notification-516615/earthquake-notification/earthquake-notification@sha256:81d437b8a295670879954a6836ddb2a052890add3cbf451026e56c7162fdbc96
```

Etiket: `initial-20261203-204211`.

2026-12-04 tarihli kullanıcının Cloud Shell kontrol çıktısında:

- `image-reference.txt` ile Artifact Registry digest'i yukarıdaki değerle eşleşti.
- Billing etkin, Firestore `(default)` Native / `europe-west1` olarak doğrulandı.
- Runtime hesabı ve `roles/datastore.user` rolü doğrulandı.
- İki secret'ın sürüm `2` durumu `ENABLED`; runtime hesabının her iki secret
  üzerinde Secret Accessor rolü doğrulandı. Secret değerleri okunmadı.
- Bölgedeki Cloud Run servis listesi boş; hedef servis describe işlemi
  `Cannot find service` döndürdü. İlk deployment henüz yapılmamış.

İlk deployment ayarları: digest ile mevcut image, `prod`, secret sürüm `2`,
runtime hesabı, servis ve revision min `0` / max `1`, 1 CPU / 512 MiB,
CPU throttling (request-based billing), concurrency `1`, timeout `120s`.
IAM invoker kontrolü açık ve unauthenticated erişim kapalı olmalıdır.
HTTP startup probe `/actuator/health` üzerinde 5 saniyede bir, 3 saniye timeout
ve 24 başarısızlık sınırıyla çalışır. Startup CPU boost kapalı başlangıç ayarıdır.
Kullanıcının 2026-12-04 tarihli deployment çıktısı başarıyla tamamlandı:

- Revision: `earthquake-notification-00001-mvw`.
- Trafik: `%100` bu revision üzerinde.
- URL: `https://earthquake-notification-90915086474.europe-west1.run.app`.

Deployment sonrası kullanıcının Cloud Shell çıktısıyla doğrulandı:

- Anonim `/actuator/health`: HTTP `403`; yetkili istek: HTTP `200`, `status: UP`.
- Prod profili, runtime hesabı ve iki secret'ın sayısal sürüm `2` referansı doğru.
- Servis ve revision maksimum instance `1`; minimum annotation'ları yok
  (varsayılan `0`, deployment komutunda da açıkça `0` verilmişti).
- CPU throttling `true`, startup CPU boost `false`, 1 CPU / 512 MiB,
  concurrency `1`, timeout `120s`, HTTP startup probe doğru.
- Revision Ready; %100 trafik bu revision üzerinde. Servis IAM politikası
  yerel binding içermiyor; anonim test reddediliyor. Kullanıcı hesabı proje
  izinleriyle erişiyor; Scheduler kimliği henüz kurulmadı.

İlk deployment başlangıç ölçümü (UTC, 2026-12-04):

- Instance başlatma logu: `17:26:27.119816Z` (`DEPLOYMENT_ROLLOUT`).
- Spring Boot başlangıcı: `15.188 seconds`, process uptime `18.578 seconds`.
- HTTP startup probe başarısı: `17:26:47.667849Z` (5 deneme).
- Instance başlatma logundan probe başarısına fark: yaklaşık `20.55 saniye`.

Bu ilk deployment instance'ının gözlenen başlangıç süresidir; kullanıcı
isteğinin uçtan uca cold-start gecikmesi veya sonraki başlangıçlar için garanti
değildir. Firestore ADC ile kalıcı job yazması aşağıdaki belgeyle doğrulandı.
`saveExecutionSafely` kayıt hatasını yakaladığından job HTTP `200` sonucu tek
başına Firestore yazmasını kanıtlamaz; `job_executions/{jobId}` kaydı da
kontrol edilmelidir. Uygun aday yoksa notification okuma/claim akışı çalışmaz.

Kaynak: [minimum instance varsayılanı](https://docs.cloud.google.com/run/docs/configuring/min-instances).
IAM, proje ve secret kayıtları için
[Google Cloud kurulumu](GOOGLE_CLOUD_SETUP.md) ve [IAM rehberi](SECRETS_AND_IAM.md).

## Bildirim ayarları

Kullanıcı Malatya'yı ve çevre illerde Malatya'yı etkileyebilecek olayları takip
etmek, küçük depremlerde bildirim almamak istedi. Kullanıcının onayladığı
büyüklüğe göre genişleyen operasyonel filtre:

- Referans: yaklaşık Malatya şehir merkezi, `38.35, 38.31`.
- Büyüklük: en az `4.5` (eşitlik dahil).
- `4.5 <= büyüklük < 6.0`: en fazla `150 km`.
- `6.0 <= büyüklük < 7.0`: en fazla `300 km`.
- `büyüklük >= 7.0`: en fazla `400 km`.
- Mesafe sınırlarında eşitlik kabul edilir; `4.5` altı olaylar elenir.
- Olay yaşı: en fazla `10 dakika`.

Koşullar birlikte uygulanır; il adına göre filtre yoktur. Bu tercihler bilimsel
bir hasar/hissedilme eşiği değildir. Daha uzaktaki büyük olaylar da mesafe filtresi
nedeniyle dışlanır. Derinlik veya yerel zemin etkisi bu filtre tarafından
hesaplanmaz. Sistem AFAD kaydı yayımlandıktan sonra çalışır; erken uyarı sistemi
değildir. [AFAD: büyüklük ve şiddet](https://www.afad.gov.tr/aciklamali-afet-yonetimi-terimleri-sozlugu).

Örneğin 275 km uzaktaki 7.7 büyüklüğünde bir olay mesafe filtresini geçer;
aynı uzaklıktaki 5.9 büyüklüğündeki olay geçmez. Bu eşikler resmi bir etki
modelinden türetilmiş değildir. İsteğe bağlı mesafe bantları tanımlanmayan
ortamlarda önceki sabit yarıçap davranışı korunur. Uygun bantlardan en genişi
seçilir; minimum büyüklük ve olay yaşı filtreleri yine uygulanır.

Gerçek environment dosyası: `deploy/cloud-run.env.yaml`. Telegram değerleri bu
dosyada bulunmaz; Cloud Run'da iki secret'ın `2` sürümüne bağlanacaktır.

## Cloud Shell'e build paketi aktarımı

`scripts/New-CloudShellBundle.ps1` ile üretilen
`target/earthquake-cloud-run-malatya.zip`, yalnızca build girdileri, environment
ayarları, build/push scripti ve SHA-256 manifesti içerir. `.env`, `.git`, yerel
Maven cache, derlenmiş çıktılar ve secret dosyaları pakete alınmaz.

Cloud Shell terminalindeki More (üç nokta) > Upload ile ZIP'i home dizinine yükle.
Ardından Bash terminalinde:

```bash
cd ~
unzip earthquake-cloud-run-malatya.zip -d malatya-deploy-v2
cd malatya-deploy-v2/earthquake-cloud-run
bash build-and-push.sh
```

Script önce dosya hashlerini doğrular, resmi image'larla `clean verify` çalıştıran
Dockerfile'ı build eder ve uygulamanın Artifact Registry repository'sine push
eder. İlk build bağımlılık indirmeleri nedeniyle sürebilir. Çıktının sonundaki
digest içeren image adresi `image-reference.txt` dosyasına da kaydedilir.
Bu script servis oluşturmaz, job çalıştırmaz veya Telegram mesajı göndermez.

Push bağlantı hatasında mevcut Cloud Shell oturumundaki image korunur. Build'i
yeniden başlatmadan ilgili repository'nin en yeni `initial-*` etiketini bulup
`docker push` tekrar denenebilir. Başarıdan sonra registry digest'i
`image-reference.txt` dosyasına yazılmalıdır. Yalnızca bağlantı reddi nedeniyle
IAM rolleri genişletilmemelidir; ağ erişimi ve yetkilendirme hataları ayrı
incelenir.

İki push denemesinde TCP bağlantısı reddedildi. Sonraki Cloud Shell kontrolleri
registry için normal DNS ile ve önceki hatadaki IP'ye sabitlenerek yapılan
HTTPS isteklerinde `401` döndürdü. Bu yalnızca terminalden o anda HTTP erişimini
kanıtlar; önceki Docker hatasının nedenini kanıtlamaz. Docker 29.9.3,
containerd snapshotter, proxy yok ve Unix socket gözlemlendi. Daemon ağ namespace
kimliği okunamadı; journald logları bulunamadı.

Alternatif `scripts/cloud-shell-push-crane.sh`, mevcut image'ı `docker image save`
ile dışa aktarır ve terminalde çalışan resmî `crane v0.22.1` ile yükler.
İndirme SHA-256 doğrulaması yapılır; Docker'ın OCI layout çıktısı varsa doğrudan
kullanılarak index/attestation yapısı korunur. Kod yeniden build edilmez, IAM veya
TLS ayarları değiştirilmez. Mevcut Docker credential helper kullanılır. Bu
yöntem kullanıcının Cloud Shell çıktısına göre başarılı oldu. Son index digest'i
yukarıda kayıtlıdır; ara manifest/blob digest'leri deployment referansı değildir.

Kaynak: [crane push](https://github.com/google/go-containerregistry/blob/v0.22.1/cmd/crane/cmd/push.go).

İlk build/push ve deployment kullanıcının Cloud Shell kimliğiyle yapılır. Sonraki
GitHub Actions deployment'ları ayrı deployer hesabı ve WIF kullanacaktır.

Kaynak: [Cloud Shell dosya aktarımı](https://docs.cloud.google.com/shell/docs/uploading-and-downloading-files).

## Gerçek ortamda bekleyen kabul kontrolleri

İlk manuel job çağrısı 2026-12-04T17:31:45Z tarihinde HTTP `502`,
`AFAD_SERVICE_ERROR` döndürdü. İncelemede eski AFAD endpoint'inin gövdesi boş
HTTP `302` ile yeni adrese yönlendirdiği, yeni endpoint'in aynı istemci başlıkları
ve `limit=1` ile HTTP `200` JSON döndürdüğü yerelden doğrulandı. Uygulama
istemcisinde redirect takibi etkin değil; boş gövde `AfadParseException` olur.
Cloud Run'daki alt exception türü mevcut loglarda ayrıca doğrulanmış değildir.

AFAD'ın resmi servis belgesindeki yeni adres için `AFAD_BASE_URL` değeri
`https://servisnet.afad.gov.tr/apigateway/deprem` olarak düzeltilmiştir;
istemci `/apiv2/event/filter` yolunu bu base path'e ekler. Bu bir environment
düzeltmesidir, image rebuild/push gerektirmez. Kullanıcının Cloud Shell çıktısında
environment güncellemesi başarılı: `earthquake-notification-00002-ppm` revision'ı
%100 trafik alıyor. Ardından job `e2f0ca91-b01a-415e-b9d2-6b19b79ac0c8`
HTTP `200`, `SUCCESS` döndürdü; found/eligible/sent/skipped/failed sayaçları `0`.
Bu çağrı boş aday akışını doğrular; Telegram gönderimi veya notification claim
okuma akışı çalışmamıştır. Kullanıcının Firestore REST GET çıktısında ilgili
`job_executions/e2f0ca91-b01a-415e-b9d2-6b19b79ac0c8` belgesi doğrulandı:

- `status=SUCCESS`, `trigger=MANUAL`, `errorCode=null`; tüm sayaçlar `0`.
- `startedAt=2026-12-04T17:34:57.646193Z`.
- `finishedAt=2026-12-04T17:34:59.672949Z`; job işleme süresi `2.026756 s`.
- `createTime=2026-12-04T17:35:00.999888Z`.
- `expiresAt=2026-12-11T17:34:59.672949Z`; bu alan TTL politikasının etkin
  olduğunu tek başına kanıtlamaz.

Prod yapılandırması runtime ADC kullandığından bu belge uygulamanın gerçek
Firestore yazmasını doğrular. Belgeyi Cloud Shell'den okuma kullanıcı kimliğiyle
yapıldı; runtime notification read/claim akışının testi olarak değerlendirilmez.

Cloud Shell'deki eski ZIP environment dosyası da sonraki deployment'ta adresi
geri almaması için güncellenmelidir. İlk revision eski AFAD adresini içerir;
ona doğrudan trafik rollback'i aynı API hatasını yeniden getirebilir.

Kaynak: [AFAD resmi web servisi](https://deprem.afad.gov.tr/event-service).

- Runtime Firestore notification okuma/claim ve gerçek bildirim akışı henüz test
  edilmedi; job yazma doğrulaması tamamlandı.
- Deployer'ın servis düzeyindeki `roles/run.developer` ataması doğrulandı.
