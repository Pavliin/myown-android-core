package app.myown.core.android.util

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.util.Locale

/**
 * Textes de l'interface, pris dans les ressources (anglais par défaut, français dans values-fr).
 * Utilisable partout, y compris hors composable (dépôts, synchro, notifications) : on passe par le
 * contexte de l'application, que chaque appli fournit au démarrage avec [Tr.init]. Quand la langue
 * change, Android met à jour les ressources de l'application et recrée l'activité.
 */
// Contexte de l'application (jamais une activité) : il vit autant que le processus, pas de fuite.
@SuppressLint("StaticFieldLeak")
object Tr {
    private lateinit var app: Context

    fun init(context: Context) { app = context.applicationContext }

    /** Langue affichée : celle des ressources, pas forcément celle du téléphone (repli sur l'anglais). */
    val locale: Locale get() = if (::app.isInitialized) app.resources.configuration.locales[0] else Locale.getDefault()

    /** Vrai quand l'interface est en français (seule autre langue que l'anglais pour l'instant). */
    val french: Boolean get() = locale.language == "fr"

    /** Heure sur 24 h ou 12 h, selon le réglage du téléphone. */
    val is24Hour: Boolean get() = !::app.isInitialized || android.text.format.DateFormat.is24HourFormat(app)

    internal fun string(@StringRes id: Int, args: Array<out Any?>): String =
        if (args.isEmpty()) app.getString(id) else app.getString(id, *args)

    internal fun plural(@PluralsRes id: Int, count: Int, args: Array<out Any?>): String =
        app.resources.getQuantityString(id, count, *args)
}

/** Texte traduit : `tr(R.string.cancel)`, `tr(R.string.shared_by, name)`. */
fun tr(@StringRes id: Int, vararg args: Any?): String = Tr.string(id, args)

/** Texte au pluriel : [count] choisit la forme, [args] remplissent le texte (le nombre compris). */
fun trn(@PluralsRes id: Int, count: Int, vararg args: Any?): String = Tr.plural(id, count, args)
