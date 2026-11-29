package com.yongho.posephotobooth.cloud

/**
 * 컬러 원본을 올리고 기한이 지나면 만료되는 링크를 돌려준다(2단계).
 * 저장소는 미정이다(후보: Supabase Storage, Firebase Storage). 개인 정보는 받지 않는다.
 */
interface CloudUploader {
    /** @return 내려받기 링크. 실패하면 null. */
    suspend fun upload(jpeg: ByteArray): String?
}

/** 1단계 스텁: 아무것도 올리지 않는다. */
object NoopCloudUploader : CloudUploader {
    override suspend fun upload(jpeg: ByteArray): String? = null // TODO: 2단계에서 저장소를 정하고 구현
}
