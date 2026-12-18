package com.celsoazevedo.radiohz.data.api

import android.util.Xml
import com.celsoazevedo.radiohz.data.db.IcecastEntryEntity
import com.celsoazevedo.radiohz.data.fetch
import com.celsoazevedo.radiohz.data.validation.capped
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import java.io.InputStream
import java.text.Collator
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

/** The Icecast directory's list of streams (docs/data.md, the Icecast directory). */
internal val ICECAST_LIST_ADDRESS: HttpUrl = "https://dir.xiph.org/yp.xml".toHttpUrl()

/**
 * The cap on the list, enforced while reading: 24 MB, over twice its 9.4 MB of December 2026, so
 * that it can grow, while what an update costs stays bounded.
 */
internal const val MAX_ICECAST_LIST_BYTES = 24L * 1024 * 1024

/**
 * The most entries kept from one list: three times the 13,100 with a stream address of December
 * 2026. Entries after these are left out.
 */
internal const val MAX_ICECAST_ENTRIES = 40_000

/**
 * The most characters of one field of an entry that are read: those the station checks keep, and
 * the read they need ([com.celsoazevedo.radiohz.data.validation.TextCap]) are far fewer, so the
 * rest of a longer text is not held.
 */
private const val MAX_FIELD_CHARACTERS = 16 * 1024

/**
 * Downloads the Icecast directory's list from [address] through [client], the factory's client for
 * it, and reads it ([readIcecastList]). It fails as a radio-browser request does, without trying
 * again: on a connection error, a time-out, a status other than 200, a content type other than XML,
 * a body larger than [MAX_ICECAST_LIST_BYTES], or one that does not parse. When the phone is
 * offline nothing is sent and [OfflineException] is thrown.
 *
 * @param address The list's address, [ICECAST_LIST_ADDRESS] except in tests, which give their local
 *   server's.
 * @param dispatcher Where it runs: the IO threads, except in tests.
 */
internal class IcecastList(
    private val client: OkHttpClient,
    private val isOnline: () -> Boolean,
    private val address: HttpUrl = ICECAST_LIST_ADDRESS,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** The entries of the list, sorted by name, each with its position. */
    suspend fun entries(): List<IcecastEntryEntity> =
        withContext(dispatcher) {
            if (!isOnline()) throw OfflineException()
            client.fetch(Request.Builder().url(address).build(), ::read)
        }

    private fun read(response: Response): List<IcecastEntryEntity> {
        if (response.code != 200) throw BadResponseException("Status ${response.code}")
        val type = response.body.contentType()
        if (type?.subtype != "xml" && type?.subtype?.endsWith("+xml") != true) {
            throw BadResponseException("Content type $type")
        }
        return readIcecastList(response.body.source().capped(MAX_ICECAST_LIST_BYTES).inputStream())
    }
}

/**
 * The entries of the Icecast directory's list in [input], as stored (docs/data.md, the Icecast
 * directory): each `entry`'s `server_name`, `listen_url`, `server_type`, `bitrate` and `genre`,
 * checked as a station from radio-browser is; an entry without a usable stream address or without a
 * name is left out, as is one whose address an entry before it has. At most [maxEntries] are kept.
 * They are sorted by name in the process's language and numbered in that order. A document with a
 * document type declaration is refused, so that no entity it declares is expanded. Throws
 * [BadResponseException] when the document does not parse or is not a whole `directory`.
 */
internal fun readIcecastList(
    input: InputStream,
    maxEntries: Int = MAX_ICECAST_ENTRIES,
): List<IcecastEntryEntity> {
    val parser = Xml.newPullParser()
    val entries = LinkedHashMap<String, IcecastEntryEntity>()
    try {
        parser.setInput(input, null)
        var fields: MutableMap<String, StringBuilder>? = null
        var field: StringBuilder? = null
        // Whether the directory's element has started, and ended: a list cut short is refused.
        var listed = false
        var whole = false
        while (entries.size < maxEntries) {
            when (parser.nextToken()) {
                XmlPullParser.END_DOCUMENT ->
                    if (whole) break else throw BadResponseException("No whole directory")
                XmlPullParser.DOCDECL -> throw BadResponseException("A document type declaration")
                XmlPullParser.START_TAG ->
                    when {
                        parser.depth == 1 ->
                            if (parser.name == "directory") listed = true
                            else throw BadResponseException("Not a directory: ${parser.name}")
                        parser.depth == 2 && parser.name == "entry" -> fields = mutableMapOf()
                        parser.depth == 3 && parser.name in ENTRY_FIELDS ->
                            field = StringBuilder().also { fields?.put(parser.name, it) }
                    }
                XmlPullParser.TEXT,
                XmlPullParser.CDSECT,
                XmlPullParser.ENTITY_REF,
                XmlPullParser.IGNORABLE_WHITESPACE -> {
                    val text = parser.text.orEmpty()
                    if (field != null && field.length < MAX_FIELD_CHARACTERS) {
                        field.append(
                            text,
                            0,
                            minOf(text.length, MAX_FIELD_CHARACTERS - field.length),
                        )
                    }
                }
                XmlPullParser.END_TAG ->
                    when (parser.depth) {
                        1 -> whole = listed
                        3 -> field = null
                        2 -> {
                            fields?.let(::entry)?.let { entries.putIfAbsent(it.id, it) }
                            fields = null
                        }
                    }
            }
        }
    } catch (e: XmlPullParserException) {
        throw BadResponseException("The list does not parse", e)
    }
    val names = Collator.getInstance()
    return entries.values
        .map { names.getCollationKey(it.name) to it }
        .sortedBy { it.first }
        .mapIndexed { position, (_, entry) -> entry.copy(position = position) }
}

/** The fields of an entry that are kept. */
private val ENTRY_FIELDS = setOf("server_name", "listen_url", "server_type", "bitrate", "genre")

/**
 * The entry these [fields] give, or null when it has no usable stream address or no name. Its
 * station ID is made from its address in its canonical form, so that the same stream always has the
 * same ID (docs/data.md, station IDs).
 */
private fun entry(fields: Map<String, StringBuilder>): IcecastEntryEntity? {
    val address = webAddressOrNull(fields["listen_url"]?.toString())?.toString() ?: return null
    val station =
        ApiStation(
                stationuuid =
                    UUID.nameUUIDFromBytes(address.toByteArray(Charsets.UTF_8)).toString(),
                name = fields["server_name"]?.toString(),
                url = address,
                tags = fields["genre"]?.toString(),
                codec = icecastFormat(fields["server_type"]?.toString()),
                bitrate = fields["bitrate"]?.toString()?.trim()?.toIntOrNull(),
            )
            .toEntity() ?: return null
    if (station.name.isEmpty()) return null
    return IcecastEntryEntity(
        position = 0,
        id = station.id,
        name = station.name,
        url = station.url,
        tags = station.tags,
        codec = station.codec,
        bitrate = station.bitrate,
    )
}

/**
 * The format an entry's `server_type`, a media type, names, as radio-browser names formats: `MP3`,
 * `AAC`, `AAC+`, `OGG`, `OPUS` or `FLAC`; empty for any other, so no format label shows.
 */
internal fun icecastFormat(type: String?): String {
    val parts = type.orEmpty().lowercase(Locale.ROOT).split(';').map { it.trim() }
    return when (parts.first()) {
        "audio/mpeg",
        "audio/mp3",
        "application/mp3",
        "mp3" -> "MP3"
        "audio/aac" -> "AAC"
        "audio/aacp" -> "AAC+"
        "application/ogg",
        "audio/ogg" -> if (parts.any { "opus" in it }) "OPUS" else "OGG"
        "audio/flac" -> "FLAC"
        else -> ""
    }
}
