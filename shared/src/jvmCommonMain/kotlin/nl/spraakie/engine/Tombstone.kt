package nl.spraakie.engine

/**
 * Reads the parts of an Android tombstone (the protobuf record of a native crash, see
 * system/core/debuggerd/proto/tombstone.proto) that tell where it went wrong: the signal, the abort
 * message, the backtrace of the thread that crashed and the app's last log messages.
 */
object Tombstone {
    fun describe(bytes: ByteArray): String? = runCatching { describeOrThrow(bytes) }.getOrNull()

    private fun describeOrThrow(bytes: ByteArray): String? {
        val top = Message.parse(bytes)
        val crashTid = top.varint(6)?.toInt() ?: return null
        val threads = top.messages(16).mapNotNull { entry ->
            val id = entry.varint(1)?.toInt() ?: return@mapNotNull null
            val thread = entry.messages(2).firstOrNull() ?: return@mapNotNull null
            id to thread
        }
        val crashed = threads.firstOrNull { it.first == crashTid }?.second ?: return null
        return buildString {
            top.messages(10).firstOrNull()?.let { s ->
                append("Signaal: ${s.string(2) ?: s.varint(1)}")
                s.string(4)?.let { append(" ($it)") }
                if (s.varint(8) == 1L) append(", adres 0x${java.lang.Long.toHexString(s.varint(9) ?: 0)}")
                appendLine()
            }
            top.string(14)?.takeIf { it.isNotBlank() }?.let { appendLine("Afbreekmelding: $it") }
            top.messages(15).mapNotNull { it.string(1) }.forEach { appendLine("Oorzaak: $it") }
            appendLine("Thread $crashTid \"${crashed.string(2) ?: "?"}\" (gecrasht):")
            crashed.messages(4).take(40).forEachIndexed { i, frame -> appendLine("  " + frameLine(i, frame)) }
            val logs = top.messages(18).flatMap { buffer -> buffer.messages(2).map { buffer.string(1) to it } }
            if (logs.isNotEmpty()) {
                appendLine("Logboek van Android:")
                logs.takeLast(80).forEach { (_, log) ->
                    val prio = when (log.varint(4)?.toInt()) { 6 -> "E"; 5 -> "W"; 4 -> "I"; 3 -> "D"; 7 -> "F"; else -> "V" }
                    val tid = log.varint(3)?.toInt()
                    val mark = if (tid == crashTid) "*" else " "
                    appendLine("  $mark$prio ${log.string(5) ?: ""}: ${(log.string(6) ?: "").trim().take(300)}")
                }
            }
        }.trimEnd()
    }

    private fun frameLine(index: Int, frame: Message): String {
        val file = frame.string(6) ?: "?"
        val shortFile = file.substringAfterLast('/').ifEmpty { file }
        val function = frame.string(4)?.takeIf { it.isNotBlank() }
        val offset = frame.varint(5) ?: 0
        val mapOffset = frame.varint(7) ?: 0
        return buildString {
            append("#%02d pc %08x %s".format(index, frame.varint(1) ?: 0, shortFile))
            if (mapOffset != 0L) append(" (offset 0x${java.lang.Long.toHexString(mapOffset)})")
            if (function != null) append(" ($function+$offset)")
        }
    }

    /** A minimal protobuf reader: fields by number, values as varints or length-delimited bytes. */
    private class Message(private val fields: Map<Int, List<Any>>) {
        fun varint(number: Int): Long? = fields[number]?.firstOrNull { it is Long } as Long?
        fun bytes(number: Int): List<ByteArray> = fields[number].orEmpty().filterIsInstance<ByteArray>()
        fun string(number: Int): String? = bytes(number).firstOrNull()?.toString(Charsets.UTF_8)
        fun messages(number: Int): List<Message> = bytes(number).mapNotNull { runCatching { parse(it) }.getOrNull() }

        companion object {
            fun parse(data: ByteArray): Message {
                val fields = LinkedHashMap<Int, MutableList<Any>>()
                var pos = 0
                fun readVarint(): Long {
                    var result = 0L
                    var shift = 0
                    while (true) {
                        require(pos < data.size && shift < 64)
                        val b = data[pos++].toInt() and 0xff
                        result = result or ((b and 0x7f).toLong() shl shift)
                        if (b and 0x80 == 0) return result
                        shift += 7
                    }
                }
                while (pos < data.size) {
                    val key = readVarint()
                    val number = (key ushr 3).toInt()
                    require(number > 0)
                    when ((key and 7).toInt()) {
                        0 -> fields.getOrPut(number) { mutableListOf() } += readVarint()
                        1 -> { require(pos + 8 <= data.size); pos += 8 }
                        2 -> {
                            val len = readVarint()
                            require(len >= 0 && pos + len <= data.size)
                            fields.getOrPut(number) { mutableListOf() } += data.copyOfRange(pos, pos + len.toInt())
                            pos += len.toInt()
                        }
                        5 -> { require(pos + 4 <= data.size); pos += 4 }
                        else -> error("wire type")
                    }
                }
                return Message(fields)
            }
        }
    }
}
