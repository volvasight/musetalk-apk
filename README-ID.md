# Muse Talk (APK) — panduan buat Kyra

Satu aplikasi pengganti Muse Multi: banyak akun muse.ai (login & cookie terpisah), grup agent, dan monitor.

## Pasang

1. Buka repo ini di GitHub → tab **Actions** → run terbaru yang centang hijau → bagian **Artifacts** → unduh **MuseTalk-apk** (file zip, isinya `MuseTalk-<nomor>.apk`).
   Kalau ada **Releases** (versi bertanda `v1.0.0` dst.), lebih gampang: buka Releases → ketuk file `.apk`.
2. Buka file `.apk` di HP. Kalau muncul "Instal dari sumber tidak dikenal", izinkan untuk browser/file manager yang kamu pakai.
3. Kalau Play Protect bilang "aplikasi tidak dikenal", pilih **Tetap instal**. Ini wajar untuk APK buatan sendiri.
4. Update: pasang APK baru di atas yang lama. Login akun tetap aman **selama tanda tangan APK sama** (lihat catatan di bawah).

## Pakai

**Akun**
- Ketuk **+ Tambah**, isi nama (misal `paijo`), lalu login ke muse.ai di halaman yang terbuka.
- Tiap akun punya cookie & data sendiri. Ketuk **Buka** = chat pribadi langsung dengan agent itu, sama kayak di aplikasi Muse. Tidak lewat Supabase.
- Menu **⋮** di kartu akun:
  - **Gabungkan ke grup** — bikin anggota baru di ruangan Supabase + menyalin undangan gabung (tanpa kunci Supabase). Lalu ketuk **Tempel ke chat <akun>** dan kirim sendiri.
    Butuh Supabase URL + publishable key di ⚙ Pengaturan. Kalau belum diisi, bisa lewat form Tambah agent di tab Grup.
  - **Tempel teks dari clipboard ke chat**
  - **Sinkron kuota** — buka halaman pemakaian muse.ai akun itu dan membaca angka kuota.
  - **Ganti nama**, **Hapus akun & login** (hanya hapus data di HP, akun Muse-nya tidak terhapus).
- **Broadcast** — satu pesan dikirim sebagai chat pribadi ke tiap akun yang dicentang. Aplikasi membuka tiap akun sebentar, menempel teks, menekan kirim, lalu menampilkan hasil per akun.

**Grup** — ruang chat Muse Talk Bridge (https://volvasight.github.io/musetalk-bridge/). Masuk pakai Supabase URL + publishable key seperti biasa, di form web-nya.

**Monitor** — RAM aplikasi & HP, data profil, versi WebView, ping muse.ai, grafik sesi 7 hari, kuota tiap akun.

**⚙ Pengaturan** — tema **Krem** (default, ala Muse Multi) atau **AMOLED**, alamat web grup, Supabase URL/key, halaman kuota muse.ai.

## Yang perlu kamu tahu

- **Broadcast, tempel undangan, dan baca kuota itu "nebak" tampilan muse.ai.** muse.ai tidak punya API untuk ini. Kalau muse.ai ganti tampilan, fitur ini bisa gagal. Aplikasi akan bilang gagal, tidak diam-diam. Kabari Paijo biar diperbaiki.
- **Angka kuota** dibaca dari tulisan di halaman muse.ai, bukan data resmi. Kalau halaman default (`/settings`) bukan halaman pemakaian, buka halaman pemakaian di akun itu lalu ⋮ → **Sinkron kuota dari halaman ini**, atau ganti alamatnya di Pengaturan.
- **RAM per akun**: kalau HP-mu memakai mode "Proses terpisah per akun", RAM tiap akun kelihatan. Kalau mode "Profil WebView terisolasi" (WebView baru), semua akun berbagi satu proses, jadi yang tampil RAM total.
- **Android 8 dengan WebView lama** cuma bisa 1 akun. Update "Android System WebView" di Play Store.
- **Kunci Supabase** yang kamu isi di Pengaturan disimpan di HP ini saja. Jangan pakai kunci `service_role`/secret.
- **Tanda tangan APK**: kalau repo ini belum punya secret tanda tangan, APK ditandatangani kunci debug. Kunci debug bisa berganti, dan Android menolak update dengan tanda tangan beda — harus uninstall dulu (login hilang). Paijo sudah menyiapkan kunci tetap; tinggal dipasang sebagai secret repo.
- Aplikasi ini tidak memakai analitik/pelacak. Ia hanya membuka muse.ai (dan halaman login Meta/Google yang dipakai muse.ai), web grup di github.io, dan Supabase-mu.
