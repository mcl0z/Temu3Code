package com.tajchert.trefoil.core.model

import org.junit.Assert.*
import org.junit.Test

class CoreModelFixesTest {
    @Test fun workspaceNaturalCompareHandlesFullwidthDigitsTransitively() {
        val entries = (0 until 40).map { i ->
            val name = when (i % 4) {
                0 -> "10-$i"
                1 -> "a-$i"
                2 -> "\uFF10-$i"
                else -> "2-$i"
            }
            WorkspaceEntry(name, isDirectory = false)
        }
        val sorted = entries.sortedWith(WorkspaceEntryOrder)
        assertEquals(entries.size, sorted.size)
        assertEquals(sorted, entries.reversed().sortedWith(WorkspaceEntryOrder))
    }

    @Test fun manualServerUpdateCommandQuotesAndRejectsUnsafeVersions() {
        assertEquals(
            "npx 't3@0.38.0'",
            manualServerUpdateCommand("0.38.0", null),
        )
        assertEquals(
            "npm install --global --prefix '/opt/node' 't3@0.38.0-nightly.20261218.1'",
            manualServerUpdateCommand("0.38.0-nightly.20261218.1", ServerInstallation("npm-global", prefix = "/opt/node")),
        )
        assertEquals(
            "'/home/u/.t3/bin/t3' update --base-dir '/home/u/.t3' '0.38.0'",
            manualServerUpdateCommand("0.38.0", ServerInstallation("t3-launcher", launcher = "/home/u/.t3/bin/t3", baseDir = "/home/u/.t3")),
        )
        for (bad in listOf("", "0.38.0; id", "0.38.0 $(whoami)", "0.38.0\nrm -rf /", "0.38.0'x")) {
            assertThrows(IllegalArgumentException::class.java) {
                manualServerUpdateCommand(bad, null)
            }
        }
    }

    @Test fun credentialAnswersRedactSensitiveValuesInToString() {
        val secretAnswer = SecretRequestAnswer.SaveSecret("super-secret-token")
        assertFalse(secretAnswer.toString().contains("super-secret-token"))

        val valuesAnswer = SecretRequestAnswer.SaveValues(mapOf("username" to "alice", "password" to "hunter2"))
        assertTrue(valuesAnswer.toString().contains("password"))
        assertFalse(valuesAnswer.toString().contains("hunter2"))
        assertFalse(valuesAnswer.toString().contains("alice"))

        val linkAnswer = LinkRequestAnswer.Link(listOf("https://a.example"), "full-access", "PAIR-9999")
        assertFalse(linkAnswer.toString().contains("PAIR-9999"))
    }

    @Test fun secretRequestEmphasisTrimmingStillWorksWithPrecompiledPatterns() {
        val req = SecretRequest(
            itemId = "i1",
            threadId = "t1",
            label = "Token",
            reason = "Open **https://example.com/keys** to create one",
            status = SecretRequestStatus.Pending,
        )
        assertEquals("https://example.com/keys", secretRequestLink(req)?.href)
    }

    @Test fun pastedSecretsInEditShortCircuitsAndHandlesWrappers() {
        val ghToken = "ghp_aB1cD2eF3gH4iJ5kL6mN7oP8qR9sT0uV1wXY"
        // Deletion and single-character typing return null.
        assertNull(pastedSecretsInEdit("hello $ghToken", "hello "))
        assertNull(pastedSecretsInEdit("a".repeat(30), "a".repeat(30) + "b"))

        // Wrapper punctuation around an exact paste must not hide the secret.
        val wrapped = pastedSecretsInEdit("()", "($ghToken)")
        assertNotNull(wrapped)
        assertEquals(1, wrapped!!.start)
        assertEquals(1 + ghToken.length, wrapped.end)
        assertEquals(listOf("GITHUB_TOKEN"), wrapped.secrets.map { it.name })

        // Pasting right into the middle of an alphanumeric word stays ignored.
        assertNull(pastedSecretsInEdit("prefixsuffix", "prefix${ghToken}suffix"))

        // Pasting an assignment right after `export ` captures the leading export cleanly.
        val exported = pastedSecretsInEdit("export ", "export GITHUB_TOKEN=$ghToken")
        assertNotNull(exported)
        assertEquals(0, exported!!.start)
        assertEquals("GITHUB_TOKEN", exported.secrets.single().name)
    }

    @Test fun assistantCitationsGuardOverflowAndExcessQueryParams() {
        val wrappedOverflow = AssistantTextSelector("hello", Int.MAX_VALUE - 2, Int.MIN_VALUE + 2, "", "")
        assertEquals(0 until 5, findAssistantCitationText("hello", wrappedOverflow))
        assertNull(findAssistantCitationText("other", wrappedOverflow))
        val excessiveQuery = "t3-citation://v1/e/t/m?" + "&a".repeat(20_000)
        assertNull(parseAssistantCitationHref(excessiveQuery))
    }

    @Test fun withoutCredentialsTrimsLeadingWhitespace() {
        assertEquals(
            "https://github.com/org/repo.git",
            AddProjectRules.withoutCredentials("   https://user:secret@github.com/org/repo.git?token=abc"),
        )
    }

    @Test fun repositoryKeysDecodeSurrogatePairsWithoutCorruption() {
        val decoded = RepositoryKeys.canonicalPath("org/repo-%20-\uD83D\uDE80")
        assertTrue(decoded.contains("%F0%9F%9A%80".lowercase()))
        assertFalse(decoded.contains("%EF%BF%BD".lowercase()))
    }

    @Test fun peerLinksRejectInvalidPortsAndTightenLoopbackDetection() {
        assertNull(normalizePeerOrigin("https://example.com:0"))
        assertNull(normalizePeerOrigin("https://example.com:99999"))
        assertNull(normalizePeerOrigin("https://example.com:"))
        assertEquals("https://example.com", normalizePeerOrigin("https://example.com:443"))
        assertEquals("https://[::1]:3773", normalizePeerOrigin("https://[::1]:3773"))

        val env = SavedEnvironment(
            id = "e1",
            name = "Test",
            baseUrl = "https://127.example.com",
            accessToken = "tok",
            routes = listOf(
                EnvironmentRoute(RouteKind.Public, "http://0.0.0.0:3773", RouteSource.Paired),
                EnvironmentRoute(RouteKind.Public, "http://[::]:3773", RouteSource.Paired),
                EnvironmentRoute(RouteKind.Public, "http://[::ffff:127.0.0.1]:3773", RouteSource.Paired),
                EnvironmentRoute(RouteKind.Public, "http://[::ffff:7f00:1]:3773", RouteSource.Paired),
            ),
        )
        assertEquals(listOf("https://127.example.com"), peerLinkCandidateUrls(env))
    }

    @Test fun workspaceFileLinkPathSupportsRootDirectoryAndUtf8Decoding() {
        assertEquals("etc/hosts", workspaceFileLinkPath("/etc/hosts", "/"))
        assertEquals("dir/a b\uD83D\uDE80.kt", workspaceFileLinkPath("/dir/a%20b%F0%9F%9A%80.kt", "/"))
        assertNull(workspaceFileLinkPath("../outside.kt", "/"))
    }

    @Test fun renderPromptTemplateDoesNotDoubleExpandVariables() {
        assertEquals(
            "{{branch}} on main",
            renderPromptTemplate("{{project}} on {{branch}}", project = "{{branch}}", branch = "main"),
        )
    }

    @Test fun unifiedDiffParserHandlesUnterminatedQuoteCleanly() {
        val diff = """
            diff --git "a/foo.txt "b/foo.txt"
            --- a/foo.txt
            +++ b/foo.txt
            @@ -1 +1 @@
            -a
            +b
        """.trimIndent()
        val parsed = UnifiedDiffParser.parse(diff)
        assertEquals(1, parsed.files.size)
        assertEquals("foo.txt", parsed.files.single().path)
    }
}
