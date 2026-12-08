# CBX Exam Lock

CBX Exam Lock adalah aplikasi Android untuk membantu pelaksanaan ujian online dengan alur yang lebih terkunci, terpantau, dan mudah didiagnosis oleh admin.

Aplikasi ini menjaga fungsi utama ujian tetap sederhana untuk siswa: scan QR atau buka link ujian tersimpan, cek kesiapan perangkat, lalu masuk ke halaman ujian di WebView dengan mode penguncian.

## Status Versi

- App label: `CBX Lock`
- Package: `com.coblax.examlock`
- Version: `3.3.20 (392)`
- Minimum Android: API 24 (Android 7.0)
- Target Android: API 36
- Diuji di emulator Android 7.0, 9, 11, dan 16

## Fitur Utama

- Scan QR ujian terenkripsi (kamera atau dari file gambar).
- Link ujian tersimpan untuk membuka portal ujian cepat.
- Custom QR Admin untuk membuat QR ujian dengan jadwal, geofence, bypass keamanan per ujian, dan versi CBX Lock minimal.
- Checklist persiapan sebelum ujian, dicek ulang otomatis.
- Dialog Mulai ujian dengan daftar tahap yang dicentang satu per satu.
- Screen pinning / lock task flow, termasuk tombol Batal bila siswa menekan "No thanks".
- WebView ujian dengan kontrol refresh, status jaringan dan server, dan fallback keyboard internal.
- CBX menolak sertifikat HTTPS yang tidak valid. Server HTTP lokal masih dapat dibuka dengan peringatan, tanpa App Key dan laporan otomatis ke server CBT.
- Deteksi dan pemantauan keyboard, clipboard, Bluetooth, accessibility, ADB, root, overlay, split screen, perekam layar, mirroring, app switch, VPN, fake location, device time, emulator, dan aplikasi kloning.
- Geofence circle/polygon untuk membatasi lokasi ujian. Tanpa geofence, aplikasi tidak meminta lokasi sama sekali.
- Identitas di bagian atas beranda memakai logo dan nama `CBX Exam Lock` tanpa subjudul, termasuk pada beranda native untuk HP dengan RAM kecil. Pada layar sempit atau huruf besar, pilihan bahasa di beranda Compose tetap tersedia melalui Pengaturan agar nama aplikasi terbaca lengkap.
- Ikon penanda dan QR bertanda tambah membedakan kartu `Link ujian tersimpan` dan `Custom QR`. Kartu ditumpuk saat ruang layar terbatas. Teks penjelasan, termasuk petunjuk `Sebelum ujian`, memakai rata kanan-kiri.
- Kelompok usia dipilih sebelum menggunakan aplikasi. Opsi `Ingat pilihan di perangkat ini` menyimpan kelompok usia secara lokal agar tidak perlu dipilih setiap masuk; `Pengaturan → Ganti pengguna / kelompok usia` menghapus pilihan dan persetujuan sebelumnya. Untuk pengguna di bawah 13 tahun, pemeriksaan keamanan dan geofence berjalan lokal, peta memakai ringkasan teks/koordinat, dan pelaporan Telegram serta layanan Maps/Places dibatasi.
- Alarm dan dialog pelanggaran saat sesi ujian berjalan.
- Laporan diagnostik per bagian ke Telegram support (mati secara default).
- CBX Installer: memasang CBX Lock dan melaporkan setiap kegagalan pemasangan ke admin.
- Tampilan terang/gelap, Bahasa Indonesia dan English.
- Font Roboto dibawa di dalam aplikasi, jadi tema/font HP (Samsung, Xiaomi, Vivo, Oppo, dll.) tidak mengubah tampilan CBX Lock. Ukuran huruf mengikuti setelan HP sampai 1,3×; setelan yang lebih besar dibatasi di 1,3× agar tombol tidak keluar layar. Halaman ujian di WebView tidak terpengaruh. Dialog bawaan Android dan halaman ujian tetap memakai font sistem.

## Alur Siswa

1. Buka aplikasi `CBX Lock`.
2. Pilih `Pindai QR ujian` atau `Link ujian tersimpan`.
3. Ikuti checklist persiapan dan perbaiki item yang wajib, misalnya Bluetooth, ADB, keyboard, overlay, atau accessibility.
4. Tekan `Aktifkan Screen Pinning`, lalu `Got it` / `Pin` saat Android bertanya. Jika terlanjur menekan `No thanks`, tekan `Batal` lalu ulangi.
5. Tekan `Mulai ujian` (pada penggunaan pertama, setujui pemberitahuan audit & diagnostik ujian terlebih dahulu).
6. Kerjakan ujian di WebView.

## Alur Admin

1. Buka `Untuk admin · Custom QR` dari halaman utama.
2. Isi URL ujian (`https`, atau `http` untuk server sekolah sendiri), nama ujian, jadwal mulai, dan jadwal selesai.
3. Atur opsi lokasi jika diperlukan:
   - tanpa geofence
   - circle geofence
   - polygon geofence
4. Opsional:
   - bypass keamanan untuk ujian ini saja (`Longgarkan pengamanan`, tetap tercatat di laporan). Bagian ini tersembunyi sampai diaktifkan di `Secret Admin` → `Custom QR` → `Longgarkan pengamanan` di HP admin, karena Custom QR bisa dibuka siapa saja dari halaman utama. Biarkan mati di HP siswa. Selama mati, bypass yang tersisa di draf dibuang dan QR dibuat tanpa bypass.
   - wajibkan versi CBX Lock minimal, beserta link installer terbaru
5. Generate QR.
6. Bagikan QR ke siswa atau simpan sebagai link ujian.

### Menyiapkan QR khusus

QR biasa tetap memakai format lama. QR yang melonggarkan pengamanan, menyimpan Direct Link, atau menyertakan link update membutuhkan tanda tangan. **Perbarui HP penerbit dan HP siswa sebelum membagikan QR khusus.** Buat ulang QR khusus lama. HP versi lama tidak mengenali format bertanda tangan.

1. Di HP penerbit, buat QR dan masukkan password admin ketika diminta. Android Keystore menyimpan kunci privat pada HP tersebut. Catat fingerprint yang tampil setelah pembuatan QR.
2. Pada pemindaian pertama di HP siswa, pengawas mencocokkan seluruh fingerprint dengan HP penerbit melalui saluran tepercaya. Batalkan jika berbeda. Pengawas sendiri yang memasukkan password admin untuk menyetujui penerbit.
3. HP siswa mengingat satu penerbit. QR berikutnya dari penerbit yang sama cukup dikonfirmasi seperti biasa. Persetujuan penerbit lain mengganti yang lama. Untuk mencabut akses, buka Secret Admin → Custom QR → Cabut kepercayaan.
4. Jika HP penerbit diganti atau aplikasi dipasang ulang, periksa fingerprint baru dan ulangi persetujuan. Pencabutan berlaku lokal pada masing-masing HP.

Di Secret Admin, gunakan **Ubah password admin HP ini** untuk mengganti password bawaan dengan 8–32 digit. Simpan secara aman. Password baru hanya berlaku pada instalasi itu. Setelah 30 menit, tindakan sensitif memerlukan autentikasi ulang. Pada perangkat milik siswa, data aplikasi dapat direset. Server sekolah tetap perlu memeriksa identitas peserta, jadwal, versi klien dan kebijakan pengecualian ujian.

## Checklist Keamanan

CBX Exam Lock memeriksa beberapa sinyal perangkat sebelum dan selama ujian:

- koneksi jaringan, VPN, dan jam perangkat
- keyboard aktif
- Bluetooth (status hidup/mati dari pengaturan Android, dipantau setiap detik dan saat pengaturan berubah)
- accessibility service
- USB debugging / ADB
- root indicator dan SELinux
- overlay / floating window dan split screen (Android 12+ menyembunyikan jendela melayang aplikasi lain selama ujian; ketukan yang tertutup penuh diblokir dan alarm baru berbunyi bila berulang dalam 30 detik; jendela yang tidak menutupi titik ketukan atau hilang fokus sesaat hanya dicatat)
- perekam layar dan mirroring
- app switch
- clipboard
- screen pinning
- lokasi dan fake location (hanya jika ujian memakai geofence)
- emulator dan aplikasi kloning
- integritas APK dan sinyal reverse-engineering
- versi CBX Lock (jika QR mewajibkan versi minimal)

Aturan deteksi yang sengaja longgar (keputusan pemilik, untuk mengurangi blokir yang salah):

- **Mode developer** saja tidak memblokir. Yang memblokir hanya USB debugging atau Wireless debugging yang aktif.
- **Aplikasi fake GPS yang terpasang** hanya menjadi peringatan dengan nama aplikasinya. Mulai tetap diblokir bila lokasi yang diterima benar-benar palsu (mock).
- **Aplikasi perekam layar yang terpasang** hanya menjadi peringatan, karena layar ujian memakai FLAG_SECURE sehingga rekamannya hitam. Daftar aplikasi tidak dipindai berulang selama ujian. Di Android 15 ke atas, CBX menerima tanda dari Android saat layar ujian benar-benar sedang direkam; saat itu dialog dan alarm muncul, kejadiannya dilaporkan, dan dialog tertutup sendiri setelah perekaman berhenti.
- **Jam HP**: bila waktu jaringan (NTP) mengonfirmasi jam HP benar (selisih maksimal 2 menit), ujian boleh dimulai walaupun tanggal, waktu, atau zona waktu otomatis mati. Jam yang diubah manual dan tidak cocok dengan waktu jaringan tetap memblokir.
- **Accessibility service** tetap memblokir, kecuali ESET dan pembaca layar Google TalkBack (komponen persis). Layanan lain dalam paket yang sama (Accessibility Menu, Switch Access, Select to Speak) tetap memblokir karena bisa membuka Assistant atau aplikasi lain.

Item dikelompokkan menjadi `Perbaiki dulu` dan `Saran (opsional)`. Item yang tidak berlaku untuk ujian tersebut, misalnya Lokasi tanpa geofence, tertulis `Tak perlu`.

Google Play dapat menambahkan kode proteksi saat memproses rilis. Jika hash kode yang terpasang berbeda dari referensi build, CBX memverifikasi isi APK secara offline. APK diterima melalui jalur ini hanya bila tanda tangan rilis CBX dan cap distribusi Google Play keduanya sah dan sesuai dengan sertifikat yang dipercaya.

## Halaman Ujian dan Koneksi

- Bila sertifikat kedaluwarsa, tidak dipercaya, atau salah domain, perbaiki sertifikat server sebelum ujian. CBX menolak perpindahan halaman dari HTTPS ke HTTP.
- Sertifikat rusak milik situs pihak ketiga (CDN, analytics) tetap ditolak.
- Halaman yang terbuka tetapi kosong karena file skrip/tampilan gagal dimuat, atau karena Android System WebView terlalu lama, menampilkan pesan dan tombol `Muat ulang`.
- Saat membuat WebView ujian, CBX membersihkan cache HTTP, termasuk pada profil Ultra. Ini terpisah dari IndexedDB. Pemulihan jaringan otomatis dibatasi ke origin ujian.
- Koneksi terputus saat berpindah halaman: dicoba ulang otomatis 3 kali (2, 4, 8 detik). Setelah itu, dan juga untuk server yang sedang sibuk (HTTP 5xx), server dicek berkala (10 detik, 20 detik, lalu tiap 30 detik, diacak agar satu kelas tidak bersamaan) dan halaman yang gagal dimuat ulang begitu server menjawab, atau begitu jaringan HP tersambung lagi. Kiriman formulir (POST) tidak pernah diulang otomatis.
- `Muat ulang` membuka lagi halaman yang gagal, bukan halaman awal ujian. Hanya halaman yang ditolak server (HTTP 4xx, misalnya sesi habis) yang kembali ke link ujian.
- Halaman yang macet (layar putih, bar loading berhenti, internet tersambung) dihentikan setelah 60 detik tanpa kemajuan. `Muat ulang` sesudahnya tidak memakai cache sama sekali. Sebagai jaring pengaman, layar ujian juga mengecek sendiri: tombol `Stop` yang tidak bergerak selama 90 detik dilaporkan sebagai halaman macet dengan kartu dan log yang sama (di log tertulis `trigger=screen_check`), supaya siswa tidak pernah tertahan di layar putih tanpa pesan.
- Layar putih yang tidak hilang walau aplikasi dimulai ulang, setelah Android System WebView ter-update otomatis: di sebagian HP (terbukti di Vivo Android 15) proses sistem `webview_zygote` masih memakai berkas WebView lama yang sudah dihapus dan crash setiap kali halaman dibuka, di semua aplikasi, sampai HP dimulai ulang. Bila halaman ujian tidak menjawab sama sekali dan WebView diperbarui setelah HP terakhir dinyalakan, kartu macet (dan pesan "mesin browser tidak merespons" di persiapan) meminta siswa menahan tombol daya lalu memilih Mulai ulang; mematikan layar saja tidak cukup. Riwayat halaman macet mencatat `webview_updated_after_boot=yes`.
- Kartu halaman macet menampilkan log `EXAM_PAGE_STALLED` secara langsung, tanpa nama dan IP server ujian: apa yang menggantung, jaringan, jawaban DNS server ujian, Private DNS, dan IPv6. Kartu juga menyediakan tombol `Mulai ulang aplikasi`, yang menjadi tombol utama sejak macet kedua. Bila diagnostik Telegram aktif di HP itu, kartu juga menyediakan `Kirim bantuan via Telegram`: laporan bagian jaringan ditambah ringkasan halaman macet yang sama dengan di kartu (tanpa nama server ujian), karena saat halaman macet laporan ke CBX Exam System belum tentu sampai.
- Saat aplikasi dimulai ulang dari Info atau setelah halaman macet, ingat kode pemulihan enam digit yang muncul setelah proses pelepasan sematan. Jangan bagikan kode. Buka lagi ujian yang sama dan masukkan kode dalam 30 menit. Jika layar tetap tersemat, lepas sematan dan buka kembali aplikasi secara manual.
- Pemulihan sekali pakai mempertahankan sesi WebView agar portal dapat memulihkan login dan jawaban lokal yang masih tersedia. Direct Link dikenali dari URL. QR terjadwal juga dicocokkan dengan nama dan jadwal. Kode membuktikan penguasaan sesi sebelumnya. Identitas peserta tetap diperiksa portal. Memulai sesi baru, mengganti pengguna atau membiarkan pemulihan kedaluwarsa dapat menghilangkan jawaban yang belum terkirim.
- Jika renderer WebView berhenti, tekan `Mulai ujian` kembali dari layar persiapan ujian yang sama. CBX mempertahankan cookie dan penyimpanan browser untuk percobaan ulang, termasuk jika aktivasi sematan perlu diulang. Periksa status jawaban yang dipulihkan bersama pengawas sebelum keluar.
- Keyboard internal dipakai bila keyboard bawaan HP siswa ditolak. Ia tampil hanya selama halaman ujian melaporkan ada kolom teks yang sedang fokus, dan hilang begitu siswa mengetuk di luar kolom itu (pilihan jawaban, tombol, atau ruang kosong) atau menekan tombol panah ke bawah di pojok panel. Mengetuk kolom itu lagi memunculkannya kembali. Tombol keyboard tetap mengetik ke kolom terakhir yang diketuk. Susunannya ringkas (tombol 38 dp): huruf dengan angka kecil di pojok baris pertama (tahan lama untuk mengetik angka), koma dan titik di baris bawah, halaman `?123` (angka, `@ # $ % & - + ( ) * " ' : ; ! ?`) dan halaman `=\<` (`~ ` | { } [ ] < > ^ \ / _ = × ÷ ° ± ² √ π ≈ ≠ ≤ ≥ …`). Shift memberi satu huruf kapital; ketukan kedua yang cepat mengunci kapital (Caps Lock) sampai Shift diketuk lagi. Tombol hapus yang ditahan menghapus terus.
- Footer ujian: `Info` · `Muat ulang` · `Keluar`. `Info` membuka lembar "Info untuk pengawas" di atas halaman ujian (ujian tetap berjalan): jam, peserta, kelas · ruang, ujian, sisa waktu, status jawaban, jaringan, server ujian, keamanan, baterai, HP, dan versi CBX Lock. Data dibaca dari halaman portal yang tampil tiap 5 detik selama lembar terbuka. `Offline · n belum terkirim` menunjukkan jawaban yang masih menunggu sinkronisasi. Label portal lama `Tersimpan` ditampilkan sebagai `Portal menampilkan tersimpan`. Label `Tersimpan di perangkat` atau `Terkirim ke server` hanya ditampilkan jika portal menyatakannya secara eksplisit. Jika halaman tidak dapat dibaca, status sebelumnya tidak ditampilkan sebagai status terkini.
- Tombol `Mulai ulang aplikasi` di lembar `Info` menampilkan konfirmasi di atas layar ujian. Pilih `Batal` untuk kembali ke lembar `Info`, atau `Mulai ulang` untuk keluar dari sesi dan membuka ulang aplikasi. Konfirmasi tampil di jendela ujian yang sama supaya fokus sematan layar tetap terjaga selama dialog terbuka.
- Bagian `Detail perangkat` di lembar `Info` menampilkan kapasitas tersedia dan total melalui baris `RAM` dan `Storage`. `Storage` merujuk pada volume penyimpanan internal yang dipakai CBX. Detail ini juga menampilkan profil performa yang aktif, model HP, serta versi Android, WebView, dan CBX Lock. Kapasitas dan versi WebView dibaca saat lembar dibuka.
- `Secret Admin` → `Diagnostik` → `Riwayat halaman macet` menyimpan 10 kejadian terakhir secara permanen (macet, mulai ulang, dan halaman yang terbuka setelah mulai ulang), lengkap dengan host dan IP. Riwayat ini bisa disalin untuk dikirim ke developer.
- Link ujian boleh ditulis tanpa `/` di akhir (`https://cbt.sekolah.sch.id`, `http://192.168.1.10`).
- Alamat server ujian tidak ditampilkan ke siswa: halaman error bawaan WebView diganti halaman kosong, halaman di bawah kartu error ditutup, dialog `alert`/`confirm`/`prompt` dari halaman ujian tidak berjudul alamat situs, dan detail teknis di layar persiapan tidak menyebut host. Admin tetap melihat host di diagnostik.
- Server sekolah di jaringan lokal (192.168.x.x, 10.x.x.x, `.local`) yang tidak bisa dijangkau karena HP memakai data seluler: `Mulai ujian` meminta siswa mematikan data seluler dan memakai Wi-Fi sekolah.
- Mode gelap yang menyala otomatis (Battery Saver, jadwal), keyboard OTG, atau layar lipat tidak lagi menghentikan ujian.

## Laporan ke CBX Exam System

Selama sesi ujian, CBX Lock mengirim kejadian ujian (pindah aplikasi, sematan lepas, overlay, layar terbagi, rekam layar, root, VPN, jaringan putus, halaman macet, sesi mulai/selesai, dll.) dan status berkala (sematan, jaringan, baterai) ke server ujian sekolah sendiri lewat `POST /api/lock/laporan` (kontrak v1 CBX Exam System). Admin server yang menentukan apakah laporan diterima, jeda status, dan mode uji yang meminta semua kejadian diagnostik ikut dikirim.

- Laporan CBT hanya aktif untuk URL ujian HTTPS. Gunakan URL HTTPS final dengan sertifikat valid. App Key dibatasi ke skema, host dan port ujian. Server harus memvalidasi sesi login dan otorisasi setiap permintaan karena penanda aplikasi dapat disalin. Detail halaman macet untuk server dibatasi pada indikator status dan nomor percobaan.
- Detail disaring sebelum dikirim: tanpa isi clipboard, koordinat GPS, SSID/BSSID Wi-Fi, host/URL, atau teks ketikan. ID perangkat = UUID acak per instalasi.
- Saat Android memberi sinyal pengguna meninggalkan CBX, laporan menyimpan pemicu awal dan waktu deteksi. Layar yang sempat tersembunyi tanpa bukti penyebab dicatat sebagai interupsi layar, sedangkan sematan yang lepas tetap tercatat terpisah. Kembali ke CBX saat alarm yang sama menunggu tanggapan tidak menambah kejadian App Switch baru.
- Antrean di HP (maks. 500 kejadian, 48 jam), dikirim ulang tanpa dobel. Server lama tanpa API ini (404) = tidak ada yang dikirim. Gagal kirim tidak pernah mengganggu ujian atau tampil ke siswa.
- Saat offline, antrean langsung dikirim begitu jaringan HP tersambung lagi (tanpa menunggu jeda coba ulang). Server sibuk (503 `SIBUK`/5xx): jeda 30, 60, lalu 120 detik, atau `cobaLagiDetik` server bila lebih lama. Kiriman terlalu besar (413 `BESAR`): kiriman dibagi dua sampai diterima; hanya satu kejadian yang tetap terlalu besar yang dibuang. Batas `maksKejadian`/`maksByte` dari server dipatuhi (tidak pernah di atas 50 kejadian / 64 KB).
- Emulator dan aplikasi kloning dibedakan: berjalan di dalam aplikasi kloning/ruang virtual dilaporkan `aplikasi_kloning`, selain itu `emulator`; bukti deteksinya ikut terkirim (model, fingerprint, properti QEMU, dll.).
- `Secret Admin` → `Browser ujian & aplikasi` → `Kirim laporan ke server ujian` (bawaan menyala) beserta jawaban server terakhir.

## Diagnostik Telegram

Pengguna memilih kelompok usia melalui layar netral tanpa pilihan bawaan. Opsi `Ingat pilihan di perangkat ini` tidak dicentang secara otomatis; jika dipilih, aplikasi menyimpan kelompok usia saja, bukan tanggal lahir. Pilihan yang diingat dipulihkan saat aplikasi dibuka dan setelah kembali ke beranda. Jika tidak diingat, sesi berikutnya meminta pilihan lagi. Pada HP bersama, gunakan `Pengaturan → Ganti pengguna / kelompok usia` sebelum peserta berganti; tindakan ini menghapus usia yang diingat, persetujuan, dan antrean laporan pengguna lama. Pilihan juga tersedia melalui ikon Pengaturan pada beranda native untuk HP dengan RAM kecil. Sebelum ada pilihan, dan untuk pengguna di bawah 13 tahun, aplikasi memproses pemeriksaan perangkat secara lokal dan menahan pengiriman Telegram serta inisialisasi Maps/Places. QR, screen pinning, alarm, clipboard, dan pemeriksaan geofence tetap berjalan. Tampilan area memakai ringkasan teks dan editor koordinat/GPS lokal.

Telegram dipakai untuk bantuan teknis. Peserta usia 13 tahun atau lebih atau admin dapat menekan ikon Telegram, `Kirim bantuan via Telegram`, atau tombol diagnostik yang tersedia, lalu memilih `Setuju & kirim`. Dialog persiapan yang terblokir jaringan, sematan atau pemeriksaan kesehatan menyediakan tombol bantuan bila diagnostik Telegram diaktifkan. Peringatan saat ujian (VPN, perekam layar, mirroring, split screen) tidak punya tombol Telegram karena kejadiannya dilaporkan otomatis ke CBX Exam System; saat ujian, bantuan Telegram hanya ada di kartu halaman macet. Status pemeriksaan biasa tetap tampil di HP. Peserta dapat memulai ujian tanpa menyetujui laporan Telegram. Tombol `Saya mengerti` hanya menutup alarm dan mencatat tanggapan. Kejadian awal tetap dicatat untuk CBX Exam System ketika laporan ke server tersedia.

Laporan bantuan yang gagal dikirim dapat diantrekan hingga 24 jam. Aplikasi membedakan laporan terkirim dari laporan yang masih diantrekan. Pembaruan ini membuang antrean Telegram format lama, termasuk audit dan laporan manual yang memakai format lama. Saat pengguna di bawah 13 tahun dipilih atau pengguna diganti, antrean lama dibersihkan. Pesan yang sudah diterima Telegram mengikuti kebijakan arsip sekolah. Token bawaan tetap dapat dipulihkan dari APK. Batasi hak bot dan rotasi token bila perlu.

Bluetooth dibaca melalui `Settings.Global.BLUETOOTH_ON`, tanpa permintaan izin akses perangkat Bluetooth. Perubahan dipantau lewat observer dan pemeriksaan ulang setiap detik. Status yang gagal dibaca dianggap belum aman sehingga ujian diblokir sampai dapat dipastikan mati. Diagnostik jumlah koneksi aktif ditampilkan sebagai tidak diketahui ketika Bluetooth hidup, karena aplikasi hanya membaca status lokal hidup/mati.

Kebijakan privasi dapat dibuka dari layar kelompok usia melalui `https://coblax.github.io/CBX-Lock-Android/`. Penyelenggara tetap bertanggung jawab atas izin dan pengelolaan data siswa di portal CBT serta kesesuaian konten untuk peserta. Mekanisme teknis di APK perlu dinilai bersama pengelolaan data sekolah sebelum menyatakan kepatuhan hukum anak di Play Console.

Tombol kirim diagnostik manual per item checklist mati secara default. Setelah admin menyalakannya dari `Secret Admin`, halaman persiapan menampilkan tombol untuk mengirim laporan teknis per item checklist ke Telegram support.

`Secret Admin` → `Keamanan` → `Tujuan Telegram` menyediakan kolom token bot tersamar dan Chat ID. Token bawaan tidak pernah diisikan ke kolom. `Simpan konfigurasi Telegram` menyimpan pengaturan manual langsung pada HP dengan AES-GCM dan kunci Android Keystore, di luar cadangan Android. `Kembali ke bawaan` menghapus pengaturan manual. Pergantian konfigurasi membatalkan persetujuan, menghentikan percobaan kirim berikutnya, dan menghapus antrean lama; laporan offline juga terikat ke tujuan asal sehingga tidak dialihkan ke bot/kanal baru. Berkas pengaturan yang rusak memblokir pengiriman sampai diperbaiki, tanpa diam-diam memakai tujuan bawaan. `Uji kirim` memakai konfigurasi tersimpan dan hanya mengirim pesan uji umum saat ditekan admin, tanpa data peserta. Pengguna di bawah 13 tahun tidak dapat menjalankan uji kirim. Pengaturan ini tidak menyalakan pelaporan secara otomatis.

Judul layar pemilihan usia dan dialog pemberitahuan rata tengah; paragraf penjelasan rata kanan-kiri. Tombol dan pilihan formulir mengikuti tata letak kontrolnya.

Laporan dapat berisi:

- status item checklist atau pelanggaran sesi ujian
- ringkasan perangkat & versi Android
- versi aplikasi dan status sesi ujian
- waktu dan kode kejadian untuk bagian yang dipilih, tanpa teks log bebas
- hash satu arah clipboard (tanpa isi teks clipboard) serta jarak/status area geofence (tanpa koordinat GPS mentah maupun Wi-Fi SSID/BSSID)

Laporan bantuan tidak memuat nama ujian, nama peserta, NIS, username, kelas, ruang, atau jawaban. Untuk CBX Installer, laporan error pemasangan memakai kanal teknisnya sendiri karena aplikasi ujian belum tersedia.

Data panjang akan dipotong otomatis menjadi beberapa pesan.

## Perangkat Low-RAM

Target perangkat low-end tetap didukung tanpa menghapus fungsi utama:

- profile Low aktif untuk total RAM <= 2 GB, memoryClass <= 128 MB, atau Android low-RAM
- profile Ultra aktif untuk total RAM <= 1 GB, memoryClass <= 96 MB, available RAM <= 512 MB, memory pressure dari Android, atau Android 7.x dengan RAM <= 2 GB (di Android 7 browser ujian berbagi memori dengan aplikasi)
- user bisa memilih Auto/Normal/Low/Ultra dari `Pengaturan` (ikon gear) → `Performa` → `Ubah`
- profile Low: QR decode 1024px, polling 2x lebih jarang, log diagnostik 16 event, cek server tiap 60 detik
- profile Ultra mempertahankan QR decode 720px, log diagnostik 8 event dan cek server tiap 120 detik. Interval pemeriksaan statis cepat dibatasi maksimal 4 detik. Perubahan keyboard dipantau lewat event Android.
- HP dengan memori sangat sedikit membuka beranda versi ringan (tanpa Compose) lebih dulu
- saat Android melapor memori kritis, cek server dan cek ulang jaringan berhenti 90 detik; penjagaan inti (pin, overlay, app switch, clipboard) tetap jalan
- Baseline Profile: kode persiapan, Mulai, dan sesi ujian sudah dikompilasi saat instal
- APK release hanya membawa kode native ARM (`arm64-v8a`, `armeabi-v7a`); x86_64 hanya ada di build debug/QA untuk emulator. Teks Android dari pustaka hanya dibawa dalam bahasa Inggris dan Indonesia, dan font Roboto dipotong ke huruf Latin serta simbol yang dipakai aplikasi. Karakter lain tetap tampil memakai font HP.
- Saat aplikasi dibuka, CBX tidak lagi menyiapkan font emoji (EmojiCompat), dan penyimpanan bypass terenkripsi dibuka sekali per proses. Pengecekan tanda tangan dan penghitung bypass tetap berjalan di setiap pembacaan.
- WebView dibuat saat sesi ujian dimulai; MapView/Places hanya saat editor lokasi dibuka
- cache dan komponen tidak aktif dibersihkan saat Android mengirim memory pressure
- Saat ujian berjalan pada profil Low atau Ultra, CBX memeriksa indikator tekanan RAM Android tiap menit. Pekerjaan noninti dijeda saat tekanan tinggi. WebView aktif dan cache jaringan dipertahankan. Status tekanan RAM bisa diperiksa di `Info` tanpa pop-up.
- Skrip `tools/android/lowram-qa.ps1` menyimpan PSS proses CBX dan renderer WebView yang dapat diidentifikasi di `memory-*.json`. Untuk sesi simulasi, gunakan alur `ExamRuntime` dengan durasi tunggu yang sama saat membandingkan dua build. Nilai renderer yang tidak teridentifikasi tidak dihitung sebagai nol.

## Build Project

Compile Kotlin debug:

```powershell
.\gradlew.bat :app:compileDebugKotlin
```

Build APK debug:

```powershell
.\gradlew.bat :app:assembleDebug
```

Build APK release dan CBX Installer (installer ikut membangun APK release):

```powershell
.\gradlew.bat :installer:assembleRelease
```

Release build membutuhkan konfigurasi signing di `local.properties` atau environment variable yang sesuai. APK release ditandatangani v1+v2+v3.

Hasil yang dibagikan disimpan di `dist/` (tidak di-commit):

- `CBX-Lock-Exam-v<versi>-release.apk` + `.idsig`
- `CBX-Lock-Installer-v<versi>.apk`
- `INSTALL_NOTES.txt` (ukuran, SHA-256, dan daftar perubahan)

Versi diatur di `app/build.gradle.kts` (`versionCode`, `versionName`).

### Baseline Profile

Profil ada di `app/src/main/generated/baselineProfiles/` dan perlu dibuat ulang setelah perubahan besar pada kode ujian. Jalankan di emulator API 33+ atau emulator API 28+ yang sudah `adb root`, tanpa APK release CBX Lock terpasang (tanda tangannya berbeda):

```powershell
.\gradlew.bat :app:generateBaselineProfile -Pandroid.testInstrumentationRunnerArguments.cbxAdminPassword=<password admin>
```

Password admin hanya diberikan lewat argumen perintah, jangan disimpan di kode. Tanpa password, hanya alur beranda dan persiapan yang diprofilkan.

## CBX Installer

Modul `:installer` membawa APK CBX Lock release. Sebelum pemasangan, installer memeriksa kompatibilitas HP, keutuhan file dan kecocokan fingerprint penandatangan. Jika HP tidak dapat memverifikasi paket, pemasangan dihentikan. Diagnostik Telegram installer tersedia pada build release yang mengaktifkannya.

## File Lokal Yang Tidak Boleh Di-commit

Jangan commit file sensitif atau hasil build:

- `local.properties`
- `KeyStore/`
- `dist/`
- `*.apk`
- `*.aab`
- `.gradle/`
- `.kotlin/`
- `.idea/`
- `build/`
- `app/build/`
- `app/release/`

File tersebut sudah dimasukkan ke `.gitignore`.

## Smoke Test Rekomendasi

Sebelum APK dibagikan:

- install fresh APK di beberapa merek HP, atau lewat CBX Installer
- scan QR kamera dan scan dari file
- buka link ujian tersimpan
- uji screen pinning di beberapa versi Android, termasuk menekan `No thanks` lalu `Batal`
- uji keyboard bawaan dan Gboard
- uji Bluetooth aktif/nonaktif
- uji ADB aktif/nonaktif
- uji overlay/floating app
- uji root/fake-location signal jika tersedia
- uji geofence circle dan polygon, serta ujian tanpa geofence
- uji offline lebih dari 30 detik saat ujian, dan server ujian mati lalu hidup lagi
- uji mode gelap saat ujian berjalan: `adb shell cmd uimode night yes`
- uji memori kritis: `adb shell am send-trim-memory com.coblax.examlock RUNNING_CRITICAL`
- uji Bahasa Indonesia dan English

Tes instrumentasi `CrossVersionPlatformProbeTest` membaca sinyal yang berbeda antar versi Android (SELinux, sertifikat server ujian, aplikasi kloning) dan bisa dijalankan di tiap emulator.

## Kontak

- GitHub: [https://github.com/coblax](https://github.com/coblax)
