package com.yongho.posephotobooth.booth

/**
 * 여러 컷 중 스트립에 넣을 사진 고르기(터치). picked는 고른 순서이고 스트립에 위에서부터 이 순서로 놓인다.
 * 사진을 누르면 고르고, 고른 사진을 다시 누르면 뺀다. 다 고른 뒤에는 빼기만 된다.
 */
data class ShotSelection(val total: Int, val picked: List<Int> = emptyList()) {
    val need: Int get() = minOf(NEED, total)
    val complete: Boolean get() = total > 0 && picked.size == need

    fun toggle(index: Int): ShotSelection = when {
        index !in 0 until total -> this
        index in picked -> copy(picked = picked - index)
        complete -> this
        else -> copy(picked = picked + index)
    }

    fun clear(): ShotSelection = copy(picked = emptyList())

    companion object {
        const val NEED = 4
    }
}
