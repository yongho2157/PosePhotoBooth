package com.yongho.posephotobooth.photo

/**
 * 스트립에 찍을 날짜(예: 2026.11.30). 날짜 라이브러리 없이 계산한다.
 * 부스는 한국에서만 쓰므로 기본은 한국 시간(UTC+9)이다.
 */
fun boothDate(epochMs: Long, utcOffsetHours: Int = 9): String {
    val days = (epochMs + utcOffsetHours * 3_600_000L).floorDiv(86_400_000L)
    // Howard Hinnant의 civil_from_days
    val z = days + 719_468
    val era = (if (z >= 0) z else z - 146_096) / 146_097
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val day = doy - (153 * mp + 2) / 5 + 1
    val month = if (mp < 10) mp + 3 else mp - 9
    val year = yoe + era * 400 + if (month <= 2) 1 else 0
    return "$year.${month.toString().padStart(2, '0')}.${day.toString().padStart(2, '0')}"
}
