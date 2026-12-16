// Module JVM pur : iCalendar, récurrence, WebDAV/CalDAV, API Nextcloud, fusion de texte.
// Aucune dépendance Android, donc testable vite sur la JVM.
plugins { alias(libs.plugins.kotlin.jvm) }
kotlin { jvmToolchain(17) }
dependencies {
    api(libs.okhttp)
    api(libs.coroutines.core)
    implementation(libs.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
}
