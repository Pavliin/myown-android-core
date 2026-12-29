package app.myown.core.android.auth

import app.myown.core.android.util.Tr
import app.myown.core.dav.DavException
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Chaque message de [describe], en anglais et en français. La langue est celle des ressources, pas celle de la JVM. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DescribeTest {

    @Before
    fun setUp() {
        Tr.init(RuntimeEnvironment.getApplication())
    }

    @Test
    fun `describe UnknownHostException in English`() {
        RuntimeEnvironment.setQualifiers("en")
        val result = describe(UnknownHostException("test"))
        assertEquals("Server not found. Check the address and your connection.", result)
    }

    @Test
    fun `describe UnknownHostException in French`() {
        RuntimeEnvironment.setQualifiers("fr")
        val result = describe(UnknownHostException("test"))
        assertEquals("Serveur introuvable. Vérifiez l'adresse et la connexion.", result)
    }

    @Test
    fun `describe SSLException in English`() {
        RuntimeEnvironment.setQualifiers("en")
        val result = describe(SSLException("test"))
        assertEquals("Secure connection failed (certificate rejected).", result)
    }

    @Test
    fun `describe SSLException in French`() {
        RuntimeEnvironment.setQualifiers("fr")
        val result = describe(SSLException("test"))
        assertEquals("Connexion sécurisée impossible (certificat refusé).", result)
    }

    @Test
    fun `describe DavException 401 in English`() {
        RuntimeEnvironment.setQualifiers("en")
        val result = describe(DavException(401, "Unauthorized"))
        assertEquals("Credentials rejected.", result)
    }

    @Test
    fun `describe DavException 401 in French`() {
        RuntimeEnvironment.setQualifiers("fr")
        val result = describe(DavException(401, "Unauthorized"))
        assertEquals("Identifiants refusés.", result)
    }

    @Test
    fun `describe DavException 403 in English`() {
        RuntimeEnvironment.setQualifiers("en")
        val result = describe(DavException(403, "Forbidden"))
        assertEquals("Access denied by the server.", result)
    }

    @Test
    fun `describe DavException 403 in French`() {
        RuntimeEnvironment.setQualifiers("fr")
        val result = describe(DavException(403, "Forbidden"))
        assertEquals("Accès refusé par le serveur.", result)
    }

    @Test
    fun `describe DavException 404 in English`() {
        RuntimeEnvironment.setQualifiers("en")
        val result = describe(DavException(404, "Not Found"))
        assertEquals("This server does not seem to be a Nextcloud.", result)
    }

    @Test
    fun `describe DavException 404 in French`() {
        RuntimeEnvironment.setQualifiers("fr")
        val result = describe(DavException(404, "Not Found"))
        assertEquals("Ce serveur ne semble pas être un Nextcloud.", result)
    }

    @Test
    fun `describe DavException other code in English`() {
        RuntimeEnvironment.setQualifiers("en")
        val result = describe(DavException(500, "Internal Server Error"))
        assertEquals("The server returned an error (500).", result)
    }

    @Test
    fun `describe DavException other code in French`() {
        RuntimeEnvironment.setQualifiers("fr")
        val result = describe(DavException(500, "Internal Server Error"))
        assertEquals("Le serveur a répondu une erreur (500).", result)
    }

    @Test
    fun `describe IOException with message in English`() {
        RuntimeEnvironment.setQualifiers("en")
        val result = describe(IOException("Connection timeout"))
        assertEquals("Network problem: Connection timeout", result)
    }

    @Test
    fun `describe IOException with message in French`() {
        RuntimeEnvironment.setQualifiers("fr")
        val result = describe(IOException("Connection timeout"))
        assertEquals("Problème réseau : Connection timeout", result)
    }

    @Test
    fun `describe IOException without message in English`() {
        RuntimeEnvironment.setQualifiers("en")
        val result = describe(IOException())
        assertEquals("Network problem: connection failed", result)
    }

    @Test
    fun `describe IOException without message in French`() {
        RuntimeEnvironment.setQualifiers("fr")
        val result = describe(IOException())
        assertEquals("Problème réseau : connexion impossible", result)
    }

    @Test
    fun `describe other exception with message in English`() {
        RuntimeEnvironment.setQualifiers("en")
        val result = describe(RuntimeException("Something went wrong"))
        assertEquals("Something went wrong", result)
    }

    @Test
    fun `describe other exception with message in French`() {
        RuntimeEnvironment.setQualifiers("fr")
        val result = describe(RuntimeException("Something went wrong"))
        assertEquals("Something went wrong", result)
    }

    @Test
    fun `describe other exception without message in English`() {
        RuntimeEnvironment.setQualifiers("en")
        val result = describe(RuntimeException())
        assertEquals("Unexpected error", result)
    }

    @Test
    fun `describe other exception without message in French`() {
        RuntimeEnvironment.setQualifiers("fr")
        val result = describe(RuntimeException())
        assertEquals("Erreur inattendue", result)
    }
}
