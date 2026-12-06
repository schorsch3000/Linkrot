package io.github.schorsch3000.linkrot.api

import java.net.InetAddress
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder

/** A server and the token of this device on it. */
data class Account(val server: String, val token: String, val name: String) {
    override fun toString(): String = "Account($server, $name)" // never the token, not even in a log

    companion object {
        private val TOKEN = Regex("^lr_[A-Za-z0-9_-]{10,125}$")
        private val NAME = Regex("^[a-z-]{1,32}$")
        private val IPV4 = Regex("^[0-9]{1,3}(\\.[0-9]{1,3}){3}$")

        /**
         * Reads the link of `lr token new <name> --qr`: linkrot://add?server=...&token=...&name=...
         *
         * @throws IllegalArgumentException with a message for the user
         */
        fun fromPairingLink(link: String): Account {
            val uri = try {
                URI(link.trim())
            } catch (e: URISyntaxException) {
                throw IllegalArgumentException("This is not a linkrot link.", e)
            }
            require(uri.scheme.equals("linkrot", ignoreCase = true) && uri.host == "add") { "This is not a linkrot link." }
            val query = (uri.rawQuery ?: "").split('&').filter { it.isNotEmpty() }.associate { pair ->
                val (key, value) = (pair.split('=', limit = 2) + "").take(2)
                URLDecoder.decode(key, "UTF-8") to URLDecoder.decode(value, "UTF-8")
            }
            return create(query["server"] ?: "", query["token"] ?: "", query["name"] ?: "")
        }

        /** An account from what was typed in; the server may come without https://. */
        fun create(server: String, token: String, name: String): Account {
            val trimmedToken = token.trim()
            require(TOKEN.matches(trimmedToken)) { "The token looks wrong: it starts with lr_." }
            val trimmedName = name.trim()
            return Account(normalizeServer(server), trimmedToken, if (NAME.matches(trimmedName)) trimmedName else "")
        }

        /**
         * https://host[/path] without a slash at the end, as the CLI does it; plain http only to this device itself. A
         * server without a scheme gets https.
         */
        fun normalizeServer(raw: String): String {
            var text = raw.trim()
            require(text.isNotEmpty()) { "The server is missing." }
            if (!text.contains("://")) text = "https://$text"
            val uri = try {
                URI(text)
            } catch (e: URISyntaxException) {
                throw IllegalArgumentException("The server is not a URL like https://files.example.com.", e)
            }
            val scheme = uri.scheme?.lowercase()
            require((scheme == "https" || scheme == "http") && !uri.host.isNullOrEmpty()) {
                "The server is not a URL like https://files.example.com."
            }
            require(uri.rawQuery == null && uri.rawFragment == null) { "The server URL must not have a query or a fragment." }
            require(scheme == "https" || isLoopback(uri.host)) { "The server needs https." }
            return uri.toString().trimEnd('/')
        }

        private fun isLoopback(host: String): Boolean {
            val bare = host.trim('[', ']').lowercase()
            if (bare == "localhost") return true
            // only literal addresses (IPv4, or IPv6 with its colons), never a name lookup
            if (!IPV4.matches(bare) && !(bare.contains(':') && bare.all { it.isDigit() || it == ':' || it == '.' || it in 'a'..'f' })) return false
            return try {
                InetAddress.getByName(bare).isLoopbackAddress
            } catch (_: Exception) {
                false
            }
        }
    }
}
