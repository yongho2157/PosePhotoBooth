package com.gyeomsanam.balbadak.posephotobooth

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform