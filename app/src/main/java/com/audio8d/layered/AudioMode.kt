package com.audio8d.layered

enum class AudioMode(
    val id: String,
    val label: String,
    val activeBgHex: Int,
    val activeBorderHex: Int,
    val activeDotHex: Int,
    val activeTextHex: Int
) {
    LAYERED_7000D(
        id = "7000d_layered",
        label = "7000D LAYERED",
        activeBgHex = 0xFF231A42.toInt(),
        activeBorderHex = 0xFF826CE8.toInt(),
        activeDotHex = 0xFFA48FFF.toInt(),
        activeTextHex = 0xFFEBE4FF.toInt()
    ),
    HALL_8D(
        id = "8d_hall",
        label = "8D HALL",
        activeBgHex = 0xFF143029.toInt(),
        activeBorderHex = 0xFF4C9B83.toInt(),
        activeDotHex = 0xFF5CE0B5.toInt(),
        activeTextHex = 0xFFC2F7E5.toInt()
    ),
    THEATER_3D(
        id = "3d_theater",
        label = "3D THEATER",
        activeBgHex = 0xFF162642.toInt(),
        activeBorderHex = 0xFF5887C7.toInt(),
        activeDotHex = 0xFF77ADFF.toInt(),
        activeTextHex = 0xFFD2E4FF.toInt()
    ),
    OLD_SONG_REMASTER(
        id = "old_song_remaster",
        label = "OLD SONG REMASTER",
        activeBgHex = 0xFF332312.toInt(),
        activeBorderHex = 0xFFC28D48.toInt(),
        activeDotHex = 0xFFF0B25D.toInt(),
        activeTextHex = 0xFFFFE3B8.toInt()
    ),
    OFF(
        id = "off",
        label = "OFF",
        activeBgHex = 0xFF1F2B3D.toInt(),
        activeBorderHex = 0xFF7086A3.toInt(),
        activeDotHex = 0xFFC8D6E8.toInt(),
        activeTextHex = 0xFFF0F5FB.toInt()
    );

    companion object {
        val DEFAULT: AudioMode = LAYERED_7000D

        fun fromId(id: String?): AudioMode =
            entries.firstOrNull { it.id == id } ?: OFF
    }
}
