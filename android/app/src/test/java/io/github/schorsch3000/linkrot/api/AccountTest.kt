package io.github.schorsch3000.linkrot.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AccountTest {
    private val token = "lr_" + "a".repeat(43)

    @Test
    fun readsTheLinkOfTheCli() {
        // what `lr token new phone --qr` prints (url.Values sorts the keys)
        val account = Account.fromPairingLink("linkrot://add?name=phone&server=https%3A%2F%2Ffiles.example.com%2Fsub&token=$token")

        assertEquals(Account("https://files.example.com/sub", token, "phone"), account)
    }

    @Test
    fun refusesWhatIsNoLinkrotLink() {
        for (link in listOf("https://files.example.com", "linkrot://other?server=https://x&token=$token", "linkrot://add?server=https%3A%2F%2Fx", "not a link at all")) {
            assertThrows(link, IllegalArgumentException::class.java) { Account.fromPairingLink(link) }
        }
    }

    @Test
    fun refusesPlainHttpToTheNetwork() {
        val e = assertThrows(IllegalArgumentException::class.java) {
            Account.fromPairingLink("linkrot://add?server=http%3A%2F%2Ffiles.example.com&token=$token&name=phone")
        }
        assertEquals("The server needs https.", e.message)
    }

    @Test
    fun normalizesTheServerLikeTheCli() {
        assertEquals("https://files.example.com", Account.normalizeServer(" files.example.com/ "))
        assertEquals("https://files.example.com/sub", Account.normalizeServer("https://files.example.com/sub/"))
        assertEquals("http://localhost:8080", Account.normalizeServer("http://localhost:8080"))
        assertEquals("http://127.0.0.1:8080", Account.normalizeServer("http://127.0.0.1:8080"))
        assertEquals("http://[::1]:8080", Account.normalizeServer("http://[::1]:8080"))
        for (bad in listOf("", "ftp://x", "https://x?a=b", "https://x#f", "http://cafe", "http://192.168.1.2")) {
            assertThrows(bad, IllegalArgumentException::class.java) { Account.normalizeServer(bad) }
        }
    }

    @Test
    fun checksTheToken() {
        assertThrows(IllegalArgumentException::class.java) { Account.create("files.example.com", "secret", "") }
        assertEquals(token, Account.create("files.example.com", " $token ", "").token)
        assertEquals("", Account.create("files.example.com", token, "Bad Name").name)
    }

    @Test
    fun neverPrintsTheToken() {
        assertEquals(false, Account("https://x", token, "phone").toString().contains(token))
    }
}
