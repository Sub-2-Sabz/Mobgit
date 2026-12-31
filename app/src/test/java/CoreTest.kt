import io.github.sub2sabz.mobgit.core.accounts.RemoteUrl
import io.github.sub2sabz.mobgit.core.git.Commit
import io.github.sub2sabz.mobgit.core.git.Parsers
import org.junit.Assert.assertEquals
import org.junit.Test

class CoreTest {
    @Test fun remoteUrls() {
        assertEquals("github.com", RemoteUrl.parse("https://github.com/a/b.git")!!.host)
        assertEquals("ssh", RemoteUrl.parse("git@gitlab.com:a/b.git")!!.scheme)
        assertEquals("b", RemoteUrl.parse("ssh://git@example.org:2222/a/b.git")!!.repoName)
        assertEquals("host:8443", RemoteUrl.parse("https://me@host:8443/x")!!.authority)
    }

    @Test fun status() {
        val raw = "# branch.head main\u0000# branch.ab +2 -1\u0000" +
            "2 R. N... 100644 100644 100644 aaa bbb R100 new name\u0000old\u0000? fresh\u0000"
        val s = Parsers.status(raw)
        assertEquals(2, s.ahead)
        assertEquals("old", s.files[0].origPath)
        assertEquals("new name", s.files[0].path)
        assertEquals(true, s.files[1].untracked)
    }

    @Test fun graphMergesShareHistory() {
        fun c(h: String, vararg p: String) = Commit(h, h, p.toList(), "", "", 0, "", h)
        val rows = Parsers.graph(listOf(c("m", "a", "b"), c("a", "r"), c("b", "r"), c("r")))
        assertEquals(listOf(0, 0, 1, 0), rows.map { it.lane })
        assertEquals(emptyList<Int>(), rows.last().after)
    }

    @Test fun tokenize() {
        assertEquals(listOf("commit", "-m", "two words", ""), Parsers.tokenize("commit -m \"two words\" ''"))
    }
}
