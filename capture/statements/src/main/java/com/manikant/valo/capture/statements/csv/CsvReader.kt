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

    fun read(text: String, delimiter: Char = ','): List<List<String>> = readChecked(text, delimiter).records

    /** The records, and whether the text ended inside a quoted field. */
    fun readChecked(text: String, delimiter: Char = ','): CsvRecords {
        val tokenizer = Tokenizer(text, delimiter)
        return CsvRecords(tokenizer.records(), tokenizer.endedInsideQuotes)
    }

    private class Tokenizer(private val text: String, private val delimiter: Char) {
        private val records = mutableListOf<List<String>>()
        private val record = mutableListOf<String>()
        private val field = StringBuilder()
        private var fieldStarted = false
        private var i = if (text.startsWith(BYTE_ORDER_MARK)) 1 else 0

        /** The text ended before a quoted field's closing quote. */
        var endedInsideQuotes = false
            private set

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
            endedInsideQuotes = true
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

/**
 * A CSV file's records. [endsInsideQuotes]: the text ended before a quoted field's closing quote,
 * so the file was cut short (a download that stopped) or a stray quote swallowed the records after it.
 */
internal class CsvRecords(val records: List<List<String>>, val endsInsideQuotes: Boolean)
