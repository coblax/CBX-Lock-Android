# Tindak lanjut audit keamanan Run 1

Nomor mengikuti 36 kandidat pada audit commit `a55454f`. Dokumen ini membedakan perubahan aplikasi, risiko yang dipertahankan, dan pemeriksaan yang masih memerlukan sekolah atau perangkat fisik. Perubahan belum menjadi rilis Google Play.

## Sebelum dipakai untuk ujian

1. Perbarui perangkat penerbit dan siswa bersama-sama. Buat ulang QR yang melonggarkan pengamanan, menyimpan Direct Link atau menetapkan link update. Cocokkan fingerprint melalui pengawas. Jangan menyetujui penerbit hanya karena QR dapat dibaca.
2. Tetapkan password admin lokal yang berbeda pada perangkat yang dikelola. Catat di tempat aman. Password bawaan masih berlaku sampai diganti. Menghapus data aplikasi menghapus pengaturan kepercayaan lokal.
3. Gunakan HTTPS yang valid dan alamat final portal. Uji login, pergantian halaman, laporan dan update. Periksa integrasi yang memakai domain lain. HTTP masih tersedia untuk kompatibilitas dan tidak melindungi data login.
4. Uji restart manual dan pemulihan setelah macet menggunakan jawaban simulasi. Siswa harus mengetahui kode enam digit dan membuka ujian semula dalam 30 menit. Jangan memilih sesi baru bila masih ada jawaban yang perlu dipulihkan.
5. Periksa kembali kebijakan privasi, deklarasi data Google Play dan petunjuk akses reviewer jika berubah. Uji dengan akun simulasi dan tujuan laporan khusus pengujian.

## Perubahan dan batas perlindungan

| Nomor | Perubahan | Batas atau pemeriksaan berikutnya |
|---|---|---|
| 1, 4 | Sinyal perpindahan Activity tetap dipakai ketika Accessibility aktif. Pengecualian saat penyematan diakhiri sebelum ujian dinyatakan mulai. | Uji pemilih izin dan perpindahan aplikasi pada ROM sekolah. |
| 2 | Perubahan keyboard dipantau lewat pengaturan Android. Keyboard tidak tepercaya memicu perpindahan ke keyboard internal saat terdeteksi. | Periksa keyboard bawaan OEM dan perubahan ketika layar tetap aktif. |
| 3 | Manifest menanyakan paket perekam dan ruang virtual tertentu tanpa izin inventaris seluruh aplikasi. | Android membatasi visibilitas. Aplikasi yang terpasang belum tentu sedang merekam. |
| 5 | Pemeriksaan VPN mencakup jaringan lain yang terlihat. Bluetooth yang tetap menyala diperiksa lagi. | VPN per aplikasi dapat tidak terlihat. Uji kemungkinan alarm saat VPN dipakai aplikasi lain. |
| 6, 7 | Password lokal opsional memakai kunci HMAC Android Keystore. Pengaturan biasa dan tujuan Telegram memerlukan sesi admin aktif. | Kredensial awal bersama tetap berisiko. Pada HP pribadi, reset atau klien modifikasi berada di luar kendali sekolah. |
| 8, 18 | Laporan CBT memerlukan HTTPS. App Key dibatasi ke origin HTTPS yang sesuai. Discovery menolak downgrade dan perubahan port sembarang. | Server perlu menolak kredensial melalui HTTP dan menghindari redirect lintas origin untuk permintaan sensitif. |
| 9 | Laporan halaman macet ke CBT memakai daftar indikator terbatas. | Riwayat lokal pengawas tetap lebih rinci. Tinjau retensi di server. |
| 10, 11 | QR khusus memakai tanda tangan ECDSA dari Keystore. Persetujuan admin mengikat satu penerbit pada perangkat. Link update diperiksa sebagai HTTPS. | QR biasa masih dapat menentukan alamat ujian. Server perlu mengesahkan ujian, jadwal, kebijakan dan akses peserta. Periksa tujuan akhir unduhan. |
| 12–14 | Clipboard Unicode menggunakan Kotlin, pemeriksaan rentang ZIP menghindari penjumlahan yang meluap, dan dekripsi JNI berhenti saat exception. | Tetap perlu uji sanitizer 32-bit dan CheckJNI pada lebih banyak versi Android. |
| 15, 28 | Token bawaan tetap tersedia sesuai keputusan pemilik. | Risiko diterima. Token dapat disalin dari APK. Batasi hak bot, pisahkan tujuan dan rotasi jika bocor. |
| 16 | App Key diperlakukan sebagai penanda klien dan pengirimannya dibatasi. | Nilai bersama dapat disalin. Server harus memverifikasi sesi, identitas dan otorisasi secara terpisah. |
| 17 | Antrean menyimpan jenis izin. Pengiriman ulang memeriksa izin dan tujuan. Pilihan lokal mencabut izin audit. | Antrean format lama dibuang. Uji pergantian siswa dan jaringan tanpa data asli. |
| 19 | WebView baru membersihkan cache HTTP termasuk pada Ultra. | Portal perlu memberi kebijakan cache yang tepat untuk respons privat. |
| 20, 21 | Jembatan native memerlukan nilai acak per WebView yang diberikan ke dokumen utama origin ujian. Dialog memeriksa asal dan menampilkan label portal. | Skrip berbahaya di origin tepercaya tetap berisiko. Uji login lintas domain. |
| 22, 36 | Jalur restart menghindari penghapusan saat layar dilepas. Pemulihan diperiksa berdasarkan ujian, kode sekali pakai dan waktu. | Kode membuktikan penguasaan sesi. Portal tetap memeriksa identitas. Pemulihan bergantung pada data yang sudah disimpan portal. |
| 23, 24 | Retry otomatis dibatasi ke origin ujian. Error sertifikat dibatalkan. HTTPS ke HTTP ditolak pada navigasi utama yang terpantau. | Probe TCP hanya mengukur keterjangkauan. Uji sertifikat sekolah dan redirect sebenarnya. |
| 25 | Installer memerlukan fingerprint acuan saat build dan memblokir paket yang tidak dapat diverifikasi. | Uji APK release dengan kunci sekolah sebelum distribusi. |
| 26 | Error baca dan perubahan clipboard yang belum stabil tidak langsung mengganti acuan. | Perubahan sangat singkat tetap dapat terlewat. |
| 27 | Pemeriksaan berkala meminta lokasi baru dan membatasi akurasi serta waktu fix. | Periksa GPS lemah di dalam gedung. |
| 29 | Saat pembacaan hash DEX gagal, ada percobaan Kotlin tambahan. Pemeriksaan signer tetap berlaku. | Bila tetap gagal, status dicatat dan toleransi dipertahankan untuk kompatibilitas. |
| 30, 31 | Toleransi awal khusus tablet Samsung lama dipersingkat. Interval pemeriksaan statis cepat dibatasi empat detik. | Profil Ultra tetap ada. Ukur RAM dan latensi pada HP fisik kelas rendah. |
| 32, 33 | Dibatalkan oleh pemilik proyek karena alarm palsu: sentuhan tertutup sebagian dan hilang fokus hanya dicatat. Sentuhan tertutup penuh diblokir; alarm berbunyi bila berulang dalam 30 detik. Android 12+ menyembunyikan jendela melayang aplikasi lain selama ujian. | Di Android 7-11, jendela melayang yang tidak menutupi titik sentuh tidak memicu alarm. Izin overlay saja tidak membuktikan pelanggaran. |
| 34 | Respons waktu diperiksa terhadap endpoint, format dan permintaan asal. | NTP tetap tanpa autentikasi kriptografis. Server wajib menegakkan jadwal. |
| 35 | Tautan pengembang di beranda ringan memeriksa izin layanan eksternal berdasarkan kelompok usia. | Uji pemulihan setelah proses dihentikan pada perangkat RAM kecil. |

## Hasil pengujian

- Build APK debug dan APK instrumentasi berhasil. Seluruh 684 unit test aplikasi dan 22 unit test installer lulus.
- Sebanyak 104 tes instrumentasi terpilih lulus pada emulator Android 11 (API 30, x86_64). Cakupannya meliputi penandatanganan QR di Android Keystore, kesetaraan native dan Kotlin, privasi sesi, pengaturan admin dan Telegram, pemindaian poster QR, penolakan sertifikat TLS yang tidak tepercaya, serta navigasi, keyboard, dan pemulihan halaman macet di WebView.
- Server TLS simulasi dan skenario pemindaian galeri diperbaiki setelah pengujian pertama. Kedua tes lulus saat dijalankan ulang dengan APK instrumentasi terbaru.
- Pengujian masih diperlukan pada HP fisik dengan RAM rendah dan portal simulasi untuk alur ujian lengkap, termasuk restart dan pemulihan jawaban. Build release dan distribusi Google Play belum diuji.

## Batas audit

Perubahan ini hanya mencakup repositori Android. Server CBT, akun Telegram, perangkat siswa dan Play Console tidak diubah. Keberhasilan tes lokal tidak membuktikan keamanan seluruh deployment.
