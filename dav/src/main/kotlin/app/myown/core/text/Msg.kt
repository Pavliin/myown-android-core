package app.myown.core.text

import java.util.Locale

/**
 * Message d'erreur dans la langue courante, pour les rares exceptions de ce module qui peuvent
 * finir à l'écran (module sans ressources Android : français si la langue est le français,
 * anglais sinon, comme l'interface).
 */
internal fun msg(fr: String, en: String): String = if (Locale.getDefault().language == "fr") fr else en
