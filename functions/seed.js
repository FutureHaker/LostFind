const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore, Timestamp } = require("firebase-admin/firestore");

const projectId = "demo-lostfind";
const password = "LostFindDemo26";
const names = ["Deniz Kaya", "Elif Yıldız", "Mert Demir", "Ece Aydın", "Can Şahin",
  "Zeynep Çelik", "Arda Arslan", "Selin Aksoy", "Bora Koç", "Nehir Güven"];
const places = [
  ["İzmit, Kocaeli", 40.7667, 29.9169], ["Gebze, Kocaeli", 40.8028, 29.4307],
  ["Kartepe, Kocaeli", 40.7526, 30.028], ["Gölcük, Kocaeli", 40.7165, 29.8191],
  ["Karamürsel, Kocaeli", 40.6913, 29.6157]
];
const items = [
  ["Siyah kartlık", "Kütüphane girişinde bulundu. Üzerinde ayırt edici bir ayrıntı var."],
  ["Gri kulaklık kutusu", "Durak yakınında düştüğünü düşünüyorum."],
  ["Mavi termos", "Parkın çıkışındaki bankın yanında bulundu."],
  ["Kırmızı şemsiye", "Yağmurdan sonra otobüsten inerken yanımda değildi."],
  ["Anahtarlık", "Spor salonunun girişinde bulundu."],
  ["Çizgili defter", "Kantinden çıktığımda çantamda olmadığını fark ettim."],
  ["Bez çanta", "Üzerinde bir desen olan çanta meydanda bulundu."],
  ["Gözlük kılıfı", "Öğle arası sahilde düşürmüş olabilirim."],
  ["Beyaz şarj kablosu", "Ortak çalışma masasından alındı, sahibini arıyorum."],
  ["Yeşil su matarası", "Cumartesi sabahı yürüyüş yolunda kaybettim."]
];
const products = [
  ["Bagaj etiketi", "İsim kartı için kapaklı etiket.", 4500],
  ["Anahtar halkası", "Çelik halka, iki adet.", 3000],
  ["Kart kılıfı", "Günlük kullanım için şeffaf kılıf.", 5500],
  ["Fermuarlı kese", "Küçük eşyalar için bez kese.", 6500],
  ["Kablo bağı", "Yeniden kullanılabilir kumaş bağ.", 2500],
  ["Reflektif klips", "Çantaya takılan reflektif klips.", 4800],
  ["Şemsiye kılıfı", "Katlanır şemsiyeler için kılıf.", 6900],
  ["Silikon toka", "Suluğa veya anahtarlığa takılabilir.", 3200],
  ["Dosya çantası", "A5 defter ve evrak için çanta.", 9500],
  ["Çanta klipsi", "Küçük aksesuarlar için klips.", 4000]
];

async function main() {
  if (!process.env.FIRESTORE_EMULATOR_HOST || !process.env.FIREBASE_AUTH_EMULATOR_HOST) {
    throw new Error("Bu betik yalnızca Firebase emülatöründe çalışır.");
  }
  initializeApp({ projectId });
  const auth = getAuth();
  const db = getFirestore();
  const profiles = [{ id: "demo-admin", name: "LostFind Yönetici", email: "admin@lostfind.example", role: "ADMIN" },
    ...names.map((name, i) => ({ id: `demo-user-${i + 1}`, name, email: `user${i + 1}@lostfind.example`, role: "USER" }))];

  for (const profile of profiles) {
    try {
      await auth.getUser(profile.id);
    } catch (error) {
      if (error.code !== "auth/user-not-found") throw error;
      await auth.createUser({ uid: profile.id, displayName: profile.name, email: profile.email,
        password, emailVerified: true });
    }
  }

  const batch = db.batch();
  profiles.forEach(({ id, ...profile }) => {
    batch.set(db.collection("users").doc(id), { ...profile, status: "ACTIVE" });
  });
  items.forEach(([title, description], i) => {
    const [place, lat, lon] = places[i % places.length];
    batch.set(db.collection("posts").doc(`example-${i + 1}`), {
      title, description, place, lat, lon, photo: "", owner: profiles[i + 1].id,
      type: i % 2 === 0 ? "FOUND" : "LOST", status: "OPEN", claim: "",
      created: Timestamp.fromMillis(Date.UTC(2026, 9, 12, 10, i))
    });
  });
  products.forEach(([name, description, price], i) => {
    batch.set(db.collection("products").doc(`product-${i + 1}`), {
      name, description, price, photo: "", stock: i + 1, available: true
    });
  });
  await batch.commit();
  console.log("Demo verileri hazır: 11 hesap, 10 ilan, 10 ürün.");
}

main().catch(error => { console.error(error.message); process.exitCode = 1; });
