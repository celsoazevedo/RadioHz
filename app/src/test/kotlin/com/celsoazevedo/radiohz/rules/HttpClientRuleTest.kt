package com.celsoazevedo.radiohz.rules

import org.junit.Test

/**
 * Every OkHttp client comes from the one client factory, which applies the address rules, size caps
 * and User-Agent (docs/quality.md, Network), but for casting's DLNA client, which speaks only to
 * the local network (NetworkRouteRuleTest.LOCAL_CLIENT). A client built elsewhere has none of them,
 * and one rebuilt from a factory client with newBuilder() keeps them only until a setting is
 * replaced: dns() alone drops the address checks.
 *
 * The heuristic, outside the factory and ignoring comments: no OkHttpClient() or
 * OkHttpClient.Builder, as a call or a type, nor a reference to either constructor
 * (::OkHttpClient), nor either hidden behind an alias, a nested import or a type alias; no
 * newBuilder() on anything whose name contains "client" (client, httpClient,
 * factory.streamClient()), nor a reference to it; no newBuilder() followed by a setter only a
 * client builder has (dns, proxy, interceptors, the time-outs and so on); and no call anywhere of a
 * setter that only a client builder has and no other API names (dns, the time-outs, socketFactory
 * and so on), which finds a builder held in a value or reached by another name. Other builders,
 * such as HttpUrl's and Request's, are allowed.
 */
class HttpClientRuleTest {
    @Test
    fun onlyTheFactoryBuildsHttpClients() {
        assertNoViolations(
            rule =
                "Only data/HttpClientFactory.kt may build, rebuild or configure an OkHttp " +
                    "client (OkHttpClient(), OkHttpClient.Builder(), ::OkHttpClient, " +
                    "client.newBuilder(), a client builder's setters): a client built or rebuilt " +
                    "elsewhere can drop the address checks, caps, time-outs and User-Agent.",
            fix =
                "Take a client from HttpClientFactory. If it needs another setting, add it in the " +
                    "factory, so that every client keeps the address rules, caps and User-Agent.",
            violations =
                SourceTree.mainSources
                    .filter { it != NetworkRouteRuleTest.FACTORY }
                    .filter { it != NetworkRouteRuleTest.LOCAL_CLIENT }
                    .flatMap { clientsBuilt(it, SourceTree.code(it)) },
        )
    }

    /**
     * Main code builds the factory once, as HttpClientFactory(context) in the data graph. Its other
     * constructor, which takes the resolver and address check, is the seam for tests.
     */
    @Test
    fun onlyTheDataGraphBuildsTheFactory() {
        assertNoViolations(
            rule =
                "Main code may build HttpClientFactory only in data/DataGraph.kt, and only as " +
                    "HttpClientFactory(context).",
            fix = "Take the factory from DataGraph.httpClients.",
            violations =
                SourceTree.mainSources
                    .filter { it != NetworkRouteRuleTest.FACTORY }
                    .flatMap {
                        factoriesBuilt(it, SourceTree.code(it), allowed = it == DATA_GRAPH)
                    },
        )
    }

    /** HttpClientFactory(context) uses the real resolver; tests must never reach the network. */
    @Test
    fun testsUseTheTestFactory() {
        assertNoViolations(
            rule =
                "Tests must not build HttpClientFactory(context), nor name Dns.SYSTEM or " +
                    "ServerDns.SYSTEM, which resolve names with the real DNS. Only " +
                    "HttpClientFactoryAppTest, which tests that default, may.",
            fix =
                "Use testHttpClientFactory(...) from the testing package, which reaches only " +
                    "loopback and resolves names only from the map it is given.",
            violations =
                SourceTree.files
                    .filter { it.startsWith("app/src/test/") && it.endsWith(".kt") }
                    .filterNot { it.endsWith("/$PRODUCTION_DEFAULT_TEST.kt") }
                    // String literals are blanked: rule tests name the constructor in their text.
                    .flatMap {
                        productionFactories(it, codeOf(SourceTree.read(it), blankStrings = true))
                    },
        )
    }

    companion object {
        const val DATA_GRAPH = "app/src/main/kotlin/com/celsoazevedo/radiohz/data/DataGraph.kt"
        const val PRODUCTION_DEFAULT_TEST = "HttpClientFactoryAppTest"

        /** Where [code], the comment-free text of [path], builds or rebuilds an OkHttp client. */
        fun clientsBuilt(path: String, code: String): List<Violation> =
            (PATTERNS + REBUILT)
                .flatMap { pattern -> pattern.findAll(code).map { it.range.first } }
                .sorted()
                .map { violationAt(path, code, it) }
                .distinct()

        /**
         * Where [code], the comment-free text of [path], calls a constructor of HttpClientFactory:
         * anywhere if not [allowed], and otherwise with more than the one argument (the context).
         */
        fun factoriesBuilt(path: String, code: String, allowed: Boolean): List<Violation> =
            FACTORY_CALL.findAll(code)
                .filter { !allowed || callArguments(code, it.range.last).size > 1 }
                .map { violationAt(path, code, it.range.first) }
                .toList()

        /**
         * Where [code], the comment-free text of [path], calls HttpClientFactory(context) or names
         * the system's resolver.
         */
        fun productionFactories(path: String, code: String): List<Violation> {
            val factories =
                FACTORY_CALL.findAll(code).filter {
                    callArguments(code, it.range.last).size == 1
                }
            return (factories + SYSTEM_DNS.findAll(code))
                .map { it.range.first }
                .sorted()
                .map { violationAt(path, code, it) }
                .toList()
        }

        /** The system's resolver, OkHttp's or the server discovery's, which a test must not use. */
        val SYSTEM_DNS = Regex("""\b(Server)?Dns\s*\.\s*SYSTEM\b""")

        private val FACTORY_CALL = Regex("""(?<![\w:])HttpClientFactory\s*\(""")

        private val PATTERNS =
            listOf(
                Regex("""\bOkHttpClient\s*\("""),
                // The builder's type, also as a parameter or receiver that is handed one.
                Regex("""\bOkHttpClient\s*\.\s*Builder\b"""),
                Regex("""::\s*OkHttpClient\b"""),
                Regex("""\bOkHttpClient\s*::\s*Builder\b"""),
                Regex("""\bimport\s+okhttp3\.OkHttpClient(\.Builder)?\s+as\b"""),
                Regex("""\bimport\s+okhttp3\.OkHttpClient\.Builder\b"""),
                Regex("""\btypealias\s+\w+\s*=\s*(okhttp3\.)?OkHttpClient\b"""),
            )

        /**
         * Setters that only OkHttpClient.Builder has, among the libraries the app uses, and that no
         * other API names (okhttp 5.5.1, OkHttpClient.kt): a call of one is a client being
         * configured.
         */
        private const val CLIENT_ONLY_SETTERS =
            "dns|proxySelector|proxyAuthenticator|socketFactory|sslSocketFactory|" +
                "hostnameVerifier|certificatePinner|connectionSpecs|networkInterceptors|" +
                "addNetworkInterceptor|followSslRedirects|eventListenerFactory|connectionPool|" +
                "callTimeout|connectTimeout|readTimeout|writeTimeout|pingInterval|" +
                "retryOnConnectionFailure|protocols|cookieJar|fastFallback|" +
                "minWebSocketMessageToCompress|webSocketCloseTimeout"

        /** Setters of OkHttpClient.Builder, including those whose names other APIs share. */
        private const val CLIENT_SETTERS =
            "$CLIENT_ONLY_SETTERS|proxy|interceptors|addInterceptor|followRedirects|" +
                "eventListener|cache|authenticator|dispatcher"

        /** A chained call, with up to one level of nested parentheses in its arguments. */
        private const val CHAINED_CALL = """\s*\.\s*\w+\s*(\((?:[^()]|\([^()]*\))*\))?"""

        private val REBUILT =
            listOf(
                Regex("""(?i:client)\w*\s*(\([^()]*\))?\s*\.\s*newBuilder\s*\("""),
                Regex("""(?i:client)\w*\s*(\([^()]*\))?\s*::\s*newBuilder\b"""),
                // Called with or without a receiver, as in apply { callTimeout(ZERO) }, and with
                // arguments or a trailing lambda alone, as in dns { ... }; a function of that name
                // declared elsewhere is not a call.
                Regex("""(?<![\w$])(?<!fun )($CLIENT_ONLY_SETTERS)\s*[({]"""),
                // newBuilder() with or without a receiver, as in run { newBuilder().cache(c) }.
                Regex(
                    """(?<![\w$])newBuilder\s*\(\s*\)($CHAINED_CALL)*?\s*\.\s*($CLIENT_SETTERS)\s*[({]""",
                ),
            )
    }
}
