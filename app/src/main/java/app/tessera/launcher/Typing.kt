package app.tessera.launcher

/** What a key does. */
enum class KeyKind { CHAR, SHIFT, DELETE, PAGE, SPACE, ENTER }
/** The pages of the keyboard. */
enum class Board { LETTERS, SYMBOLS, MORE, PAD, EMOJI }

/** One key. [goes] is the board a PAGE key switches to; [alts] are offered when the key is held. */
class Key(val out: String, val weight: Float = 1f, val kind: KeyKind = KeyKind.CHAR, val goes: Board? = null, val alts: String = "")

/** What is on each board, and the small rules of typing. No Android in here, so it can be unit tested. */
object Typing {
    private val ALTS = mapOf(
        'q' to "1", 'w' to "2", 'e' to "3éèêë", 'r' to "4", 't' to "5", 'y' to "6ýÿ", 'u' to "7úùûü", 'i' to "8íìîï", 'o' to "9óòôöõø", 'p' to "0",
        'a' to "áàâäãåæ", 's' to "ßśš", 'd' to "ð", 'l' to "ł", 'z' to "žźż", 'c' to "çćč", 'n' to "ñń",
        '.' to "?!:;'\"-", ',' to ";:", '$' to "€£¥₹¢", '-' to "–—_", '?' to "¿", '!' to "¡", '0' to "°", '/' to "\\",
    )
    private fun chars(s: String) = s.map { Key(it.toString(), alts = ALTS[it].orEmpty()) }
    private val del = Key("", 1.5f, KeyKind.DELETE)
    private val enter = Key("", 1.5f, KeyKind.ENTER)

    fun rows(board: Board, comma: String = ",", phone: Boolean = false): List<List<Key>> {
        fun last(label: String, goes: Board) = listOf(
            Key(label, 1.5f, KeyKind.PAGE, goes), Key("smile", 1f, KeyKind.PAGE, Board.EMOJI),
            Key(comma, alts = ALTS[comma[0]].orEmpty()), Key(" ", 4f, KeyKind.SPACE), chars(".")[0], enter,
        )
        return when (board) {
            Board.LETTERS -> listOf(chars("qwertyuiop"), chars("asdfghjkl"), listOf(Key("", 1.5f, KeyKind.SHIFT)) + chars("zxcvbnm") + del, last("&123", Board.SYMBOLS))
            Board.SYMBOLS -> listOf(chars("1234567890"), chars("@#$%&*()-"), listOf(Key("1/2", 1.5f, KeyKind.PAGE, Board.MORE)) + chars("!;:'\"?/") + del, last("abcd", Board.LETTERS))
            Board.MORE -> listOf(chars("€£¥₹¢°•…~`"), chars("[]{}<>=+_"), listOf(Key("2/2", 1.5f, KeyKind.PAGE, Board.SYMBOLS)) + chars("\\|^«»©®") + del, last("abcd", Board.LETTERS))
            Board.PAD -> listOf(
                chars("123") + Key("", 1f, KeyKind.DELETE), chars("456") + chars("-"), chars("789") + chars("+"),
                chars(if (phone) "*" else ",") + chars("0") + chars(if (phone) "#" else ".") + Key("", 1f, KeyKind.ENTER),
            )
            Board.EMOJI -> listOf(listOf(Key("abcd", 1.5f, KeyKind.PAGE, Board.LETTERS), Key(" ", 5.5f, KeyKind.SPACE), del, enter))
        }
    }

    val EMOJI: List<String> = ("😀 😃 😄 😁 😅 😂 🤣 😊 🙂 🙃 😉 😍 🥰 😘 😋 😜 🤪 🤗 🤔 🤨 😐 😏 🙄 😬 😌 😴 😷 🤒 🥳 😎 🤓 😕 🙁 😮 😳 🥺 😢 😭 😱 😤 😡 🤯 😇 🤡 👻 💀 🤖 💩 " +
        "👍 👎 👌 ✌️ 🤞 🤘 👏 🙌 🙏 💪 👋 🤝 👀 🧠 ❤️ 🧡 💛 💚 💙 💜 🖤 💔 💕 💯 🔥 ✨ ⭐ 🌟 💥 🎉 🎊 🎁 🎂 🍰 🍕 🍔 🍟 🍜 🍣 🍎 🍌 🍓 🥑 ☕ 🍵 🍺 🍷 🥂 " +
        "🐶 🐱 🐭 🐰 🦊 🐻 🐼 🐯 🦁 🐸 🐵 🐔 🦄 🐝 🦋 🌸 🌹 🌻 🌳 🌵 🌈 ☀️ 🌙 ☁️ 🌧️ ⛄ 🌊 ⚽ 🏀 🏏 🎾 🏆 🎮 🎵 🎧 🎬 📷 📱 💻 ⏰ 💡 📚 ✏️ 📌 🔒 🔑 💰 🛒 🚗 🚕 🚌 🚲 ✈️ 🚀 🏠 🏖️ ⛰️ 🗺️ ✅ ❌ ❓ ❗ 💤 👶 👦 👧 👨 👩 👴 👵 👪 💃 🕺 🚶 🏃").split(' ')

    /** The word being typed: the letters and apostrophes right before the cursor. */
    fun word(before: String): String = before.takeLastWhile { it.isLetter() || it == '\'' || it == '\u2019' }.trimStart('\'', '\u2019')

    /** What has been typed of the current sentence. */
    fun sentence(before: String): String = before.substring(before.indexOfLast { it in ".!?\n" } + 1).trimStart()

    /** The space a swiped word needs in front so it doesn't run into what is already there. */
    fun gap(before: String): String {
        val c = before.lastOrNull() ?: return ""
        val opens = c in "([{\u201c\u2018'/@#-_" || (c == '"' && before.count { it == '"' } % 2 == 1)
        return if (c.isWhitespace() || opens) "" else " "
    }

    /** A swiped word in the case the shift key asks for. */
    fun cased(word: String, first: Boolean, all: Boolean) = if (all) word.uppercase() else if (first) word.replaceFirstChar { it.uppercase() } else word

    /** A second space straight after a word ends the sentence. */
    fun endsSentence(before: String) = before.length >= 2 && before.last() == ' ' && before[before.length - 2].isLetterOrDigit()

    /** Suggestions come back in lower case; give them the shape of what was typed. */
    fun match(typed: String, s: String) = when {
        typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> s.uppercase()
        typed.firstOrNull()?.isUpperCase() == true -> s.replaceFirstChar { it.uppercase() }
        else -> s
    }
}
