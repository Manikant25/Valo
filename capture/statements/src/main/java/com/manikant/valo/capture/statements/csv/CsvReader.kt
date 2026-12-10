package com.manikant.valo.capture.statements.csv

/**
 * Splits CSV text into records (RFC 4180): fields separated by a delimiter, optionally quoted,
 * `""` for a quote inside a quoted field, and line breaks allowed inside quotes. Accepts LF, CRLF
 * and CR line ends and drops a leading byte-order mark, which spreadsheet exports often add.
 *
 * Lenient where banks' exports are sloppy: a quote in the middle of an unquoted field is kept as a
 * character, and text after a closing quote is appended to the field.
 */
internal object CsvReader {

    fun read(text: String, delimiter: Char = ','): List<List<String>> = Tokenizer(text, delimiter).records()

    private class Tokenizer(private val text: String, private val delimiter: Char) {
        private val records = mutableListOf<List<String>>()
        private val record = mutableListOf<String>()
        private val field = StringBuilder()
        private var fieldStarted = false
        private var i = if (text.startsWith(BYTE_ORDER_MARK)) 1 else 0

        fun records(): List<List<String>> {
            while (i < text.length) {
                if (text[i] == QUOTE && !fieldStarted) readQuoted() else readPlain()
            }
            if (fieldStarted || record.isNotEmpty()) endRecord()
            return records
        }

        /** From an opening quote to just past its closing quote (or the end of the text). */
        private fun readQuoted() {
            fieldStarted = true
            i++
            while (i < text.length) {
                val char = text[i++]
                when {
                    char != QUOTE -> field.append(char)
                    text.getOrNull(i) == QUOTE -> field.append(text[i++])
                    else -> return
                }
            }
        }

        /** One character outside quotes. */
        private fun readPlain() {
            when (val char = text[i++]) {
                delimiter -> endField()

                '\n' -> endRecord()

                '\r' -> {
                    if (text.getOrNull(i) == '\n') i++
                    endRecord()
                }

                else -> {
                    field.append(char)
                    fieldStarted = true
                }
            }
        }

        private fun endField() {
            record += field.toString()
            field.clear()
            fieldStarted = false
        }

        private fun endRecord() {
            endField()
            records += record.toList()
            record.clear()
        }
    }

    private const val QUOTE = '"'
    private val BYTE_ORDER_MARK = Char(0xFEFF)
}
