// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.feature.sharing.setup.SiteAnswer
import app.mauri.sukrara.feature.sharing.setup.SiteConnectResult
import app.mauri.sukrara.integrations.nightscout.site.NetworkState
import app.mauri.sukrara.integrations.nightscout.site.NightscoutAccount
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSource
import app.mauri.sukrara.integrations.nightscout.site.NsSourceConfig
import app.mauri.sukrara.integrations.nightscout.site.NsSourceSettings
import app.mauri.sukrara.integrations.nightscout.site.NsSourceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * *Connect* on a Nightscout site while another one is read (#315): its address can't say whether it is the same person's, so
 * nothing changes until the person says it. The same server answers as two sites (`127.0.0.1` and `localhost`).
 */
class AppSiteSourceTest {
    private val server = MockWebServer()
    private var answers = true
    private val steps = mutableListOf<String>()
    private val config =
        object : NsSourceConfig {
            override val data = MutableStateFlow(NsSourceSettings())

            override suspend fun set(settings: NsSourceSettings) {
                steps += "site:${settings.url.substringAfter("//").substringBefore(':')}"
                data.value = settings
            }
        }
    private lateinit var account: NightscoutAccount
    private lateinit var site: AppSiteSource
    private lateinit var ana: String
    private lateinit var leo: String

    @Before
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when {
                        !answers -> MockResponse().setResponseCode(401)

                        request.path.orEmpty().startsWith(
                            "/api/v2/authorization/request/",
                        ) -> MockResponse().setBody("""{"token":"jwt","exp":4000000000}""")

                        else -> MockResponse().setBody("[]")
                    }
            }
        server.start()
        ana = "http://127.0.0.1:${server.port}"
        leo = "http://localhost:${server.port}"
        val http = OkHttpClient()
        val clock = FakeClock()
        account = NightscoutAccount(InMemorySecureStore(), http, clock, Dispatchers.IO)
        val life: Flow<LifeSettings> = flowOf(LifeSettings(Person.Theirs))
        val source =
            NightscoutSource(
                config,
                account,
                InMemoryStateStore(NsSourceState()),
                InMemoryTreatmentsRepository(),
                { "Sukrara-aaaaaa" },
                NetworkState.Always,
                http,
                clock,
                Dispatchers.IO,
                life,
            )
        site =
            AppSiteSource(
                account,
                source,
                config,
                moved = { from, to ->
                    steps +=
                        "moved:${from.substringAfter("//").substringBefore(':')}>${to.substringAfter("//").substringBefore(':')}"
                },
                unasked = { steps += "unasked" },
            )
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `another site changes nothing until the person says whose it is`() =
        runBlocking {
            assertEquals(SiteConnectResult.Connected, site.connect(ana, "ana-token-0123456789abcdef"))
            val saved = account.auth()
            steps.clear()
            assertEquals(SiteConnectResult.Whose("127.0.0.1", "localhost"), site.connect(leo, "leo-token-0123456789abcdef"))
            assertEquals(emptyList<String>(), steps)
            assertEquals("the site read keeps its token", saved, account.auth())

            // someone else's: the site before is no longer read, its history goes, then the new one is
            assertEquals(
                SiteConnectResult.Connected,
                site.connect(leo, "leo-token-0123456789abcdef", SiteAnswer.Another { steps += "history goes" }),
            )
            assertEquals(listOf("site:", "history goes", "unasked", "site:localhost"), steps)
        }

    @Test
    fun `someone else's site that no longer answers deletes nothing`() =
        runBlocking {
            site.connect(ana, "ana-token-0123456789abcdef")
            steps.clear()
            answers = false
            assertEquals(
                SiteConnectResult.Refused,
                site.connect(leo, "leo-token-0123456789abcdef", SiteAnswer.Another { steps += "history goes" }),
            )
            assertEquals(emptyList<String>(), steps)
        }

    @Test
    fun `the same person's new address or token keeps the history`() =
        runBlocking {
            site.connect(ana, "ana-token-0123456789abcdef")
            steps.clear()
            // a new token, the address written another way: the same site, nothing to ask
            assertEquals(SiteConnectResult.Connected, site.connect("$ana/api/v1/", "new-token-0123456789abcdef"))
            assertEquals(listOf("site:127.0.0.1"), steps)
            steps.clear()
            assertEquals(SiteConnectResult.Connected, site.connect(leo, "new-token-0123456789abcdef", SiteAnswer.Same))
            assertEquals(listOf("site:", "moved:127.0.0.1>localhost", "site:localhost"), steps)
        }

    /** With no history nobody is asked whose the new site is: the pump of the one before isn't carried on to it. */
    @Test
    fun `another site nobody was asked about takes nothing said before`() =
        runBlocking {
            site.connect(ana, "ana-token-0123456789abcdef")
            steps.clear()
            assertEquals(SiteConnectResult.Connected, site.connect(leo, "leo-token-0123456789abcdef", SiteAnswer.Unasked))
            assertEquals(listOf("site:", "unasked", "site:localhost"), steps)
        }
}
