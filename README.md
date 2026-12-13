# Launcher API

Launcher Android sederhana (Kotlin native, tanpa dependensi eksternal) yang
bisa diatur dari jauh lewat API HTTP lokal: wallpaper, warna tema, dan
behavior (kolom grid, label, urutan aplikasi, orientasi, ukuran ikon).

Dibuat untuk HP monarch (POCO M5), minSdk 26 (Android 8+), targetSdk 34.

## Fitur

- Grid aplikasi, tap untuk membuka. Tombol Back tidak keluar dari launcher.
- Server HTTP embedded (ServerSocket sendiri, bukan NanoHTTPD) di port
  `8765`, jalan selama proses launcher hidup.
- Atur wallpaper warna solid atau gambar dari URL.
- Atur warna tema/teks launcher, jumlah kolom (2–8), tampil/sembunyi label,
  urutan aplikasi (`alpha`, `alpha_desc`, `install_time`), kunci orientasi
  (`auto`, `portrait`, `landscape`), ukuran ikon (32–96 dp).
- Lihat daftar aplikasi dan buka aplikasi dari jauh lewat API.

Di bagian bawah layar launcher tampil alamat API dan token, contoh:
`API http://192.168.1.10:8765 • token: abc123...`

## Build

Butuh JDK 17 dan Android SDK (platform 34, build-tools 34.0.0).

```bash
# arahkan ke SDK kamu
echo "sdk.dir=$HOME/android-sdk" > local.properties

./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk

# install ke HP (USB debugging aktif)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Setelah terinstall, tekan tombol Home lalu pilih **Launcher API** sebagai
launcher default.

Fallback tanpa Gradle (mis. jaringan tidak bisa unduh plugin): butuh
`kotlinc` 1.9.24 di PATH, lalu `bash scripts/build-manual.sh` — hasil APK
debug yang sama di `app/build/outputs/apk/debug/app-debug.apk`.

## API

Semua endpoint `/api/*` (kecuali `/api/health`) wajib header token:

```
X-Api-Token: <token dari layar launcher>
```

atau `Authorization: Bearer <token>`.

| Method | Endpoint              | Body JSON                                              | Keterangan |
|--------|-----------------------|--------------------------------------------------------|------------|
| GET    | `/api/health`         | —                                                      | Cek server hidup (tanpa token) |
| GET    | `/api/status`         | —                                                      | Status + pengaturan sekarang |
| GET    | `/api/settings`       | —                                                      | Pengaturan sekarang |
| POST   | `/api/settings`       | parsial, lihat di bawah                                | Ubah pengaturan |
| POST   | `/api/wallpaper/color`| `{"color":"#1E88E5"}`                                  | Wallpaper warna solid |
| POST   | `/api/wallpaper/url`  | `{"url":"https://…/gambar.jpg"}`                       | Wallpaper dari URL gambar |
| POST   | `/api/wallpaper/image`| `{"imageBase64":"<base64 gambar>"}`                    | Wallpaper dari upload gambar langsung (mis. foto pose Cardinal dari file lokal, tanpa hosting URL) |
| GET    | `/api/apps`           | —                                                      | Daftar aplikasi `{label, package}` |
| POST   | `/api/apps/launch`    | `{"package":"com.whatsapp"}`                           | Buka aplikasi |

Field `POST /api/settings` (semua opsional):

```json
{
  "themeColor": "#121218",
  "textColor": "#FFFFFF",
  "columns": 4,
  "showLabels": true,
  "sortOrder": "alpha",
  "orientation": "portrait",
  "iconSizeDp": 56
}
```

### Contoh curl

```bash
IP=192.168.1.10
TOKEN=isi_token_dari_layar_launcher

# cek status
curl -H "X-Api-Token: $TOKEN" http://$IP:8765/api/status

# ganti wallpaper jadi biru
curl -X POST -H "X-Api-Token: $TOKEN" -H "Content-Type: application/json" \
  -d '{"color":"#1E88E5"}' http://$IP:8765/api/wallpaper/color

# wallpaper dari gambar URL
curl -X POST -H "X-Api-Token: $TOKEN" -H "Content-Type: application/json" \
  -d '{"url":"https://example.com/wallpaper.jpg"}' \
  http://$IP:8765/api/wallpaper/url

# wallpaper dari file gambar lokal (pose Cardinal)
curl -X POST -H "X-Api-Token: $TOKEN" -H "Content-Type: application/json" \
  -d "{\"imageBase64\":\"$(base64 -w0 pose-cardinal.webp)\"}" \
  http://$IP:8765/api/wallpaper/image

# tema gelap, 5 kolom, tanpa label, urut terbaru terinstall
curl -X POST -H "X-Api-Token: $TOKEN" -H "Content-Type: application/json" \
  -d '{"themeColor":"#000000","columns":5,"showLabels":false,"sortOrder":"install_time"}' \
  http://$IP:8765/api/settings

# buka WhatsApp dari jauh
curl -X POST -H "X-Api-Token: $TOKEN" -H "Content-Type: application/json" \
  -d '{"package":"com.whatsapp"}' http://$IP:8765/api/apps/launch
```

Respons selalu JSON. Error: `400` request invalid, `401` token salah,
`404` endpoint/aplikasi tidak ditemukan, `500` error server.

## Keamanan

- **Hanya jaringan lokal.** Server ini HTTP polos tanpa TLS. Pakai hanya di
  Wi-Fi rumah yang dipercaya. **Jangan** port-forward port 8765 ke internet.
- Token dibuat acak saat pertama jalan dan tersimpan di SharedPreferences
  aplikasi. Siapa pun yang tahu token + satu jaringan bisa mengatur launcher
  dan membuka aplikasi. Jangan bagikan token.
- Ganti token: hapus data aplikasi (Settings → Apps → Launcher API →
  Storage → Clear data), token baru dibuat saat aplikasi jalan lagi.
- Endpoint wallpaper URL membuat HP mengunduh gambar dari URL yang diberikan;
  hanya kirim URL dari sumber yang dipercaya.

## Catatan

- Server API hidup selama proses launcher hidup. Proses HOME biasanya
  dipertahankan sistem; kalau API tidak merespons, buka/tekan Home sekali
  untuk menghidupkan lagi.
- Port tetap 8765 (tersimpan di pengaturan, belum ada endpoint untuk
  mengubahnya karena server harus restart).
- Struktur proyek:

```
launcher-api/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradlew / gradle/wrapper/
└── app/
    ├── build.gradle.kts
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/id/monarch/launcherapi/
        │   ├── LauncherApp.kt      # start server saat proses hidup
        │   ├── MainActivity.kt     # grid aplikasi + footer IP/token
        │   ├── AppList.kt          # daftar aplikasi launcher
        │   ├── LauncherSettings.kt # pengaturan + token (SharedPreferences)
        │   └── ApiServer.kt        # server HTTP + endpoint API
        └── res/values/themes.xml
```
