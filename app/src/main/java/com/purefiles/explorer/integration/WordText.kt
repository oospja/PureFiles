package com.purefiles.explorer.integration

import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.xmlpull.v1.XmlPullParser
import android.util.Xml

// Read only the main text, never extract files or follow relationships.
internal suspend fun documentText(file: File, odt: Boolean): String {
    val xml = ZipFile(file).use { zip ->
        require(zip.size() <= 10000)
        val part = requireNotNull(zip.getEntry(if (odt) "content.xml" else "word/document.xml"))
        require(part.size in 1..4_194_304)
        val bytes = ByteArray(part.size.toInt())
        zip.getInputStream(part).use { input ->
            java.io.DataInputStream(input).readFully(bytes)
            require(input.read() == -1)
        }
        bytes.decodeToString(throwOnInvalidSequence = true)
    }
    require("<!DOCTYPE" !in xml && "<!ENTITY" !in xml)
    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
    parser.setInput(xml.removePrefix("\uFEFF").reader())
    val result = StringBuilder()
    var inText = false
    var paragraph = 0
    val job = currentCoroutineContext()
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        job.ensureActive()
        require(parser.depth <= 128)
        if (parser.eventType == XmlPullParser.TEXT && inText) result.append(parser.text)
        if (odt) {
            if (parser.namespace == "urn:oasis:names:tc:opendocument:xmlns:text:1.0") {
                if (parser.eventType == XmlPullParser.START_TAG) when (parser.name) {
                    "p", "h" -> {
                        paragraph = parser.depth
                        inText = true
                    }
                    "line-break" -> result.append('\n')
                    "tab" -> result.append('\t')
                    "s" -> if (inText) {
                        val count = parser.getAttributeValue(parser.namespace, "c")?.toInt() ?: 1
                        require(count in 1..4096)
                        repeat(count) { result.append(' ') }
                    }
                }
                if (parser.eventType == XmlPullParser.END_TAG && paragraph == parser.depth) {
                    result.append('\n')
                    inText = false
                    paragraph = 0
                }
            }
        } else if (parser.namespace == "http://schemas.openxmlformats.org/wordprocessingml/2006/main" ||
            parser.namespace == "http://purl.oclc.org/ooxml/wordprocessingml/main") {
            if (parser.eventType == XmlPullParser.START_TAG) when (parser.name) {
                "t" -> inText = true
                "br", "cr" -> result.append('\n')
                "tab" -> result.append('\t')
            }
            if (parser.eventType == XmlPullParser.END_TAG) when (parser.name) {
                "t" -> inText = false
                "p" -> result.append('\n')
            }
        }
        if (result.length > 1_048_576) throw TextLimit()
    }
    return result.toString().trimEnd()
}
