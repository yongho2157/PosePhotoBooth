package com.yongho.posephotobooth.platform

/** 플랫폼별 파일 위치와 내보내기. */
interface AppStorage {
    /** 앱 문서 폴더. iOS는 Documents(파일 앱에서 보임), Android는 앱 전용 외부 저장소. */
    val documentsDir: String

    /** 공유 시트로 파일을 내보낸다. */
    fun share(path: String)
}
