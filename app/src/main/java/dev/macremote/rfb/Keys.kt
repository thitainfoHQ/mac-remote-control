package dev.macremote.rfb

/** X11 key codes. The Mac's server expects Hyper for Command and Meta for Option. */
object Keys {
    const val BACKSPACE = 0xff08
    const val TAB = 0xff09
    const val RETURN = 0xff0d
    const val ESCAPE = 0xff1b
    const val LEFT = 0xff51
    const val UP = 0xff52
    const val RIGHT = 0xff53
    const val DOWN = 0xff54
    const val SHIFT = 0xffe1
    const val CONTROL = 0xffe3
    const val OPTION = 0xffe7
    const val COMMAND = 0xffed

    const val PLAIN = "`1234567890-=[]\\;',./"
    const val SHIFTED = "~!@#$%^&*()_+{}|:\"<>?"

    fun shifted(c: Char): Char = PLAIN.indexOf(c).let { if (it >= 0) SHIFTED[it] else c.uppercaseChar() }
    fun needsShift(c: Char) = c in 'A'..'Z' || c in SHIFTED
    fun forCodePoint(cp: Int) = if (cp in 0x20..0x7e || cp in 0xa0..0xff) cp else 0x01000000 or cp
}
