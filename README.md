# LostFind

LostFind, kayıp veya bulunmuş eşya ilanlarının açılabildiği bir Android uygulamasıdır. Bulunan bir eşyayı isteyen kullanıcı gizli bir ayrıntıyı tarif eder. İlan sahibi talebi onaylarsa uygulama tek kullanımlık teslim kodu verir.

## Android Studio ve Firebase emülatörü

Gerekenler: Android Studio, JDK 17 veya 21, Android SDK 36, Node.js 22 ve Firebase CLI. Firebase CLI'nin kurulumu için `npm install -g firebase-tools` kullanılabilir.

Proje klasöründe şu komutları çalıştırın.

```powershell
npm --prefix functions ci
firebase emulators:start --project demo-lostfind --import ./firebase-export
```

Arşivde 11 demo hesap, 10 ilan ve 10 ürün bulunur. İçe aktarma olmadan boş bir emülatörle başladıysanız örnek veriyi başka bir terminalden hazırlayabilirsiniz.

```powershell
$env:FIRESTORE_EMULATOR_HOST="127.0.0.1:8080"
$env:FIREBASE_AUTH_EMULATOR_HOST="127.0.0.1:9099"
node functions/seed.js
```

Android Studio'da bu klasörü açın ve `debug` sürümünü bir sanal Android cihazında çalıştırın. Sanal cihaz ana bilgisayara `10.0.2.2` adresinden ulaşır. USB ile bağlı fiziksel cihazda `adb reverse tcp:9099 tcp:9099`, `adb reverse tcp:8080 tcp:8080` ve `adb reverse tcp:5001 tcp:5001` sonrası Gradle derlemesinde `-PemulatorHost=127.0.0.1` kullanılabilir.

| Rol | Örnek hesap | Parola |
| --- | --- | --- |
| User | user1@lostfind.example | LostFindDemo26 |
| User | user2@lostfind.example | LostFindDemo26 |
| Admin | admin@lostfind.example | LostFindDemo26 |

Bunlar yerel sunum hesaplarıdır. Firebase Auth emülatörü gerçek e-posta göndermez. Sıfırlama ve e-posta doğrulama bağlantıları emülatör terminalinde görünür.

## Sunum akışı

1. İki User hesabı kullanarak bir bulunan eşya ilanı açın. İkinci hesapla gizli ayrıntıyı yazıp talep gönderin.
2. İlan sahibi talebi onaylasın. İkinci hesabın gördüğü kodu ilan sahibi olarak girin. İlan teslim edildi durumuna geçer.
3. Mağazada sepet toplamını kontrol edip sipariş verin. Admin hesabıyla siparişi onaylayın.
4. Admin panelinde örnek bir ürünün fotoğrafını ve stok miktarını güncelleyin. Ayrı bir test kullanıcısının hesabını dondurup tekrar açın.
5. İlan formunda konum aramasını ve ilan detayında hava durumunu gösterin. Dış servisler internet bağlantısı gerektirir.

## Veri ve uygulama düzeni

- Firestore koleksiyonları kullanıcı profillerini, ilanları, talepleri, teslim kodlarını, görüşmeleri, ürünleri ve siparişleri ayrı kayıtlar olarak tutar.
- Teslim kodu istemci tarafından üretilmez. Teslimi yalnızca ilan sahibi doğrular. Kod beş başarısız girişten sonra kilitlenir.
- Sipariş işlemi ürün stoklarını bir Firestore transaction içinde düşürür. Sipariş satırında işlem anındaki birim fiyat korunur.
- Android ekranları Kotlin ile yazılmıştır. Arayüz dili profil ekranından değişir. Konum araması Open-Meteo, hava tahmini MET Norway ile yapılır.

Firebase emülatörü çalışırken `firebase emulators:export ./firebase-export --project demo-lostfind` komutu dışa aktarım oluşturur. Mevcut dışa aktarımı açmak için ilk komuta `--import ./firebase-export` eklenebilir. `seed.js` demo başlangıç kayıtlarını yeniden yazar. İçe aktarılan sunum verisini olduğu gibi kullanmak istiyorsanız bu betiği tekrar çalıştırmayın.

## Bulut yapılandırması ve Android App Bundle

Firebase Console'da `com.lostfind.mobile` paketine sahip bir Android uygulaması tanımlayın. `google-services.json` dosyasını `app/` içine koyun ve e-posta/parola sağlayıcısını etkinleştirin. Cloud Firestore ile Cloud Functions'ı aynı Firebase projesinde kurun. `firebase deploy --project PROJE_KIMLIGI --only firestore:rules,functions` komutuyla kuralları ve sunucu işlemlerini yayımlayın. Üretim ortamında ilk Admin rolü Firebase Console veya güvenilir Admin SDK ortamından atanır. Yerel örnek veriler ve parolalar üretime taşınmaz.

MET Norway isteğinin uygulama tanımı için `-PmetContact=PROJE_ILETISIM_ADRESI` belirtin. Üretim paketi için Android Studio'da **Build → Generate Signed App Bundle or APK → Android App Bundle** adımlarını izleyin ve kendi yayın anahtarınızla imzalayın.

Birim testleri için `npm --prefix functions test` çalıştırın.
