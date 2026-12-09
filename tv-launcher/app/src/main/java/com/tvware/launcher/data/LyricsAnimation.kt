package com.tvware.launcher.data

import java.util.Locale

enum class LyricsAnimation {
    KARAOKE,
    APPLE,
    ;

    companion object {
        fun parse(raw: String?): LyricsAnimation =
            runCatching { valueOf(raw.orEmpty().trim().uppercase(Locale.ROOT)) }
                .getOrDefault(KARAOKE)
    }
}
