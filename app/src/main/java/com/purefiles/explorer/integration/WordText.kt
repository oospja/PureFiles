package com.purefiles.explorer.integration

import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.xmlpull.v1.XmlPullParser
import android.util.Xml

// Read only the main text, never extract files or follow relationships.
internal suspend fun documentText(file: File): String {
    val xml = ZipFile(file).use { zip ->
        require(zip.size() <= 10000)
        val part = requireNotNull(zip.getEntry("word/document.xml"))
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
    val job = currentCoroutineContext()
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        job.ensureActive()
        require(parser.depth <= 128)
        if (parser.eventType == XmlPullParser.TEXT && inText) result.append(parser.text)
        if (parser.namespace == "http://schemas.openxmlformats.org/wordprocessingml/2006/main" ||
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
