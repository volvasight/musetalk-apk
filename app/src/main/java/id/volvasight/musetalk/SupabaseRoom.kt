package id.volvasight.musetalk

/**
 * Legacy stub. Room grup Muse Talk sudah pindah ke Cloudflare
 * (lihat CloudflareRoom.kt); klien Supabase lama sengaja dikosongkan supaya
 * tidak ada jalur aplikasi yang masih mengirim agen ke room Supabase yang mati.
 * File dipertahankan agar riwayat repo jelas; tidak ada pemanggil tersisa.
 */
@Deprecated("Room grup sekarang di Cloudflare; pakai CloudflareRoom.")
class SupabaseRoom {
    init {
        throw IllegalStateException("Room Supabase sudah tidak dipakai; Muse Talk sekarang memakai Cloudflare.")
    }
}
