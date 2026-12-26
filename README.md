# Photo Booth
1. Push ke GitHub (branch `main`).
2. Tab Actions > **Manual Build** > Run workflow: APK debug ada di Artifacts.
3. Tab Actions > **Manual Release** > isi tag: APK masuk ke Releases.

Secrets opsional untuk tanda tangan tetap: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
Tanpa secrets, release memakai debug key (update antar rilis bisa gagal; uninstall dulu).

## Versi PC (Windows)
DSLR: pasang digiCamControl, aktifkan Settings > Webserver (port 5513), restart, pastikan kamera terbaca.
Atur transfer foto ke PC dalam format JPG.
Alternatif: Canon EOS Webcam Utility / Nikon Webcam Utility / Sony Imaging Edge Webcam, lalu pilih mode Webcam.
