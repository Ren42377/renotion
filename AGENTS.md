# Panduan kerja AbsentMotion-Ren

Aturan ini berlaku untuk seluruh proyek, termasuk setelah kode sumber AbsentMotion ditambahkan.

## Fokus proyek

- Gunakan kode sumber AbsentMotion sebagai dasar aplikasi Android.
- Fokus pada kode dan konfigurasi yang diperlukan untuk menghasilkan APK Android. Ubah kode bersama hanya jika diperlukan untuk Android. Biarkan target platform lain tetap seperti semula.
- Jangan membuat atau mengimpor dokumentasi proyek seperti README, changelog, panduan, atau folder docs. Simpan aturan kerja di AGENTS.md ini. Pertahankan lisensi, atribusi, dan aset teks yang digunakan aplikasi.

## Batas kerja di laptop

- Batasi pekerjaan lokal pada membaca dan menyunting file, meninjau perubahan, serta operasi Git dan GitHub untuk mengelola repo dan GitHub Actions.
- Jangan pernah menginstal atau memperbarui apa pun di laptop ini, termasuk alat pengembangan, SDK, JDK, dependensi, plugin, dan alat CI.
- Jangan menjalankan build, pengujian, lint, sinkronisasi Gradle, emulator, atau skrip proyek secara lokal. Larangan ini juga berlaku jika alatnya sudah tersedia.
- Jangan menjalankan perintah yang dapat mengunduh dependensi secara otomatis, termasuk Gradle Wrapper (`gradlew` atau `gradlew.bat`).

## Eksekusi melalui GitHub Actions

- Gunakan runner yang disediakan GitHub untuk semua eksekusi proyek, termasuk penyiapan lingkungan, instalasi dependensi, build APK, dan pemeriksaan otomatis. Jangan gunakan laptop ini sebagai runner atau menjalankan workflow secara lokal.
- Gunakan workflow yang sudah ada jika sesuai. Jika belum tersedia dan tugas memerlukan eksekusi, siapkan workflow di `.github/workflows/` untuk kebutuhan Android.
- Build debug otomatis pada setiap push. Perbarui satu prerelease bertag `debug` dan ganti APK sebelumnya tanpa menumpuk tag atau file.
- Build release hanya melalui pemicu manual `workflow_dispatch`. Publikasikan APK debug maupun release langsung sebagai file `.apk` di GitHub Releases.
- Gunakan satu kunci penandatanganan dari GitHub Actions Secrets untuk kedua varian. Jangan membuat ulang kunci, menyimpan kunci atau sandi di repo, atau mencetaknya ke log.
- Jika GitHub Actions tidak dapat dijalankan, jelaskan kendalanya dan sebutkan apa yang belum diverifikasi. Jangan beralih ke eksekusi lokal.
