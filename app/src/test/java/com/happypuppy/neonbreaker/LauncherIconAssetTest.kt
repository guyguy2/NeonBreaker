package com.happypuppy.neonbreaker

import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconAssetTest {
    private val repoRoot: File by lazy {
        var dir: File = File(requireNotNull(System.getProperty("user.dir"))).canonicalFile
        while (dir.parentFile != null && !File(dir, "settings.gradle.kts").exists()) {
            dir = requireNotNull(dir.parentFile)
        }
        dir
    }

    private val appDir: File get() = File(repoRoot, "app")
    private val resDir: File get() = File(appDir, "src/main/res")

    @Test
    fun storeIcon512AndPlaystoreCopyAreOpaqueRgbPngUnderOneMegabyte() {
        val iconFile = File(repoRoot, "docs/store-assets/icon_512.png")
        assertTrue("docs/store-assets/icon_512.png must exist", iconFile.exists())
        assertTrue("icon_512.png exceeds 1 MB limit (${iconFile.length()} bytes)", iconFile.length() <= 1_048_576L)
        assertOpaqueRgbPng(iconFile, expectedWidth = 512, expectedHeight = 512)

        val playstoreFile = File(appDir, "src/main/ic_launcher-playstore.png")
        assertTrue("app/src/main/ic_launcher-playstore.png must exist", playstoreFile.exists())
        assertOpaqueRgbPng(playstoreFile, expectedWidth = 512, expectedHeight = 512)
        assertTrue(
            "ic_launcher-playstore.png must match docs/store-assets/icon_512.png",
            iconFile.readBytes().contentEquals(playstoreFile.readBytes()),
        )
    }

    @Test
    fun adaptiveLauncherIconsWireAllThreeLayersCleanly() {
        for (fileName in listOf("ic_launcher.xml", "ic_launcher_round.xml")) {
            val xmlFile = File(resDir, "mipmap-anydpi/$fileName")
            assertTrue("Expected mipmap-anydpi/$fileName", xmlFile.exists())
            val xml = xmlFile.readText()
            assertTrue("$fileName must reference @drawable/ic_launcher_background", xml.contains("@drawable/ic_launcher_background"))
            assertTrue("$fileName must reference @mipmap/ic_launcher_foreground", xml.contains("@mipmap/ic_launcher_foreground"))
            assertTrue("$fileName must reference @drawable/ic_launcher_monochrome", xml.contains("@drawable/ic_launcher_monochrome"))
        }

        for (bucket in listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")) {
            val fgFile = File(resDir, "mipmap-$bucket/ic_launcher_foreground.webp")
            assertTrue("Missing $bucket foreground mipmap: ${fgFile.path}", fgFile.exists())
            assertTrue("Foreground mipmap must be non-empty: ${fgFile.path}", fgFile.length() > 500L)
        }
        assertFalse(
            "Shadowed flat drawable/ic_launcher_foreground.xml should be removed",
            File(resDir, "drawable/ic_launcher_foreground.xml").exists(),
        )

    }

    @Test
    fun monochromeVectorUses108dpViewportAndCanonicalWhiteInsideSafeZone() {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val monoDoc = factory.newDocumentBuilder().parse(File(resDir, "drawable/ic_launcher_monochrome.xml"))
        val root = monoDoc.documentElement
        assertEquals("vector", root.tagName)
        assertEquals("108", root.getAttributeNS(ANDROID_NS, "viewportWidth"))
        assertEquals("108", root.getAttributeNS(ANDROID_NS, "viewportHeight"))

        val safeRadius = 33.0
        var maxRadius = 0.0
        var pathCount = 0

        val children = root.childNodes
        for (idx in 0 until children.length) {
            val node = children.item(idx) as? org.w3c.dom.Element ?: continue
            if (node.tagName != "path") continue
            pathCount++

            val fill = node.getAttributeNS(ANDROID_NS, "fillColor").uppercase()
            val stroke = node.getAttributeNS(ANDROID_NS, "strokeColor").uppercase()
            assertFalse(
                "Monochrome must never use opaque #000000 cutout paths",
                fill == "#000000" || fill == "#FF000000",
            )
            assertTrue(
                "Monochrome path must use canonical #FFFFFF fill or stroke",
                fill == "#FFFFFF" || fill == "#FFFFFFFF" || stroke == "#FFFFFF" || stroke == "#FFFFFFFF",
            )

            val d = node.getAttributeNS(ANDROID_NS, "pathData")
            val tokens = PATH_TOKEN_REGEX.findAll(d).map { it.value }.toList()
            var i = 0
            var cmd = ""
            while (i < tokens.size) {
                val tok = tokens[i]
                if (tok.length == 1 && tok[0].isLetter()) {
                    cmd = tok
                    i++
                    continue
                }
                when (cmd) {
                    "M", "L", "T" -> {
                        val x = tokens[i].toDouble()
                        val y = tokens[i + 1].toDouble()
                        maxRadius = maxOf(maxRadius, hypot(x - 54.0, y - 54.0))
                        i += 2
                    }
                    "A" -> {
                        val x = tokens[i + 5].toDouble()
                        val y = tokens[i + 6].toDouble()
                        maxRadius = maxOf(maxRadius, hypot(x - 54.0, y - 54.0))
                        i += 7
                    }
                    else -> i++
                }
            }
        }

        assertTrue("ic_launcher_monochrome.xml must contain paths", pathCount > 0)
        assertTrue(
            "Monochrome geometry exceeds 66dp safe zone (r=${"%.2f".format(maxRadius)} > $safeRadius)",
            maxRadius <= safeRadius,
        )
    }

    private fun assertOpaqueRgbPng(file: File, expectedWidth: Int, expectedHeight: Int) {
        DataInputStream(FileInputStream(file)).use { input ->
            val signature = ByteArray(8)
            input.readFully(signature)
            val expectedSig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            assertTrue("${file.name} must have PNG magic signature", signature.contentEquals(expectedSig))

            val ihdrLength = input.readInt()
            assertEquals("${file.name} IHDR chunk length must be 13", 13, ihdrLength)
            val chunkType = ByteArray(4)
            input.readFully(chunkType)
            assertEquals("IHDR", String(chunkType, Charsets.US_ASCII))

            val width = input.readInt()
            val height = input.readInt()
            val bitDepth = input.readUnsignedByte()
            val colorType = input.readUnsignedByte()

            assertEquals("${file.name} width", expectedWidth, width)
            assertEquals("${file.name} height", expectedHeight, height)
            assertEquals("${file.name} bit depth", 8, bitDepth)
            assertEquals("${file.name} must be opaque RGB (colorType=2, no alpha)", 2, colorType)
        }
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        val PATH_TOKEN_REGEX = Regex("[A-Za-z]|[-+]?\\d*\\.?\\d+")
    }
}
