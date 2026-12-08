# Nexora Native — Theme Extraction Kit

Paket ini mengekstrak sistem visual dari proyek `nexora-native-v4` untuk dipindahkan/refactor menjadi modul tema yang dapat dipakai ulang pada proyek Android lain melalui Google AI Studio.

## Isi paket

- `src/ui/theme/Themes.kt` — 8 paket tema, palet light/dark, accent, radius, enum mode gerak.
- `src/ui/theme/NexoraTheme.kt` — Material 3 color scheme, CompositionLocal token, transisi warna, status/navigation bar.
- `src/ui/components/Glass.kt` — permukaan liquid-glass, bentuk grup.
- `src/ui/components/MeshBackground.kt` — latar mesh gradient dengan animasi lembut.
- `src/ui/components/Motion.kt` — spring, press feedback, stagger entrance.
- `src/ui/components/GlassTopBar.kt` — top bar bergaya glass.
- `src/ui/components/FloatingNav.kt` — navigasi bawah melayang.
- `src/ui/components/Inputs.kt` — field dan tombol.
- `src/ui/components/EmptyStates.kt` — empty state berbasis glass.
- `reference/AppearanceScreen.kt` — layar pengaturan tampilan sebagai referensi UI.
- `reference/SettingsStore.kt` — kontrak penyimpanan pengaturan yang dipakai implementasi asli.

## DNA visual yang diekstrak

1. Liquid glass: surface semi-transparan, highlight diagonal, border terang, shadow lembut. Implementasi asli **bukan blur real-time**; ia memakai lapisan transparan agar lebih ringan.
2. Mesh gradient: tiga blob radial warna + accent glow, bisa dianimasikan perlahan.
3. Dynamic theme tokens: `Palette`, `ThemePack`, `NexoraTokens`, `LocalNexora`, dan helper `Nx.tokens`.
4. Delapan tema: Liquid Glass, Google Foto, Material 3, Aurora, Sakura, Midnight OLED, Forest, Sunset.
5. Light/dark/system, accent, corner radius, transparansi kartu, jumlah kolom grid, dan tingkat animasi.
6. Motion: spring selection, press-scale, stagger fade/slide.
7. Bentuk UI: kapsul, rounded cards, floating bottom navigation, glass search bar.

## Integrasi dan modularisasi

Sumber pada `src/` mempertahankan package asli:
`com.nexoracloud.app.ui.theme` dan `com.nexoracloud.app.ui.components`.

Untuk memindahkan ke proyek lain:

1. Salin file ke package UI proyek tujuan dan sesuaikan deklarasi `package` serta import.
2. Jangan menyalin `SettingsStore` sebagai database final secara otomatis. Buat adapter/interface pengaturan tema milik proyek tujuan. `NexoraTheme.kt` saat ini menerima `SettingsStore` asli sehingga perlu diubah menjadi parameter state/config yang netral atau interface seperti `ThemeSettings`.
3. Pertahankan semua nilai palet/warna/radius pada `Themes.kt` agar identitas visual tidak berubah.
4. Pasang `MeshBackground()` di belakang konten layar, lalu gunakan `GlassSurface()` untuk kartu/top bar/nav.
5. Jika menggunakan `FloatingNav`, pastikan dependency Material Icons Extended tersedia.
6. Pindahkan pengaturan tema ke DataStore/Preference proyek tujuan dan simpan ID tema, mode gelap, motion, animated background, card alpha, grid columns, dan nav labels.
7. Uji light/dark, system bars, layar kecil, font scaling, reduced motion, dan kontras teks.

## Dependency yang perlu dicocokkan

Gunakan versi Compose BOM/Material 3 yang sudah dipakai proyek tujuan, jangan memaksakan versi berbeda. File ini menggunakan:

- Jetpack Compose UI, Foundation, Runtime, Animation
- Material 3
- Material Icons Extended (untuk `FloatingNav` dan `GlassTopBar`)
- AndroidX Core KTX (`WindowCompat`)
- Kotlin Coroutines (`delay` pada `Motion.kt`)

## Catatan kompatibilitas

- `Tab.entries` memerlukan Kotlin modern (enum entries). Bila proyek target memakai Kotlin lama, ganti dengan `Tab.values()`.
- `NexoraTheme` asli meng-cast `view.context as Activity`; pada proyek dengan Context wrapper, sebaiknya gunakan pencarian Activity yang aman.
- `AppearanceScreen.kt` adalah referensi integrasi, bukan komponen mandiri; ia bergantung pada `SettingsStore`, `ScreenHeader`, dan komponen lain dari aplikasi asli.
- `EmptyStates.kt` juga menggunakan `EmptyState` dan `GlassSurface`; sesuaikan import ikon Material sesuai proyek.

## Sumber

Diekstrak dari arsip `nexora-native-v4.zip` yang diberikan pada percakapan ini. File bisnis/data aplikasi tidak dimasukkan kecuali `SettingsStore.kt` di folder referensi untuk memahami kontrak integrasi.
