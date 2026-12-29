package com.iamginsley.barte.core.model

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes

/**
 * Texts for models and view models, which have no composable context. The application sets the
 * source once; unit tests read the same strings.xml directly.
 */
object Texts {
    interface Source {
        fun text(@StringRes id: Int, args: Array<out Any>): String
        fun plural(@PluralsRes id: Int, count: Int, args: Array<out Any>): String
    }

    class FromResources(private val context: Context) : Source {
        override fun text(id: Int, args: Array<out Any>): String =
            if (args.isEmpty()) context.getString(id) else context.getString(id, *args)

        override fun plural(id: Int, count: Int, args: Array<out Any>): String =
            context.resources.getQuantityString(id, count, *args)
    }

    lateinit var source: Source
}

fun tr(@StringRes id: Int, vararg args: Any): String = Texts.source.text(id, args)

/** The count is the first argument of the text. */
fun trCount(@PluralsRes id: Int, count: Int): String = Texts.source.plural(id, count, arrayOf(count))

/** "Anna, Ben und Clara", with the last two joined by [last] (R.string.list_and or list_or). */
fun List<String>.listed(@StringRes last: Int): String =
    if (size < 2) firstOrNull().orEmpty() else tr(last, dropLast(1).joinToString(", "), last())
