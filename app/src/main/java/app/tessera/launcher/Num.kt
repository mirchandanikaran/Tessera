package app.tessera.launcher

import java.text.Normalizer

/** One entry of the call history, or several neighbouring ones from the same number. */
data class CallItem(
    val ids: List<Long>, val number: String, val hidden: Boolean, val type: Int, val date: Long,
    val seconds: Long, val account: String?, val fresh: Boolean = false,
)

/** Rules for phone numbers, kept free of Android so they can be tested on their own. */
object Num {
    /** What makes two spellings of a number the same line: +91 98765 43210, 098765 43210 and 9876543210 all match. */
    fun key(s: String?): String {
        val t = s.orEmpty().trim()
        if (t.any(Char::isLetter)) return t.uppercase()
        val d = t.filter(Char::isDigit)
        return if (d.length > 10) d.takeLast(10) else d
    }

    /** Business names such as AX-MYBANK send texts but can't be answered. */
    fun canReply(s: String) = s.isNotBlank() && s.none(Char::isLetter) && s.any(Char::isDigit)

    /** Keeps only what can be dialled. */
    fun clean(s: String) = buildString {
        for (c in s) if (c in '0'..'9' || c == '*' || c == '#' || c == ',' || c == ';' || (c == '+' && isEmpty())) append(c)
        else if (c.isDigit()) append(Character.getNumericValue(c))
    }

    private fun digit(c: Char) = when (c) {
        in 'a'..'c' -> '2'; in 'd'..'f' -> '3'; in 'g'..'i' -> '4'; in 'j'..'l' -> '5'
        in 'm'..'o' -> '6'; in 'p'..'s' -> '7'; in 't'..'v' -> '8'; in 'w'..'z' -> '9'
        in '0'..'9' -> c
        else -> null
    }

    private fun digits(word: String) = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD).mapNotNull(::digit).joinToString("")

    /** True if [typed] spells the start of any word in [name] on the keypad: 5646 finds "John Smith", as does 76484. */
    fun spells(name: String, typed: String): Boolean {
        if (typed.isEmpty() || typed.any { it !in '0'..'9' }) return false
        val words = name.split(' ', '-', '.', '(', ')').filter { it.isNotBlank() }.map(::digits)
        return words.indices.any { i -> words[i].isNotEmpty() && words.drop(i).joinToString("").startsWith(typed) }
    }

    /** Folds runs of the same kind of call with the same person into one row. */
    fun group(calls: List<CallItem>): List<CallItem> {
        val out = ArrayList<CallItem>()
        for (c in calls) {
            val last = out.lastOrNull()
            if (last != null && last.type == c.type && last.hidden == c.hidden && key(last.number) == key(c.number))
                out[out.size - 1] = last.copy(ids = last.ids + c.ids, fresh = last.fresh || c.fresh)
            else out += c
        }
        return out
    }

    fun length(seconds: Long) = when {
        seconds < 60 -> "$seconds sec"
        seconds < 3600 -> "${seconds / 60} min ${seconds % 60} sec"
        else -> "${seconds / 3600} hr ${seconds % 3600 / 60} min"
    }

    /** Who sent a picture message, dug out of the raw notice. The rest of that format isn't read. */
    fun mmsSender(pdu: ByteArray): String? {
        val s = String(pdu, Charsets.ISO_8859_1)
        val end = s.indexOf("/TYPE=PLMN").takeIf { it > 0 } ?: return null
        return s.substring(0, end).takeLastWhile { it.isDigit() || it == '+' }.takeIf { it.length >= 3 }
    }

    /** 0x8C is "message type" and 0x82 "a message is waiting"; delivery reports arrive the same way and are skipped. */
    fun isMmsNotice(pdu: ByteArray) = pdu.size > 2 && pdu[0] == 0x8C.toByte() && pdu[1] == 0x82.toByte()
}
