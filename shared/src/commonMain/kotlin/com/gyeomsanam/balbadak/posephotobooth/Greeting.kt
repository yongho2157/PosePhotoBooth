package com.gyeomsanam.balbadak.posephotobooth

class Greeting {
    private val platform = getPlatform()

    fun greet(): String {
        return sayHello(platform.name)
    }
}