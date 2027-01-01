/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.equalizer

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AutoEqRemoteDataSource
    @Inject
    constructor() {
        private val client by lazy {
            HttpClient(OkHttp) {
                expectSuccess = true
                engine {
                    config {
                        connectTimeout(15, TimeUnit.SECONDS)
                        readTimeout(30, TimeUnit.SECONDS)
                        writeTimeout(15, TimeUnit.SECONDS)
                    }
                }
            }
        }

        suspend fun fetchIndex(): String = client.get("$RESULTS_URL/INDEX.md").bodyAsText()

        suspend fun fetchParametricEq(entryPath: String): String {
            val fileName = entryPath.substringAfterLast('/')
            return client.get("$RESULTS_URL/$entryPath/$fileName%20ParametricEQ.txt").bodyAsText()
        }

        private companion object {
            const val RESULTS_URL = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results"
        }
    }
