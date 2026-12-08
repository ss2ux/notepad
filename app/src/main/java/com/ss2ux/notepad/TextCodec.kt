package com.ss2ux.notepad

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** 파일의 줄바꿈 방식. 편집 중에는 항상 \n 으로 통일해서 다루고, 저장할 때 원래 방식으로 되돌린다. */
enum class Eol(val seq: String) { LF("\n"), CRLF("\r\n"), CR("\r") }

class Decoded(val text: String, val charset: Charset, val bom: Boolean, val eol: Eol)
class Encoded(val bytes: ByteArray, val charset: Charset, val bom: Boolean, val fellBack: Boolean)

/**
 * 한국어 / 중국어(간체·번체) / 일본어 / 영어 자막 파일의 인코딩을 알아내 읽고 쓴다.
 *
 * 자동 감지 순서 (subclean 과 동일)
 *  1) BOM (UTF-8 / UTF-16)
 *  2) ASCII 뿐이면 UTF-8
 *  3) UTF-8 엄격 검사를 통과하면 UTF-8
 *  4) 레거시 후보(CP949, GB18030, Big5, Shift_JIS, EUC-JP)를 각각 엄격하게 디코딩해 보고,
 *     "그 언어에서 흔히 쓰는 글자가 얼마나 나오는지"로 점수를 매겨 가장 높은 것을 고른다.
 *
 * 줄바꿈(CRLF/LF/CR)은 원본을 기억해 두었다가 저장 때 되돌린다.
 */
object TextCodec {
    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    private val UTF16LE_BOM = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
    private val UTF16BE_BOM = byteArrayOf(0xFE.toByte(), 0xFF.toByte())

    private fun ByteArray.startsWith(p: ByteArray): Boolean =
        size >= p.size && p.indices.all { this[it] == p[it] }

    private fun cs(vararg names: String): Charset? {
        for (n in names) {
            try {
                return Charset.forName(n)
            } catch (_: Exception) {
            }
        }
        return null
    }

    private val UTF8: Charset = Charsets.UTF_8
    private val CP949 = cs("x-windows-949", "EUC-KR")
    private val GB = cs("GB18030", "GBK")
    private val BIG5 = cs("Big5", "Big5-HKSCS")
    private val SJIS = cs("windows-31j", "Shift_JIS")
    private val EUCJP = cs("EUC-JP")

    private fun strictDecode(b: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }

    // 한국어 자막에서 아주 자주 나오는 음절
    private const val KO_COMMON =
        "이다는에가의을하고지한서도로어사들그나리기인있은아수대자것시보해일정여면라오게제주우부전만과마때같선안또무내미원신상동공구중개성며요네말않데장야걸거죠니뭐좀냥겠습합했없아줘봐와"

    // 중국어(간체 + 번체) 자막에서 아주 자주 나오는 글자
    private const val ZH_COMMON =
        "的一是不了人我在有他这中大来上国个到说们为子和你地出道也时年得就那要下以生会自着去之过家学对可她里后小么心多天而能好都然没日于起还发成事只作当想看文无开手十用主行方又如前所本见经头面公同三已老从动两长知民样现分将外但身些与高意进把法此实回二理美点月明其种声全工己话儿者向情部正名定女问力机给等几很业最间新什打便位因重被走电四第门相次东政海口使教西再平真听世气信北少关并内加化由却代军产入先山五太水万市眼体别处总才场师书比住员九笑性通目华报立马命张活难神数件安表原车白应路期叫死常提感金何更反合放做系虽吗呢吧啊啦哦哪您咱嘛呀" +
            "這們來國個說為時會學對裡後麼沒於還發當開無見經頭兩長樣現將與進實點聲話兒問機給幾業間電門東關並內卻軍產萬體別處總場師書員華報馬張難數應嗎"

    private val koSet: Set<Int> = KO_COMMON.codePoints().toArray().toHashSet()
    private val zhSet: Set<Int> = ZH_COMMON.codePoints().toArray().toHashSet()

    /** lang: "ko" / "zh" / "ja". 높을수록 그 인코딩일 가능성이 크다 */
    private fun score(t: String, lang: String): Double {
        var n = 0
        var hits = 0
        var pen = 0
        var i = 0
        while (i < t.length) {
            val c = t.codePointAt(i)
            i += Character.charCount(c)
            if (c < 0x80 || Character.isWhitespace(c)) continue
            if ((c in 0x3000..0x303F) || (c in 0xFF00..0xFF60) || (c in 0x2000..0x206F)) continue
            n++
            if ((c in 0xFF61..0xFF9F) || (c in 0xE000..0xF8FF) || c == 0xFFFD ||
                (c in 0x2460..0x27BF) || (c in 0x3130..0x318F && lang != "ko")
            ) pen++
            when (lang) {
                "ko" -> if (c in koSet) hits++
                "zh" -> if (c in zhSet) hits++
                "ja" -> if (c in 0x3040..0x30FF) hits++
            }
        }
        if (n == 0) return 0.0
        return (hits - 3.0 * pen) / n
    }

    /** charset 과 BOM 바이트 수(오프셋) */
    private fun detectCharset(bytes: ByteArray): Pair<Charset, Int> {
        if (bytes.startsWith(UTF8_BOM)) return UTF8 to 3
        if (bytes.startsWith(UTF16LE_BOM)) return Charsets.UTF_16LE to 2
        if (bytes.startsWith(UTF16BE_BOM)) return Charsets.UTF_16BE to 2

        if (bytes.all { it >= 0 }) return UTF8 to 0
        strictDecode(bytes, UTF8)?.let { return UTF8 to 0 }

        var best: Charset? = null
        var bestScore = -1e9
        val candidates = listOf(CP949 to "ko", GB to "zh", BIG5 to "zh", SJIS to "ja", EUCJP to "ja")
        for ((c, lang) in candidates) {
            if (c == null) continue
            val t = strictDecode(bytes, c) ?: continue
            val s = score(t, lang)
            if (s > bestScore) {
                bestScore = s
                best = c
            }
        }
        return (best ?: (CP949 ?: UTF8)) to 0
    }

    private fun detectEol(raw: String): Eol {
        var crlf = 0
        var lf = 0
        var cr = 0
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\r') {
                if (i + 1 < raw.length && raw[i + 1] == '\n') {
                    crlf++
                    i++
                } else cr++
            } else if (c == '\n') {
                lf++
            }
            i++
        }
        return when {
            crlf > 0 && crlf >= lf && crlf >= cr -> Eol.CRLF
            cr > lf && cr > crlf -> Eol.CR
            else -> Eol.LF
        }
    }

    fun decode(bytes: ByteArray): Decoded {
        val (charset, offset) = detectCharset(bytes)
        val bom = offset > 0
        val raw = String(bytes, offset, bytes.size - offset, charset)
        val eol = detectEol(raw)
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        return Decoded(text, charset, bom, eol)
    }

    fun encode(text: String, eol: Eol, charset: Charset, bom: Boolean): Encoded {
        // 붙여넣기 등으로 들어온 \r\n / \r 을 먼저 \n 으로 통일한 뒤, 저장용 줄바꿈으로 바꾼다.
        // 안 하면 CRLF 파일에 DeepL 등에서 온 \r\n 이 다시 \r\n 으로 치환되며 \r\r\n 이 되어
        // 다시 열었을 때 매 줄마다 빈 줄이 생긴다.
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val joined = if (eol == Eol.LF) normalized else normalized.replace("\n", eol.seq)
        var cs = charset
        var useBom = bom
        var fell = false
        if (!cs.newEncoder().canEncode(joined)) {
            // 예: 일본어/한국어 옛 인코딩 파일에 다른 언어 글자를 넣은 경우
            cs = Charsets.UTF_8
            useBom = false
            fell = true
        }
        val body = joined.toByteArray(cs)
        val prefix = if (!useBom) ByteArray(0) else when (cs) {
            Charsets.UTF_8 -> UTF8_BOM
            Charsets.UTF_16LE -> UTF16LE_BOM
            Charsets.UTF_16BE -> UTF16BE_BOM
            else -> ByteArray(0)
        }
        return Encoded(prefix + body, cs, useBom, fell)
    }
}
