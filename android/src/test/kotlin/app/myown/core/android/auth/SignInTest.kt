package app.myown.core.android.auth

import app.myown.core.android.util.Tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/** Connexion par le navigateur : elle survit aux coupures, au retour de l'écran et à l'arrêt de l'appli. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr")
class SignInTest {
    private class FakeNextcloud : Dispatcher() {
        /** La personne a terminé dans le navigateur. Comme Nextcloud, la réponse n'est donnée qu'une fois. */
        @Volatile var granted = false
        @Volatile var networkDown = false
        @Volatile var userCode = 200
        val polls = AtomicInteger()

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path!!
            if (path.endsWith("/login/v2/poll")) polls.incrementAndGet()
            if (networkDown) return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
            val base = "http://${request.getHeader("Host")}"
            return when {
                path.endsWith("/login/v2") -> MockResponse().setBody("""{"poll":{"token":"jeton","endpoint":"$base/index.php/login/v2/poll"},"login":"$base/flow"}""")
                path.endsWith("/login/v2/poll") -> if (!granted) MockResponse().setResponseCode(404).setBody("[]") else {
                    granted = false
                    MockResponse().setBody("""{"server":"$base","loginName":"demo","appPassword":"secret"}""")
                }
                "cloud/user" in path -> MockResponse().setResponseCode(userCode).setBody("""{"ocs":{"meta":{},"data":{"id":"demo","display-name":"Démo"}}}""")
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    private val nextcloud = FakeNextcloud()
    private val server = MockWebServer().apply { dispatcher = nextcloud }
    private var stored: SignIn.Pending? = null
    private val memory = object : SignIn.Memory {
        override fun load() = stored
        override fun save(pending: SignIn.Pending?) { stored = pending }
    }
    private val signedIn = mutableListOf<String>()
    private var opened: String? = null
    private var time = 0L

    /** Une vie de l'appli : une nouvelle instance ne partage que la mémoire. */
    private inner class Process {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val signIn = SignIn("test", memory, scope, retryMs = 10, now = { time }) { acc, name, _ -> signedIn += "${acc.loginName}/${acc.appPassword}/$name" }
    }

    private val app = Process()

    @Before fun setUp() { Tr.init(RuntimeEnvironment.getApplication()); server.start(); app.signIn.foreground.value = true }
    @After fun tearDown() { app.scope.cancel(); server.shutdown() }

    private fun SignIn.await(what: (SignIn.State) -> Boolean) = runBlocking { withTimeout(10_000) { state.first(what) } }
    private fun SignIn.open() {
        start(server.url("/").toString(), "CalDAV") { opened = it }
        await { (it as? SignIn.State.Working)?.url != null }
    }

    private fun waitForPolls(n: Int) { val from = nextcloud.polls.get(); while (nextcloud.polls.get() < from + n) Thread.sleep(5) }

    @Test fun signsInAfterTheBrowser() {
        app.signIn.open()
        waitForPolls(2)
        nextcloud.granted = true
        app.signIn.await { it == SignIn.State.Idle }
        assertEquals(listOf("demo/secret/Démo"), signedIn)
        assertTrue(opened!!.endsWith("/flow"))
        assertNull(stored)
    }

    /** Le défaut d'origine : une coupure pendant le passage dans le navigateur ramenait à l'écran du serveur. */
    @Test fun networkFailureDoesNotGiveUp() {
        app.signIn.open()
        nextcloud.networkDown = true
        app.signIn.await { (it as? SignIn.State.Working)?.problem != null }
        nextcloud.networkDown = false
        nextcloud.granted = true
        app.signIn.await { it == SignIn.State.Idle }
        assertEquals(1, signedIn.size)
    }

    @Test fun comesBackByItselfWhenTheBrowserIsInFront() {
        var back = 0
        app.signIn.start(server.url("/").toString(), "CalDAV", bringBack = { back++ }) { opened = it }
        app.signIn.await { (it as? SignIn.State.Working)?.url != null }
        app.signIn.foreground.value = false
        nextcloud.granted = true
        app.signIn.await { it == SignIn.State.Idle }
        Thread.sleep(50)
        assertEquals(1, signedIn.size)
        assertEquals(1, back)
    }

    @Test fun returningToTheAppAsksAtOnce() {
        val slow = SignIn("test", memory, app.scope, retryMs = 60_000, now = { time }) { acc, _, _ -> signedIn += acc.loginName }
        slow.open()
        while (nextcloud.polls.get() == 0) Thread.sleep(5)
        slow.foreground.value = false
        Thread.sleep(100)
        nextcloud.granted = true
        slow.foreground.value = true
        slow.await { it == SignIn.State.Idle }
        assertEquals(listOf("demo"), signedIn)
    }

    @Test fun resumesAfterTheAppWasKilled() {
        app.signIn.open()
        app.scope.cancel()
        Thread.sleep(200) // la dernière question de l'appli arrêtée est passée
        nextcloud.granted = true
        val again = Process()
        again.signIn.foreground.value = true
        again.signIn.resume()
        again.signIn.await { it == SignIn.State.Idle && signedIn.isNotEmpty() }
        assertEquals(listOf("demo/secret/Démo"), signedIn)
        assertNull(stored)
        again.scope.cancel()
    }

    /** Nextcloud ne répète pas le mot de passe : une fois reçu, il n'est plus redemandé. */
    @Test fun answerIsKeptIfTheAppIsKilledRightAfter() {
        nextcloud.userCode = 503
        app.signIn.open()
        nextcloud.granted = true
        app.signIn.await { (it as? SignIn.State.Working)?.problem != null }
        assertEquals("secret", stored!!.account!!.appPassword)
        app.scope.cancel()
        nextcloud.userCode = 200
        val again = Process()
        again.signIn.foreground.value = true
        again.signIn.resume()
        again.signIn.await { it == SignIn.State.Idle && signedIn.isNotEmpty() }
        assertEquals(1, signedIn.size)
        again.scope.cancel()
    }

    @Test fun oldRequestExpires() {
        app.signIn.open()
        time += 21 * 60_000
        val s = app.signIn.await { it is SignIn.State.Failed } as SignIn.State.Failed
        assertEquals("Connexion expirée : recommencez.", s.message)
        assertNull(stored)
    }

    @Test fun refusedAccountStops() {
        nextcloud.userCode = 401
        app.signIn.open()
        nextcloud.granted = true
        app.signIn.await { it is SignIn.State.Failed }
        assertNull(stored)
        assertTrue(signedIn.isEmpty())
    }

    @Test fun cancelForgetsTheRequest() {
        app.signIn.open()
        assertNotNull(stored)
        app.signIn.cancel()
        assertNull(stored)
        app.signIn.resume()
        assertEquals(SignIn.State.Idle, app.signIn.state.value)
    }

    @Test fun otherServerOffersThePassword() {
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(404) }
        app.signIn.start(server.url("/").toString(), "CalDAV") { opened = it }
        assertTrue((app.signIn.await { it is SignIn.State.Failed } as SignIn.State.Failed).notNextcloud)
        assertNull(opened)
        Thread.sleep(50) // l'essai précédent se termine sur un autre fil ; dans l'appli, c'est le même
        // Sans autre type de serveur possible (Notes), c'est une erreur.
        app.signIn.start(server.url("/").toString(), null) { opened = it }
        app.signIn.await { it is SignIn.State.Failed && !it.notNextcloud }
    }

    @Test fun passwordSignInStillWorks() {
        app.signIn.manual(server.url("/").toString(), "demo", "secret", "CalDAV")
        app.signIn.await { it == SignIn.State.Idle }
        assertEquals(listOf("demo/secret/Démo"), signedIn)
    }
}
