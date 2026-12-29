package com.iamginsley.barte

import com.iamginsley.barte.core.model.Texts
import org.junit.rules.ExternalResource
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.DocumentBuilderFactory

/** Reads the app's strings.xml directly, so model tests check the real wording without a device. */
class XmlTexts(folder: String) : Texts.Source {
    val strings = HashMap<String, String>()
    val plurals = HashMap<String, Map<String, String>>()

    init {
        for (path in listOf("src/main/res/$folder/strings.xml", "src/debug/res/$folder/demo_strings.xml")) {
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path)).documentElement
            for (element in root.children()) {
                val name = element.getAttribute("name")
                if (element.tagName == "string") strings[name] = element.text()
                else plurals[name] = element.children().associate { it.getAttribute("quantity") to it.text() }
            }
        }
    }

    private fun Element.children() = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
    private fun Element.text() = textContent.replace("\\n", "\n").replace("\\'", "'").replace("\\\"", "\"")

    override fun text(id: Int, args: Array<out Any>): String = strings.getValue(name(R.string::class.java, id)).format(*args)

    override fun plural(id: Int, count: Int, args: Array<out Any>): String =
        plurals.getValue(name(R.plurals::class.java, id)).getValue(if (count == 1) "one" else "other").format(*args)

    private fun name(type: Class<*>, id: Int) = type.fields.first { it.getInt(null) == id }.name
}

/** German phone in Vienna unless a test says otherwise. */
class Phone(private val locale: Locale = Locale.GERMANY, private val zone: String = "Europe/Vienna") : ExternalResource() {
    private val oldLocale = Locale.getDefault()
    private val oldZone = TimeZone.getDefault()

    override fun before() {
        Locale.setDefault(locale)
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        Texts.source = XmlTexts(if (locale.language == "en") "values-en" else "values")
    }

    override fun after() {
        Locale.setDefault(oldLocale)
        TimeZone.setDefault(oldZone)
    }
}
