package com.example.screenshotorganizer.data

import java.security.MessageDigest

object Classifier {
    val categories = listOf("Receipts", "Chats", "Social Media", "Maps", "Tickets/QR Codes", "Code", "Memes", "Other")
    private val rules = linkedMapOf(
        "Receipts" to listOf("receipt", "subtotal", "total", "tax", "invoice", "payment"),
        "Chats" to listOf("message", "typing", "conversation", "whatsapp", "telegram"),
        "Social Media" to listOf("instagram", "facebook", "twitter", "followers", "liked", "social media"),
        "Maps" to listOf("directions", "navigate", "route", "maps", "traffic"),
        "Tickets/QR Codes" to listOf("ticket", "boarding pass", "qr code", "barcode", "admission"),
        "Code" to listOf("function", "class ", "import ", "return ", "source code", "exception"),
        "Memes" to listOf("meme", "funny", "humor")
    )

    fun classify(text: String, labels: List<String>): String {
        val content = (text + " " + labels.joinToString(" ")).lowercase()
        return rules.entries.firstOrNull { (_, words) -> words.any { content.contains(it) } }?.key ?: "Other"
    }
}

object DuplicateHash {
    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    fun duplicates(items: List<Pair<String, String>>): List<String> =
        items.filter { it.second.isNotEmpty() }.groupBy { it.second }.values
            .flatMap { group -> group.drop(1).map { it.first } }
}
