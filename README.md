# Asisten Order ID Pembaca 2.3.0

Aplikasi pendamping Lalamove Driver Indonesia dengan dukungan **Shizuku** untuk Android 14 / 15, filter **Pooling**, filter jarak pengiriman **1–40 km**, serta filter metode pembayaran **Tunai** (ikon uang kertas) dan **Non-Tunai** (ikon dompet).

## Pembaruan Utama v2.3.0

1. **Dukungan Shizuku untuk Android 15 (`dev.rikka.shizuku:api:13.1.5` & `provider:13.1.5`)**: Menjalankan `ShizukuReaderService` berhak akses `shell` (UID 2000) dengan `UiAutomation` di memori dan `injectInputEvent`, sehingga tetap dapat membaca daftar order dan menggeser tombol ambil meski Lalamove Driver memakai `accessibilityDataSensitive` dan `FLAG_SECURE`.
2. **Filter Jenis Order Pooling (`Pooling Saja`) + Dukungan Badge `Barang`**: Menambahkan opsi **Pooling Saja** (`OrderMode.POOLING_ONLY`) serta mengenali badge `Barang` sebagai order `Regular`.
3. **Filter Jarak Pengiriman Barang (1–40 km)**: Menambahkan sakelar dan penggeser (*SeekBar*) batas jarak pengiriman dari **1 km hingga 40 km**.
4. **Filter Pembayaran Tunai & Non-Tunai**: Mengenali label teks maupun bentuk ikon oranye di pojok kiri bawah kartu (ikon uang kertas persegi panjang untuk **Tunai** dan ikon dompet untuk **Non-Tunai**).

## Menghasilkan APK di GitHub

1. Ekstrak file ZIP ini dan letakkan seluruh isinya langsung di akar repositori GitHub Anda (termasuk folder tersembunyi `.github/workflows/build-apk.yml`).
2. Jalankan `git add -A`, `git commit -m "Update ke v2.3.0 (Shizuku, Pooling, Jarak Kirim 1-40km, Tunai/Non-Tunai)"`, lalu `git push`.
3. Buka tab **Actions → Build APK** di GitHub, tunggu hingga proses selesai, lalu unduh **Artifacts → app-debug** untuk mendapatkan `app-debug.apk`.
