package com.mejdi14.kmp_videos_playground

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform