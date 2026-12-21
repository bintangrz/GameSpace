# Game Space

Pengganti Game Turbo (HyperOS) untuk AOSP/custom ROM. Bisa dipasang biasa (butuh root) atau sebagai **modul KernelSU/Magisk** supaya jadi system app.
Tanpa dependency, murni Kotlin + View bawaan Android. minSdk 26, targetSdk 34.

## Fitur
- **Game library**: game terdeteksi otomatis saat pertama dibuka, centang/uncentang manual.
- **Auto-launch mode**: begitu game di library terbuka (dari mana pun), mode game aktif. Keluar otomatis ±3 detik setelah game ditinggalkan.
- **Sidebar overlay**: pill tipis **mentok di pojok kiri atas**. Geser dari kiri ke kanan untuk buka panel ala HyperOS (tap juga bisa). Panel berisi FPS, suhu CPU/baterai, RAM, toggle DND, bersihkan RAM, screenshot, diagnostik.
- **Jangan Ganggu**: notifikasi dan panggilan diblokir (alarm tetap bunyi), pengaturan lama dipulihkan setelah keluar.
- **Boost performa**: `am kill-all` + drop caches, dan `cmd game mode performance` (mode game sistem). Tidak memaksa governor/fixed-performance agar HP tidak cepat panas. Semua dipulihkan saat keluar.
- **Auto freeform**: aktifkan *Buka app freeform otomatis saat masuk game*; semua app yang dipilih di *Pilih app jendela mengambang* langsung terbuka begitu game terdeteksi.

- **Jendela mengambang**: pilih app (WhatsApp, browser, dll.) di layar utama, lalu buka dari panel overlay lewat *Jendela mengambang*. Jika **LMOFreeform** (`com.libremobileos.freeform`) terpasang, app dibuka lewat LMOFreeform (lebih stabil di ROM yang mendukungnya). Jika tidak ada, fallback ke jendela freeform bawaan Android via root (`am start --windowingMode 5`) dengan bilah kontrol kecil (geser, perkecil, perbesar, tutup). Untuk mode fallback, pertama kali tekan **Aktifkan dukungan freeform** lalu reboot. Selama jendela ini di depan, mode game tidak ikut berhenti.

## Build
**Android Studio**: buka folder ini, Run. Atau terminal:

```
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

Modul KernelSU/Magisk: jalankan build lalu ambil artifact **GameSpace-KSU** (`GameSpace-KSU.zip`), atau bangun manual dari folder `module/` setelah menyalin APK ke `module/system/priv-app/GameSpace/GameSpace.apk`.

**Tanpa Android Studio**: push folder ini ke GitHub, workflow `Build APK` membuat dua artifact: **GameSpace-debug** (APK biasa) dan **GameSpace-KSU** (zip modul, sudah termasuk APK).

## Cara pakai

### Modul KSU (disarankan)
1. Unduh artifact **GameSpace-KSU**, flash zip lewat KernelSU Manager / Magisk, reboot.
2. Uninstall dulu Game Space versi APK biasa kalau sudah terpasang, biar tidak dobel.
3. Buka Game Space (sekarang jadi system app), lalu beri izin overlay + usage access seperti biasa.
4. Modul ini menaruh APK di `/system/priv-app/GameSpace` dan whitelist di `/system/etc/permissions/privapp-permissions-gamespace.xml`, sehingga permission `WRITE_SECURE_SETTINGS`, `CHANGE_CONFIGURATION`, dan `PACKAGE_USAGE_STATS` didapat tanpa root.
5. Setelah OTA, flash ulang modulnya. Root masih dipakai untuk perintah `am`, `cmd`, `dumpsys`, `screencap`, dan freeform.

### APK biasa
1. Pasang APK, buka Game Space, beri izin root saat diminta.
2. Tekan **Beri izin otomatis (root)**. Kalau ada yang masih "BELUM", pakai tombol izin manual.
3. Nyalakan **Game Space aktif**, pilih game di library, lalu buka game.
4. Kalau pengaturan terasa tersangkut, tekan **Pulihkan pengaturan**.

## Catatan jujur
- Kode ini ditulis tanpa bisa dikompilasi dan diuji di perangkat. Kalau ada error build atau fitur yang tidak jalan di ROM kamu, kirim log-nya.
- Path sysfs governor dan FPS dari SurfaceFlinger bergantung ROM/kernel/versi Android. Fitur yang gagal tidak membuat app crash, hanya tidak berefek.
- Mengunci gesture home/back tidak lagi tersedia: gesture ditangani SystemUI sebelum overlay aplikasi sempat menangkap, termasuk saat Game Space jadi system app.
- Boost hanya mengatur governor, tidak menyentuh GPU atau thermal karena path-nya beda tiap SoC.
- Beberapa ROM agresif mematikan service background. Matikan battery optimization untuk Game Space (tombol izin otomatis sudah mencoba whitelist).
