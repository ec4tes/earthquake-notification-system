# Google Cloud temeli (Issue 21 / #24)

Bu belge hazırlık rehberidir; komutların yazılması bulut kaynaklarının
oluşturulduğu anlamına gelmez. Ön koşul: Issue 20 container doğrulaması.

## Doğrulanan kurulum — 2026-12-03

Kullanıcının Cloud Shell çıktılarıyla doğrulandı:

| Alan | Değer |
| --- | --- |
| Proje ID | `earthquake-notification-516615` |
| Billing | `billingEnabled: true` |
| Bölge | `europe-west1` |
| Firestore | `(default)`, `STANDARD`, `FIRESTORE_NATIVE`, `freeTier: true` |
| Artifact Registry | `earthquake-notification`, Docker repository |
| Image adresi | `europe-west1-docker.pkg.dev/earthquake-notification-516615/earthquake-notification/earthquake-notification` |

Altı API'yi etkinleştiren işlem başarıyla tamamlandı. Runtime ve deployer service
account'ları oluşturuldu; runtime hesabına `roles/datastore.user` verildi.
Secret Manager ve kalan IAM adımları [Issue 22 rehberinde](SECRETS_AND_IAM.md)
izleniyor. 2026-12-04 tarihinde ilk Cloud Run deployment tamamlandı;
`earthquake-notification-00001-mvw` revision'ı %100 trafik alıyor.
Deployment sonrası kontroller [deployment rehberinde](FIRST_DEPLOYMENT.md) izleniyor.

## Proje ve billing — kullanıcı adımı

1. [Google Cloud Console](https://console.cloud.google.com/projectcreate) içinde
   bu uygulamaya özel bir proje oluştur. Önerilen görünen ad:
   `earthquake-notification`. Proje ID'si global olarak benzersiz olmalıdır.
2. Billing ekranından mevcut billing hesabını bu projeye bağla. Hesap seçimi,
   ödeme bilgileri ve proje erişimi kullanıcı kontrolünde kalır.
3. Proje ID'sini kaydet. Proje adı ve proje numarası, proje ID'sinin yerine geçmez.

Önerilen bölge `europe-west1` (Belçika): Cloud Run Tier 1 fiyatlandırması ve
Scheduler desteği vardır. Firestore, Artifact Registry ve Cloud Run aynı bölgede
kurulmalıdır. Bölge, bu rehber uygulanmadan önce kesinleştirilmelidir;
Firestore veritabanının konumu sonradan değiştirilemez.

0 TL bir hedeftir, harcama üst sınırı değildir. Ücretsiz kotalar ve billing
hesabındaki diğer projelerin kullanımı ayrıca kontrol edilmelidir.

### Kullanıcının maliyet önceliği — 2026-12-04

Kullanıcı aylık 0 TL hedefini yeniden vurguladı. Maliyet kontrolü ve bütçe
uyarıları, kontrollü Telegram testi ve sonraki deployment işlerinden önce ele
alınacak. İlave ücretli özellikler otomatik etkinleştirilmeyecek. Mevcut
servisler bu notla durdurulmuş veya değiştirilmiş değildir.

Güncel resmi fiyatlandırma kontrolündeki noktalar:

- Cloud Run request-based ücretsiz compute/request kotaları billing hesabı
  genelinde paylaşılır; min 0/max 1 tek başına parasal harcama sınırı değildir.
- Cloud Run internet çıkışının ücretsiz 1 GiB koşulu Kuzey Amerika ile sınırlı;
  mevcut europe-west1 servisinin AFAD/Telegram internet trafiği için kesin 0 TL
  garantisi verilmemeli. Gerçek ağ SKU kullanım/maliyet raporu kontrol edilmeli.
- Artifact Registry ücretsiz saklama 0.5 GiB-ay/account; mevcut image'ın
  registry boyutu ve aynı billing hesabındaki diğer image'lar henüz ölçülmedi.
- Scheduler billing hesabı başına 3 ücretsiz job; bu projede 1 job doğrulandı,
  hesabın diğer projeleri denetlenmedi.
- Secret Manager ücretsiz 6 aktif sürüm ve ayda 10.000 access işlemi;
  disabled sürümler de aktif sürüm fiyatlandırmasına dahil. Bu projede iki
  enabled v2 ve iki disabled v1 olmak üzere 4 sürüm var.
- Firestore ücretsiz günlük 20.000 write, 50.000 read ve 1 GiB saklama;
  dakikada bir job normalde günde 1.440 execution belgesi yazar. Retry,
  bildirim işlemleri, manuel çağrılar ve indeks alanı ayrıca hesaba katılmalı.
  TTL silmeleri ücretsiz kota kapsamında değil; yalnızca expiresAt alanının
  bulunması bir TTL politikası kurmaz. Ücretsiz kota içinde belge temizleme
  yaklaşımı ayrıca tasarlanmalı.
- Alerts-only bütçe uyarıları harcamayı durdurmaz. Desteklenen servislerdeki
  spend-cap seçeneği ayrı değerlendirilmeden tüm proje için sıfır maliyet
  koruması varmış gibi sunulmamalı.

Kaynaklar: [Cloud Run](https://cloud.google.com/run/pricing),
[Artifact Registry](https://cloud.google.com/artifact-registry/pricing),
[Scheduler](https://cloud.google.com/scheduler/pricing),
[Secret Manager](https://cloud.google.com/secret-manager/pricing),
[Firestore](https://cloud.google.com/firestore/pricing),
[Bütçeler](https://docs.cloud.google.com/billing/docs/how-to/budgets).

## Cloud Shell ile temel kaynaklar

Yerel `gcloud` kurulumu yoksa Console'daki Cloud Shell kullanılabilir.
Aşağıdakiler **Bash** komutlarıdır. Placeholder'ı gerçek proje ID'siyle değiştir:

```bash
export PROJECT_ID='YOUR_PROJECT_ID'
export REGION='europe-west1'
export REPOSITORY='earthquake-notification'

gcloud projects describe "$PROJECT_ID" --format='value(projectId)'
gcloud billing projects describe "$PROJECT_ID"
```

Doğru proje ve `billingEnabled: true` görülmeden devam etme.

```bash
gcloud services enable \
  run.googleapis.com \
  artifactregistry.googleapis.com \
  cloudscheduler.googleapis.com \
  firestore.googleapis.com \
  secretmanager.googleapis.com \
  iam.googleapis.com \
  --project="$PROJECT_ID"

gcloud firestore databases create \
  --project="$PROJECT_ID" --database='(default)' \
  --location="$REGION" --edition=standard --type=firestore-native

gcloud artifacts repositories create "$REPOSITORY" \
  --project="$PROJECT_ID" --location="$REGION" \
  --repository-format=docker \
  --description='Earthquake notification application images'
```

Uygulama varsayılan Firestore veritabanını kullanır. Console ile oluşturulursa
Standard / Native mode ve Restrictive (production) erişim seçilmelidir.
Java sunucu istemcisi runtime service account ve ADC ile erişir; public test
kuralları gerekli değildir. PITR, yedekleme ve TTL gibi ek özellikler bu aşamada
etkinleştirilmez. Cloud Build API'si, build yerelde veya GitHub Actions'ta
yapılacağı için bu adımda gerekli değildir.

## Kimlik ayrımı

Issue 22'de `earthquake-runtime` ve `earthquake-deployer` ayrı service account
olarak kurulacak. Runtime hesabı yalnızca uygulamanın Firestore işlemleri ve
iki Telegram secret'ına erişecek; deployment hesabı image yayınlama ve ilgili
Cloud Run servisini güncelleme için kullanılacak. Runtime hesabına Owner/Editor
verilmez. Secret Accessor tüm proje yerine ilgili secret kaynaklarına atanır.
Issue 24'te üçüncü bir `earthquake-scheduler` hesabına yalnızca hedef Cloud Run
servisinde invoker izni verilir. JSON service account key oluşturulmaz.

## Doğrulama ve kayıt

```bash
gcloud services list --enabled --project="$PROJECT_ID" --format='value(config.name)'
gcloud firestore databases describe --project="$PROJECT_ID" --database='(default)'
gcloud artifacts repositories describe "$REPOSITORY" \
  --project="$PROJECT_ID" --location="$REGION"
```

Firestore için `FIRESTORE_NATIVE`, `STANDARD` ve seçilen bölge; Artifact Registry
için `DOCKER` ve aynı bölge doğrulanmalıdır. Önceden mevcut bir kaynak varsa
silip yeniden oluşturma; yapılandırmasını incele. API etkinleştirilmesi platform
bağımlılıklarını da etkinleştirebilir; bunları körlemesine kapatma.

Kurulum sonrası gerçek proje ID'sini, bölgeyi, repository adını ve doğrulama
sonucunu kaydet. Token, Chat ID veya billing hesabı bilgilerini bu belgeye yazma.

Kaynaklar: [Cloud Run bölgeleri](https://docs.cloud.google.com/run/docs/locations),
[Scheduler bölgeleri](https://docs.cloud.google.com/scheduler/docs/locations),
[Firestore oluşturma](https://docs.cloud.google.com/firestore/native/docs/manage-databases),
[Firestore konumları](https://docs.cloud.google.com/firestore/native/docs/locations),
[Artifact Registry oluşturma](https://docs.cloud.google.com/artifact-registry/docs/repositories/create-repos),
[Cloud Run fiyatlandırması](https://cloud.google.com/run/pricing).
