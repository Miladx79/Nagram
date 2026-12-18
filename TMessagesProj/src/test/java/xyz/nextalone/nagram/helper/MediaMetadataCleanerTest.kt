package xyz.nextalone.nagram.helper

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.CRC32

/** Pure JVM tests for the "Remove media metadata before sending" copy (no Android classes involved). */
class MediaMetadataCleanerTest {
    private val secret = "GPS+35.6892+051.3890 Pixel 9 2026:12:19"
    private val dir: File = Files.createTempDirectory("na_meta_test").toFile()

    private fun bytes(block: DataOutputStream.() -> Unit): ByteArray {
        val bo = ByteArrayOutputStream()
        DataOutputStream(bo).use(block)
        return bo.toByteArray()
    }

    private fun write(name: String, data: ByteArray) = File(dir, name).apply { writeBytes(data) }
    private fun ByteArray.has(text: String) = String(this, Charsets.ISO_8859_1).contains(text)
    private fun clean(f: File, orientation: Int = 1) = MediaMetadataCleaner.copy(f, dir) { orientation }

    private fun assertCleanCopy(src: File, before: ByteArray, out: File) {
        assertNotSame(src, out)
        assertArrayEquals("original must not be touched", before, src.readBytes())
        assertFalse("secret still in copy", out.readBytes().has(secret))
    }

    // ---- JPEG
    private fun seg(marker: Int, payload: ByteArray) = bytes {
        writeShort(0xff00 or marker); writeShort(payload.size + 2); write(payload)
    }

    private fun jpeg() = bytes {
        writeShort(0xffd8)
        write(seg(0xe0, "JFIF\u0000\u0001\u0001".toByteArray(Charsets.ISO_8859_1)))
        write(seg(0xe1, ("Exif\u0000\u0000MM\u0000*" + secret).toByteArray(Charsets.ISO_8859_1)))
        write(seg(0xe1, ("http://ns.adobe.com/xap/1.0/\u0000" + secret).toByteArray(Charsets.ISO_8859_1)))
        write(seg(0xfe, secret.toByteArray()))
        write(seg(0xdb, ByteArray(65) { 1 }))
        writeShort(0xffda); write("SCANDATA-IMAGE".toByteArray()); writeShort(0xffd9)
    }

    @Test
    fun jpegDropsExifXmpCommentKeepsImage() {
        val data = jpeg()
        val src = write("a.jpg", data)
        val out = clean(src)
        assertCleanCopy(src, data, out)
        val o = out.readBytes()
        assertTrue(o.has("JFIF") && o.has("SCANDATA-IMAGE"))
        assertFalse(o.has("Exif"))
        assertTrue(out.name.endsWith(".jpg"))
    }

    @Test
    fun jpegKeepsRotation() {
        val data = jpeg()
        val src = write("b.jpg", data)
        val o = clean(src, 6).readBytes()
        assertFalse(o.has(secret))
        val i = String(o, Charsets.ISO_8859_1).indexOf("Exif\u0000\u0000")
        assertTrue(i > 0)
        // TIFF: MM, 42, IFD@8, 1 entry, tag 0x0112 (Orientation), SHORT, count 1, value 6
        assertEquals(6, o[i + 6 + 19].toInt())
        assertEquals(0x12, o[i + 6 + 11].toInt())
    }

    @Test
    fun truncatedJpegThrowsAndLeavesNoTempFile() {
        val data = jpeg().copyOf(30)
        val src = write("c.jpg", data)
        val before = dir.listFiles()!!.size
        try {
            clean(src); fail("expected failure")
        } catch (e: Exception) {
        }
        assertEquals(before, dir.listFiles()!!.size)
        assertArrayEquals(data, src.readBytes())
    }

    // ---- PNG
    private fun chunk(type: String, payload: ByteArray) = bytes {
        writeInt(payload.size); writeBytes(type); write(payload)
        val crc = CRC32(); crc.update(type.toByteArray()); crc.update(payload); writeInt(crc.value.toInt())
    }

    @Test
    fun pngDropsTextAndExif() {
        val data = bytes {
            write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10))
            write(chunk("IHDR", ByteArray(13)))
            write(chunk("tEXt", ("Comment\u0000" + secret).toByteArray(Charsets.ISO_8859_1)))
            write(chunk("eXIf", ("MM\u0000*" + secret).toByteArray(Charsets.ISO_8859_1)))
            write(chunk("iTXt", ("XML:com.adobe.xmp\u0000\u0000\u0000\u0000\u0000" + secret).toByteArray(Charsets.ISO_8859_1)))
            write(chunk("IDAT", "PIXELS".toByteArray()))
            write(chunk("IEND", ByteArray(0)))
        }
        val src = write("a.png", data)
        val out = clean(src)
        assertCleanCopy(src, data, out)
        val o = out.readBytes()
        assertTrue(o.has("IHDR") && o.has("IDAT") && o.has("PIXELS") && o.has("IEND"))
        assertFalse(o.has("tEXt") || o.has("eXIf") || o.has("iTXt"))
    }

    // ---- WebP
    private fun riffChunk(type: String, payload: ByteArray) = bytes {
        writeBytes(type); writeInt(Integer.reverseBytes(payload.size)); write(payload)
        if (payload.size % 2 == 1) writeByte(0)
    }

    @Test
    fun webpDropsExifAndXmpAndFixesHeader() {
        val body = bytes {
            writeBytes("WEBP")
            write(riffChunk("VP8X", byteArrayOf(0x0c, 0, 0, 0, 0, 0, 0, 0, 0, 0)))
            write(riffChunk("VP8 ", "FRAME-DATA".toByteArray()))
            write(riffChunk("EXIF", ("MM\u0000*" + secret).toByteArray(Charsets.ISO_8859_1)))
            write(riffChunk("XMP ", secret.toByteArray()))
        }
        val data = bytes { writeBytes("RIFF"); writeInt(Integer.reverseBytes(body.size)); write(body) }
        val src = write("a.webp", data)
        val out = clean(src)
        assertCleanCopy(src, data, out)
        val o = out.readBytes()
        assertTrue(o.has("FRAME-DATA"))
        assertFalse(o.has("EXIF") || o.has("XMP "))
        val riffSize = java.nio.ByteBuffer.wrap(o, 4, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
        assertEquals(o.size - 8, riffSize)
        assertEquals(0, o[20].toInt() and 0x0c) // VP8X EXIF/XMP flags cleared
    }

    // ---- MP4
    private fun box(type: String, payload: ByteArray) = bytes { writeInt(payload.size + 8); writeBytes(type); write(payload) }

    @Test
    fun mp4BlanksUserDataAndTimesKeepsSize() {
        val mvhd = bytes { writeInt(0); writeInt(0x11111111); writeInt(0x22222222); writeInt(1000); writeInt(5000); write(ByteArray(80)) }
        val data = bytes {
            write(box("ftyp", "isom\u0000\u0000\u0002\u0000isommp41".toByteArray(Charsets.ISO_8859_1)))
            write(box("moov", bytes {
                write(box("mvhd", mvhd))
                write(box("udta", box("\u00a9xyz", secret.toByteArray())))
                write(box("meta", ("\u0000\u0000\u0000\u0000" + secret).toByteArray(Charsets.ISO_8859_1)))
            }))
            write(box("mdat", "VIDEO-SAMPLES".toByteArray()))
        }
        val src = write("a.mp4", data)
        val out = clean(src)
        assertCleanCopy(src, data, out)
        val o = out.readBytes()
        assertEquals(data.size, o.size)
        assertTrue(o.has("VIDEO-SAMPLES") && o.has("mvhd"))
        assertFalse(o.has("udta"))
        assertFalse("creation time left", o.has("\u0011\u0011\u0011\u0011"))
    }

    @Test
    fun mp4WithoutMoovThrows() {
        val data = bytes {
            write(box("ftyp", "isom\u0000\u0000\u0002\u0000isom".toByteArray(Charsets.ISO_8859_1)))
            write(box("mdat", "VIDEO".toByteArray()))
        }
        try {
            clean(write("b.mp4", data)); fail("expected failure")
        } catch (e: Exception) {
        }
    }

    // ---- HEIC
    private fun fullBox(type: String, version: Int, payload: ByteArray) = box(type, bytes { writeInt(version shl 24); write(payload) })
    private fun infe(id: Int, type: String, extra: String = "") =
        fullBox("infe", 2, bytes { writeShort(id); writeShort(0); writeBytes(type); writeBytes("\u0000"); writeBytes(extra) })

    private fun heic(): Pair<ByteArray, IntArray> {
        val image = "HEVC-IMAGE-TILE".toByteArray()
        val exif = ("\u0000\u0000\u0000\u0006Exif\u0000\u0000MM\u0000*" + secret).toByteArray(Charsets.ISO_8859_1)
        val xmp = ("<x:xmpmeta>" + secret + "</x:xmpmeta>").toByteArray()
        fun build(mdatStart: Int) = bytes {
            write(box("ftyp", "heic\u0000\u0000\u0000\u0000mif1heic".toByteArray(Charsets.ISO_8859_1)))
            write(fullBox("meta", 0, bytes {
                write(fullBox("hdlr", 0, bytes { writeInt(0); writeBytes("pict"); write(ByteArray(13)) }))
                write(fullBox("iinf", 0, bytes {
                    writeShort(3)
                    write(infe(1, "hvc1"))
                    write(infe(2, "Exif"))
                    write(infe(3, "mime", "application/rdf+xml\u0000"))
                }))
                write(fullBox("iloc", 1, bytes {
                    writeByte(0x44); writeByte(0x00); writeShort(3)
                    var off = mdatStart + 8
                    for ((id, len) in listOf(1 to image.size, 2 to exif.size, 3 to xmp.size)) {
                        writeShort(id); writeShort(0); writeShort(0); writeShort(1); writeInt(off); writeInt(len); off += len
                    }
                }))
            }))
            write(box("mdat", image + exif + xmp))
        }
        val probe = build(0)
        val mdatStart = probe.size - (8 + image.size + exif.size + xmp.size)
        val data = build(mdatStart)
        return data to intArrayOf(mdatStart + 8, image.size, exif.size, xmp.size)
    }

    @Test
    fun heicBlanksExifAndXmpItemsKeepsImageAndSize() {
        val (data, layout) = heic()
        val src = write("a.heic", data)
        val out = clean(src)
        assertCleanCopy(src, data, out)
        val o = out.readBytes()
        assertEquals(data.size, o.size)
        assertTrue(o.has("HEVC-IMAGE-TILE"))
        val exifAt = layout[0] + layout[1]
        assertArrayEquals(byteArrayOf(0, 0, 0, 0, 77, 77, 0, 42, 0, 0, 0, 8, 0, 0), o.copyOfRange(exifAt, exifAt + 14))
        val xmpAt = exifAt + layout[2]
        assertTrue(o.copyOfRange(xmpAt, xmpAt + layout[3]).all { it == ' '.code.toByte() })
        // everything outside the two items is unchanged
        assertArrayEquals(data.copyOfRange(0, exifAt), o.copyOfRange(0, exifAt))
        assertTrue(out.name.endsWith(".heic"))
    }

    @Test
    fun heicWithBrokenIlocThrows() {
        val (data, _) = heic()
        val broken = data.copyOf()
        val i = String(broken, Charsets.ISO_8859_1).indexOf("iloc")
        broken[i + 4] = 3 // unsupported iloc version
        try {
            clean(write("b.heic", broken)); fail("expected failure")
        } catch (e: Exception) {
        }
    }

    // ---- other files are passed through untouched
    @Test
    fun otherFilesReturnSource() {
        val pdf = write("a.pdf", "%PDF-1.7 hello world".toByteArray())
        assertSame(pdf, clean(pdf))
        val m4a = write("a.m4a", box("ftyp", "M4A \u0000\u0000\u0000\u0000M4A isom".toByteArray(Charsets.ISO_8859_1)) + box("mdat", ByteArray(4)))
        assertSame(m4a, clean(m4a))
        val tiny = write("t.jpg", byteArrayOf(1, 2, 3))
        assertSame(tiny, clean(tiny))
    }
}
