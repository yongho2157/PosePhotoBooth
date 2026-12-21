package com.yongho.posephotobooth.qr

/**
 * QR 코드(모델 2) 인코더. 바이트 모드만 쓴다(URL용).
 *
 * 화면(Compose Canvas)과 감열 출력(1비트 이미지)에 같이 쓰려고 칸 행렬만 만든다.
 * 구성은 Project Nayuki의 QR Code generator(MIT)를 따랐다.
 */
class QrCode private constructor(
    val version: Int,
    val ecc: Ecc,
    val mask: Int,
    private val modules: Array<BooleanArray>,
) {
    /** 한 변의 칸 수. */
    val size: Int get() = modules.size

    /** (x, y) 칸이 검정이면 true. x는 열, y는 행. 밖이면 false(조용한 여백). */
    operator fun get(x: Int, y: Int): Boolean = x in 0 until size && y in 0 until size && modules[y][x]

    /** 오류 정정 수준. formatBits는 형식 정보에 들어가는 값이다. */
    enum class Ecc(val formatBits: Int) { LOW(1), MEDIUM(0), QUARTILE(3), HIGH(2) }

    companion object {
        /**
         * @param mask 0~7이면 그 마스크를 쓴다. null이면 벌점이 가장 낮은 것을 고른다.
         * @throws IllegalArgumentException 버전 40에도 안 들어가면.
         */
        fun encode(text: String, ecc: Ecc = Ecc.MEDIUM, mask: Int? = null): QrCode {
            require(mask == null || mask in 0..7) { "mask must be 0..7" }
            val data = text.encodeToByteArray()
            val version = (1..40).firstOrNull { v -> 4 + countBits(v) + data.size * 8 <= dataCodewords(v, ecc) * 8 }
                ?: throw IllegalArgumentException("text too long for a QR code (${data.size} bytes)")

            val bits = BitBuffer()
            bits.append(0b0100, 4) // 바이트 모드
            bits.append(data.size, countBits(version))
            data.forEach { bits.append(it.toInt() and 0xFF, 8) }
            val capacity = dataCodewords(version, ecc) * 8
            bits.append(0, minOf(4, capacity - bits.size)) // 끝 표시
            bits.append(0, (8 - bits.size % 8) % 8)
            var pad = 0xEC
            while (bits.size < capacity) {
                bits.append(pad, 8)
                pad = pad xor 0xEC xor 0x11
            }

            val grid = Grid(version)
            grid.drawFunctionPatterns(ecc)
            grid.drawCodewords(addEccAndInterleave(bits.toBytes(), version, ecc))
            val chosen = mask ?: (0..7).minBy { m ->
                grid.applyMask(m)
                grid.drawFormatBits(ecc, m)
                val p = grid.penalty()
                grid.applyMask(m) // XOR이라 한 번 더 하면 되돌아간다.
                p
            }
            grid.applyMask(chosen)
            grid.drawFormatBits(ecc, chosen)
            return QrCode(version, ecc, chosen, grid.modules)
        }

        /** 바이트 모드 글자 수 칸의 비트 수. */
        private fun countBits(version: Int) = if (version <= 9) 8 else 16

        private fun rawDataModules(version: Int): Int {
            var result = (16 * version + 128) * version + 64
            if (version >= 2) {
                val align = version / 7 + 2
                result -= (25 * align - 10) * align - 55
                if (version >= 7) result -= 36
            }
            return result
        }

        private fun dataCodewords(version: Int, ecc: Ecc): Int =
            rawDataModules(version) / 8 - ECC_PER_BLOCK[ecc.ordinal][version] * BLOCKS[ecc.ordinal][version]

        /** 데이터를 블록으로 나누고 블록마다 리드-솔로몬 정정 부호를 붙여 섞는다. */
        private fun addEccAndInterleave(data: ByteArray, version: Int, ecc: Ecc): ByteArray {
            val numBlocks = BLOCKS[ecc.ordinal][version]
            val eccLen = ECC_PER_BLOCK[ecc.ordinal][version]
            val raw = rawDataModules(version) / 8
            val numShort = numBlocks - raw % numBlocks
            val shortLen = raw / numBlocks
            val divisor = ReedSolomon.divisor(eccLen)

            val blocks = ArrayList<ByteArray>(numBlocks)
            var k = 0
            for (i in 0 until numBlocks) {
                val len = shortLen - eccLen + if (i < numShort) 0 else 1
                val dat = data.copyOfRange(k, k + len)
                k += len
                val block = dat.copyOf(shortLen + 1)
                ReedSolomon.remainder(dat, divisor).copyInto(block, block.size - eccLen)
                blocks += block
            }
            val out = ByteArray(raw)
            var n = 0
            for (i in 0 until shortLen + 1) {
                for (j in 0 until numBlocks) {
                    // 짧은 블록에는 데이터 끝 바로 뒤 칸이 없다.
                    if (i != shortLen - eccLen || j >= numShort) out[n++] = blocks[j][i]
                }
            }
            return out
        }

        // 표 값은 QR 표준(ISO/IEC 18004) 표 9. 0번은 쓰지 않는다. 행 순서는 Ecc 순서(L, M, Q, H).
        private val ECC_PER_BLOCK = arrayOf(
            intArrayOf(-1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
            intArrayOf(-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28),
            intArrayOf(-1, 13, 22, 18, 26, 18, 24, 18, 22, 20, 24, 28, 26, 24, 20, 30, 24, 28, 28, 26, 30, 28, 30, 30, 30, 30, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
            intArrayOf(-1, 17, 28, 22, 16, 22, 28, 26, 26, 24, 28, 24, 28, 22, 24, 24, 30, 28, 28, 26, 28, 30, 24, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
        )
        private val BLOCKS = arrayOf(
            intArrayOf(-1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25),
            intArrayOf(-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49),
            intArrayOf(-1, 1, 1, 2, 2, 4, 4, 6, 6, 8, 8, 8, 10, 12, 16, 12, 17, 16, 18, 21, 20, 23, 23, 25, 27, 29, 34, 34, 35, 38, 40, 43, 45, 48, 51, 53, 56, 59, 62, 65, 68),
            intArrayOf(-1, 1, 1, 2, 4, 4, 4, 5, 6, 8, 8, 11, 11, 16, 16, 18, 16, 19, 21, 25, 25, 25, 34, 30, 32, 35, 37, 40, 42, 45, 48, 51, 54, 57, 60, 63, 66, 70, 74, 77, 81),
        )
    }

    /** 칸 행렬과 '기능 칸'(찾기·정렬·타이밍·형식 정보) 표시. */
    private class Grid(val version: Int) {
        val size = version * 4 + 17
        val modules = Array(size) { BooleanArray(size) }
        private val isFunction = Array(size) { BooleanArray(size) }

        private fun setFunction(x: Int, y: Int, dark: Boolean) {
            modules[y][x] = dark
            isFunction[y][x] = true
        }

        fun drawFunctionPatterns(ecc: Ecc) {
            for (i in 0 until size) {
                setFunction(6, i, i % 2 == 0)
                setFunction(i, 6, i % 2 == 0)
            }
            drawFinder(3, 3)
            drawFinder(size - 4, 3)
            drawFinder(3, size - 4)
            val align = alignmentPositions()
            val last = align.size - 1
            for (i in align.indices) {
                for (j in align.indices) {
                    // 찾기 패턴과 겹치는 세 모서리는 건너뛴다.
                    if ((i == 0 && j == 0) || (i == 0 && j == last) || (i == last && j == 0)) continue
                    drawAlignment(align[i], align[j])
                }
            }
            drawFormatBits(ecc, 0) // 자리만 잡아 둔다. 마스크를 고른 뒤 다시 그린다.
            drawVersionBits()
        }

        private fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val x = cx + dx
                    val y = cy + dy
                    if (x !in 0 until size || y !in 0 until size) continue
                    val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    setFunction(x, y, dist != 2 && dist != 4)
                }
            }
        }

        private fun drawAlignment(cx: Int, cy: Int) {
            for (dy in -2..2) {
                for (dx in -2..2) {
                    setFunction(cx + dx, cy + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
                }
            }
        }

        private fun alignmentPositions(): IntArray {
            if (version == 1) return IntArray(0)
            val num = version / 7 + 2
            val step = (version * 8 + num * 3 + 5) / (num * 4 - 4) * 2
            val result = IntArray(num)
            result[0] = 6
            var pos = size - 7
            for (i in num - 1 downTo 1) {
                result[i] = pos
                pos -= step
            }
            return result
        }

        fun drawFormatBits(ecc: Ecc, mask: Int) {
            val data = ecc.formatBits shl 3 or mask
            var rem = data
            repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
            val bits = (data shl 10 or rem) xor 0x5412
            fun bit(i: Int) = (bits ushr i) and 1 != 0

            for (i in 0..5) setFunction(8, i, bit(i))
            setFunction(8, 7, bit(6))
            setFunction(8, 8, bit(7))
            setFunction(7, 8, bit(8))
            for (i in 9 until 15) setFunction(14 - i, 8, bit(i))

            for (i in 0 until 8) setFunction(size - 1 - i, 8, bit(i))
            for (i in 8 until 15) setFunction(8, size - 15 + i, bit(i))
            setFunction(8, size - 8, true) // 늘 검정인 칸
        }

        private fun drawVersionBits() {
            if (version < 7) return
            var rem = version
            repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
            val bits = version shl 12 or rem
            for (i in 0 until 18) {
                val dark = (bits ushr i) and 1 != 0
                val a = size - 11 + i % 3
                val b = i / 3
                setFunction(a, b, dark)
                setFunction(b, a, dark)
            }
        }

        /** 오른쪽 아래부터 두 열씩 위아래로 지그재그로 채운다. 6번 열(세로 타이밍)은 건너뛴다. */
        fun drawCodewords(data: ByteArray) {
            var i = 0
            var right = size - 1
            while (right >= 1) {
                if (right == 6) right = 5
                for (vert in 0 until size) {
                    for (j in 0 until 2) {
                        val x = right - j
                        val upward = ((right + 1) and 2) == 0
                        val y = if (upward) size - 1 - vert else vert
                        if (!isFunction[y][x] && i < data.size * 8) {
                            modules[y][x] = (data[i ushr 3].toInt() ushr (7 - (i and 7))) and 1 != 0
                            i++
                        }
                    }
                }
                right -= 2
            }
        }

        fun applyMask(mask: Int) {
            for (y in 0 until size) {
                for (x in 0 until size) {
                    if (isFunction[y][x]) continue
                    val invert = when (mask) {
                        0 -> (x + y) % 2 == 0
                        1 -> y % 2 == 0
                        2 -> x % 3 == 0
                        3 -> (x + y) % 3 == 0
                        4 -> (x / 3 + y / 2) % 2 == 0
                        5 -> x * y % 2 + x * y % 3 == 0
                        6 -> (x * y % 2 + x * y % 3) % 2 == 0
                        else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                    }
                    if (invert) modules[y][x] = !modules[y][x]
                }
            }
        }

        /** 표준의 마스크 벌점(N1 연속, N2 2×2, N3 찾기 패턴 닮은꼴, N4 검정 비율). */
        fun penalty(): Int {
            var result = 0
            for (line in 0 until 2) {
                for (a in 0 until size) {
                    var runColor = false
                    var run = 0
                    for (b in 0 until size) {
                        val c = if (line == 0) modules[a][b] else modules[b][a]
                        if (b > 0 && c == runColor) {
                            run++
                            if (run == 5) result += 3 else if (run > 5) result++
                        } else {
                            runColor = c
                            run = 1
                        }
                        // 1:1:3:1:1 검정 패턴 앞이나 뒤에 흰 칸 4개
                        if (b >= 10) {
                            fun m(k: Int) = if (line == 0) modules[a][b - 10 + k] else modules[b - 10 + k][a]
                            val core = m(4) && !m(5) && m(6) && m(7) && m(8) && !m(9) && m(10)
                            val coreRev = m(0) && !m(1) && m(2) && m(3) && m(4) && !m(5) && m(6)
                            if ((core && !m(0) && !m(1) && !m(2) && !m(3)) ||
                                (coreRev && !m(7) && !m(8) && !m(9) && !m(10))
                            ) {
                                result += 40
                            }
                        }
                    }
                }
            }
            for (y in 0 until size - 1) {
                for (x in 0 until size - 1) {
                    val c = modules[y][x]
                    if (c == modules[y][x + 1] && c == modules[y + 1][x] && c == modules[y + 1][x + 1]) result += 3
                }
            }
            val dark = modules.sumOf { row -> row.count { it } }
            val total = size * size
            val k = (kotlin.math.abs(dark * 20 - total * 10) + total - 1) / total - 1
            result += k * 10
            return result
        }
    }

    private class BitBuffer {
        private val bits = ArrayList<Boolean>()
        val size: Int get() = bits.size

        fun append(value: Int, length: Int) {
            for (i in length - 1 downTo 0) bits += (value ushr i) and 1 != 0
        }

        fun toBytes(): ByteArray {
            val out = ByteArray(bits.size / 8)
            bits.forEachIndexed { i, b -> if (b) out[i / 8] = (out[i / 8].toInt() or (0x80 ushr (i % 8))).toByte() }
            return out
        }
    }

    /** GF(2^8), 원시 다항식 x^8 + x^4 + x^3 + x^2 + 1 (0x11D). */
    private object ReedSolomon {
        fun divisor(degree: Int): IntArray {
            val result = IntArray(degree)
            result[degree - 1] = 1
            var root = 1
            repeat(degree) {
                for (j in result.indices) {
                    result[j] = multiply(result[j], root)
                    if (j + 1 < result.size) result[j] = result[j] xor result[j + 1]
                }
                root = multiply(root, 0x02)
            }
            return result
        }

        fun remainder(data: ByteArray, divisor: IntArray): ByteArray {
            val result = IntArray(divisor.size)
            for (b in data) {
                val factor = (b.toInt() and 0xFF) xor result[0]
                for (i in 0 until result.size - 1) result[i] = result[i + 1]
                result[result.size - 1] = 0
                for (i in result.indices) result[i] = result[i] xor multiply(divisor[i], factor)
            }
            return ByteArray(result.size) { result[it].toByte() }
        }

        private fun multiply(x: Int, y: Int): Int {
            var z = 0
            for (i in 7 downTo 0) {
                z = (z shl 1) xor ((z ushr 7) * 0x11D)
                z = z xor (((y ushr i) and 1) * x)
            }
            return z
        }
    }
}
