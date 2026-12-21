package nl.spraakie

import nl.spraakie.engine.Tombstone
import java.io.ByteArrayOutputStream
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class TombstoneTest {
    /** Just enough of a protobuf writer to build a tombstone as Android does. */
    private class Proto {
        val out = ByteArrayOutputStream()
        private fun varint(v: Long) {
            var x = v
            while (true) {
                if (x and 0x7fL.inv() == 0L) { out.write(x.toInt()); return }
                out.write(((x and 0x7f) or 0x80).toInt())
                x = x ushr 7
            }
        }
        fun int(field: Int, v: Long) = apply { varint((field shl 3).toLong()); varint(v) }
        fun bytes(field: Int, b: ByteArray) = apply { varint(((field shl 3) or 2).toLong()); varint(b.size.toLong()); out.write(b) }
        fun str(field: Int, s: String) = bytes(field, s.toByteArray())
        fun msg(field: Int, m: Proto) = bytes(field, m.out.toByteArray())
        fun fixed64(field: Int) = apply { varint(((field shl 3) or 1).toLong()); repeat(8) { out.write(0) } }
    }

    private fun thread(id: Int, name: String, vararg frames: Proto) =
        Proto().int(1, id.toLong()).str(2, name).also { t -> frames.forEach { t.msg(4, it) } }

    private fun frame(relPc: Long, file: String, function: String? = null, offset: Long = 0) =
        Proto().int(1, relPc).int(2, relPc + 0x7000000000).str(6, file).also { f ->
            if (function != null) f.str(4, function).int(5, offset)
        }

    @Test
    fun readsSignalCrashedThreadAndLog() {
        val tombstone = Proto()
            .int(1, 1)
            .str(2, "samsung/fingerprint")
            .int(5, 100).int(6, 123)
            .str(9, "nl.spraakie.test")
            .msg(10, Proto().int(1, 11).str(2, "SIGSEGV").int(3, 1).str(4, "SEGV_MAPERR").int(8, 1).int(9, 0x10))
            .fixed64(99)
            .msg(16, Proto().int(1, 100).msg(2, thread(100, "main", frame(0x10, "/system/lib64/libc.so", "poll", 4))))
            .msg(
                16,
                Proto().int(1, 123).msg(
                    2,
                    thread(
                        123,
                        "DefaultDispatch",
                        frame(0x1234, "/vendor/lib64/libCB.so"),
                        frame(0x5678, "/data/app/x/lib/arm64/libggml-opencl.so", "ggml_cl_init(ggml_backend_device*)", 88),
                    ),
                ),
            )
            .msg(
                18,
                Proto().str(1, "main")
                    .msg(2, Proto().str(1, "t").int(3, 123).int(4, 6).str(5, "Adreno-CL").str(6, "compiler error"))
                    .msg(2, Proto().str(1, "t").int(3, 100).int(4, 4).str(5, "SpraakieNative").str(6, "whisper: loading")),
            )
        val text = Tombstone.describe(tombstone.out.toByteArray())
        assertNotNull(text)
        println(text)
        checkNotNull(text)
        assertTrue(text.contains("Signaal: SIGSEGV (SEGV_MAPERR), adres 0x10"))
        assertTrue(text.contains("Thread 123 \"DefaultDispatch\" (gecrasht)"))
        assertTrue(text.contains("#00 pc 00001234 libCB.so"))
        assertTrue(text.contains("#01 pc 00005678 libggml-opencl.so (ggml_cl_init(ggml_backend_device*)+88)"))
        assertTrue(!text.contains("poll"))
        assertTrue(text.contains("*E Adreno-CL: compiler error"))
        assertTrue(text.contains(" I SpraakieNative: whisper: loading"))
        assertEquals(2, text.lines().count { it.trim().startsWith("#") })
    }

    @Test
    fun notATombstone() {
        assertNull(Tombstone.describe("----- pid 123 at 2026 -----\nCmd line: nl.spraakie".toByteArray()))
        assertNull(Tombstone.describe(ByteArray(0)))
    }
}
