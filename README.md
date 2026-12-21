# Game Space

Pengganti Game Turbo (HyperOS) untuk AOSP/custom ROM. Butuh **root** (Magisk/KernelSU/APatch).
Tanpa dependency, murni Kotlin + View bawaan Android. minSdk 26, targetSdk 34.

## Fitur
- **Game library**: game terdeteksi otomatis saat pertama dibuka, centang/uncentang manual.
- **Auto-launch mode**: begitu game di library terbuka (dari mana pun), mode game aktif. Keluar otomatis ±3 detik setelah game ditinggalkan.
- **Sidebar overlay**: pegangan tipis di tepi kiri, ketuk untuk buka panel: FPS, suhu CPU/baterai, RAM, toggle DND, kunci gesture, bersihkan RAM, screenshot.
- **Jangan Ganggu**: notifikasi dan panggilan diblokir (alarm tetap bunyi), pengaturan lama dipulihkan setelah keluar.
- **Boost performa**: `am kill-all` + drop caches, dan `cmd game mode performance` (mode game sistem). Tidak memaksa governor/fixed-performance agar HP tidak cepat panas. Semua dipulihkan saat keluar.
- **Kunci gesture**:
  - *Gesture tepi*: area swipe-back di tepi dikecilkan jadi 0 (`back_gesture_inset_scale_*`).
  - *Gesture total*: pindah ke navigasi 3 tombol selama main, lalu kembali ke mode semula.

- **Jendela mengambang**: pilih app (WhatsApp, browser, dll.) di layar utama, lalu buka dari panel overlay lewat *Jendela mengambang*. Jika **LMOFreeform** (`com.libremobileos.freeform`) terpasang, app dibuka lewat LMOFreeform (lebih stabil di ROM yang mendukungnya). Jika tidak ada, fallback ke jendela freeform bawaan Android via root (`am start --windowingMode 5`) dengan bilah kontrol kecil (geser, perkecil, perbesar, tutup). Untuk mode fallback, pertama kali tekan **Aktifkan dukungan freeform** lalu reboot. Selama jendela ini di depan, mode game tidak ikut berhenti.

## Build
**Android Studio**: buka folder ini, Run. Atau terminal:

```
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

**Tanpa Android Studio**: push folder ini ke GitHub, workflow `Build APK` akan membuat APK di tab Actions (Artifacts).

## Cara pakai
1. Pasang APK, buka Game Space, beri izin root saat diminta.
2. Tekan **Beri izin otomatis (root)**. Kalau ada yang masih "BELUM", pakai tombol izin manual.
3. Nyalakan **Game Space aktif**, pilih game di library, lalu buka game.
4. Kalau pengaturan terasa tersangkut (mis. gesture tidak balik), tekan **Pulihkan pengaturan**.

## Catatan jujur
- Kode ini ditulis tanpa bisa dikompilasi dan diuji di perangkat. Kalau ada error build atau fitur yang tidak jalan di ROM kamu, kirim log-nya.
- Path sysfs governor, FPS dari SurfaceFlinger, dan `back_gesture_inset_scale_*` bergantung ROM/kernel/versi Android. Fitur yang gagal tidak membuat app crash, hanya tidak berefek.
- Boost hanya mengatur governor, tidak menyentuh GPU atau thermal karena path-nya beda tiap SoC.
- Beberapa ROM agresif mematikan service background. Matikan battery optimization untuk Game Space (tombol izin otomatis sudah mencoba whitelist).
